package top.cnpcmagic.server;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.CNPCMagic;
import top.cnpcmagic.data.MagicDataStore;
import top.cnpcmagic.data.MagicRule;
import top.cnpcmagic.provider.MagicProvider;
import top.cnpcmagic.provider.MagicProviders;
import top.cnpcmagic.provider.MagicCast;
import top.cnpcmagic.provider.SupportSpell;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;

public final class MagicCombatHandler {
    private static final Map<UUID, NpcState> STATES = new HashMap<>();

    private MagicCombatHandler() {
    }

    @SubscribeEvent
    public static void onLivingTick(LivingEvent.LivingTickEvent event) {
        if (!(event.getEntity() instanceof EntityNPCInterface npc) || npc.level().isClientSide()) {
            return;
        }
        if (ScriptMagic.isCasting(npc) || MagicPreview.isPreview(npc)) return;
        if (!npc.isAlive()) {
            reset(npc);
            return;
        }
        LivingEntity target = npc.getTarget();
        if (target != null && (!target.isAlive() || target.isRemoved() || target.level() != npc.level())) target = null;
        SpellMobility.Threat threat = SpellMobility.threat(npc, target);
        if (net.minecraftforge.fml.ModList.get().isLoaded("irons_spellbooks"))
            top.cnpcmagic.compat.iron.IronCombat.tick(npc, target, threat);
        NpcState state = STATES.get(npc.getUUID());
        if (target == null && !npc.hasOwner()) {
            if (state != null) cancelAll(npc, state);
            return;
        }
        if (state == null) {
            state = new NpcState();
            STATES.put(npc.getUUID(), state);
        }
        long now = npc.level().getGameTime();
        if (npc.level().getServer() == null) return;
        MagicDataStore store = MagicDataStore.get(npc.level().getServer());
        List<Entry> entries = new ArrayList<>();
        for (MagicProvider provider : MagicProviders.all()) {
            for (MagicRule rule : store.getRules(npc, provider.getId())) entries.add(new Entry(provider, rule));
        }
        List<Entry> ordered = entries.stream().filter(e -> !e.rule.independent)
            .sorted(Comparator.comparingInt(e -> e.rule.sequenceOrder())).toList();
        if (target != null && threat != null && state.active == null) {
            for (int i = 0; i < ordered.size(); i++) {
                MagicRule rule = ordered.get(i).rule;
                if (rule.enabled && SpellMobility.defensive(rule.spellId)
                    && state.rules.computeIfAbsent(rule, key -> new RuleState()).isReady(now)
                    && rule.conditions.test(npc, target, rule.range)) {
                    state.nextIndex = i; state.nextCast = now; break;
                }
            }
        }
        tickOrdered(npc, target, state, now, ordered);
        tickIndependent(npc, target, state, now, entries);
        // Editor saves normally reset the state; also handle rules removed by in-process integrations.
        for (MagicRule rule : new ArrayList<>(state.rules.keySet())) {
            if (entries.stream().anyMatch(e -> e.rule == rule)) continue;
            RuleState runtime = state.rules.remove(rule);
            if (runtime.active != null) cancelIndependent(npc, runtime);
            NpcAnimationSync.withOwner(runtime, false, () -> { NpcAnimationSync.stop(npc); return null; });
        }
    }

    private static void tickOrdered(EntityNPCInterface npc, LivingEntity target, NpcState state, long now, List<Entry> entries) {
        if (state.active != null) {
            Entry activeEntry = entries.stream().filter(e -> e.rule == state.activeRule).findFirst().orElse(null);
            if (activeEntry == null || !state.activeRule.enabled || !continues(npc, target, state.target, activeEntry)) {
                cancel(npc, state);
                return;
            }
            LivingEntity recipient = state.target;
            if (recipient != npc) face(npc, recipient);
            try {
                RuleState owner = state.rules.get(state.activeRule);
                if (NpcAnimationSync.withOwner(owner, true, () -> state.active.tick(npc, recipient))) {
                    MagicRule rule = state.activeRule;
                    boolean success = state.active.wasSuccessful();
                    state.active = null;
                    state.nextCast = now + 10;
                    if (success) {
                        if (owner.completed(now, rule)) {
                            state.nextIndex++;
                        }
                        if (state.meleeFollowup) meleeFollowup(npc, recipient);
                    } else {
                        owner.readyAt = now + 20;
                        state.nextIndex++;
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                CNPCMagic.LOGGER.error("NPC {} failed during {}", npc.getUUID(), state.activeRule.spellId, e);
                if (state.active != null) cancel(npc, state);
                state.rules.get(state.activeRule).readyAt = now + 100;
            }
            return;
        }
        if (now < state.nextCast || npc.level().getServer() == null) {
            return;
        }
        for (int i = 0; i < entries.size(); i++) {
            int index = Math.floorMod(state.nextIndex + i, entries.size());
            Entry entry = entries.get(index);
            MagicRule rule = entry.rule;
            if (!rule.enabled || rule.spellId.isEmpty() || !entry.provider.isValidSpell(rule.spellId)) {
                continue;
            }
            RuleState runtime = state.rules.computeIfAbsent(rule, k -> new RuleState());
            if (!runtime.isReady(now)) {
                continue;
            }
            LivingEntity recipient = selectTarget(npc, target, entry);
            if (recipient == null) continue;
            if (recipient != npc) face(npc, recipient);
            try {
                MagicCast cast = NpcAnimationSync.withOwner(runtime, true,
                    () -> top.cnpcmagic.casting.CastingService.start(npc, rule.spellId, rule.level,
                        top.cnpcmagic.casting.SpellTarget.entity(recipient), "npc_ai").cast());
                if (cast != null) {
                    state.active = cast;
                    state.activeRule = rule;
                    state.meleeFollowup = entry.provider.supportSpell(npc, rule.spellId) == null && entry.provider.requiresMeleeTarget(rule.spellId);
                    state.target = recipient;
                    state.nextIndex = index;
                    speak(npc, rule);
                    return;
                }
                runtime.readyAt = now + 20;
            } catch (RuntimeException | LinkageError e) {
                runtime.readyAt = now + 100;
                CNPCMagic.LOGGER.error("NPC {} failed to start {}", npc.getUUID(), rule.spellId, e);
            }
        }
    }

    private static void tickIndependent(EntityNPCInterface npc, LivingEntity target, NpcState state, long now, List<Entry> entries) {
        for (Entry entry : entries) {
            MagicRule rule = entry.rule;
            RuleState runtime = state.rules.get(rule);
            if (!rule.independent || !rule.enabled || rule.spellId.isEmpty() || !entry.provider.isValidSpell(rule.spellId)) {
                if (runtime != null && runtime.active != null) cancelIndependent(npc, runtime);
                continue;
            }
            if (runtime == null) {
                runtime = new RuleState();
                state.rules.put(rule, runtime);
            }
            RuleState owner = runtime;
            if (runtime.active != null) {
                if (!continues(npc, target, runtime.target, entry)) {
                    cancelIndependent(npc, runtime);
                    continue;
                }
                LivingEntity recipient = runtime.target;
                if (recipient != npc) face(npc, recipient);
                try {
                    if (NpcAnimationSync.withOwner(owner, false, () -> owner.active.tick(npc, recipient))) {
                        boolean success = runtime.active.wasSuccessful();
                        runtime.active = null;
                        if (success) {
                            runtime.completed(now, rule);
                            if (entry.provider.supportSpell(npc, rule.spellId) == null && entry.provider.requiresMeleeTarget(rule.spellId)) meleeFollowup(npc, recipient);
                        } else runtime.readyAt = now + 20;
                    }
                } catch (RuntimeException | LinkageError e) {
                    CNPCMagic.LOGGER.error("NPC {} failed during independent {}", npc.getUUID(), rule.spellId, e);
                    if (runtime.active != null) cancelIndependent(npc, runtime);
                    runtime.readyAt = now + 100;
                }
                continue;
            }
            if (!runtime.isReady(now)) continue;
            LivingEntity recipient = selectTarget(npc, target, entry);
            if (recipient == null) continue;
            if (recipient != npc) face(npc, recipient);
            try {
                runtime.active = NpcAnimationSync.withOwner(owner, false,
                    () -> top.cnpcmagic.casting.CastingService.start(npc, rule.spellId, rule.level,
                        top.cnpcmagic.casting.SpellTarget.entity(recipient), "npc_ai").cast());
                if (runtime.active != null) {
                    runtime.target = recipient;
                    speak(npc, rule);
                }
                else runtime.readyAt = now + 20;
            } catch (RuntimeException | LinkageError e) {
                runtime.readyAt = now + 100;
                NpcAnimationSync.withOwner(owner, false, () -> { NpcAnimationSync.stop(npc); return null; });
                CNPCMagic.LOGGER.error("NPC {} failed to start independent {}", npc.getUUID(), rule.spellId, e);
            }
        }
    }

    private static LivingEntity selectTarget(EntityNPCInterface npc, LivingEntity enemy, Entry entry) {
        SupportSpell support = entry.provider.supportSpell(npc, entry.rule.spellId);
        if (support == null) return enemy != null && entry.rule.conditions.test(npc, enemy, entry.rule.range) ? enemy : null;
        double range = Math.min(entry.rule.range, support.range());
        java.util.function.Predicate<LivingEntity> eligible = candidate -> supportTarget(npc, candidate, range)
            && support.needed().test(candidate) && entry.rule.conditions.test(npc, candidate, entry.rule.range);
        if (npc.hasOwner()) {
            LivingEntity owner = npc.getOwner();
            if (owner != null && eligible.test(owner)) return owner;
        } else if (enemy != null) {
            LivingEntity ally = npc.level().getEntitiesOfClass(EntityNPCInterface.class, npc.getBoundingBox().inflate(range),
                other -> other != npc && SupportSpell.ally(npc, other) && eligible.test(other)).stream()
                .min(Comparator.<LivingEntity>comparingDouble(other -> other.getHealth() / other.getMaxHealth())
                    .thenComparingDouble(npc::distanceToSqr)).orElse(null);
            if (ally != null) return ally;
        }
        return enemy != null && eligible.test(npc) ? npc : null;
    }

    private static boolean supportTarget(EntityNPCInterface npc, LivingEntity target, double range) {
        return target != null && target.isAlive() && !target.isRemoved() && !target.isSpectator()
            && target.level() == npc.level() && npc.distanceToSqr(target) <= range * range
            && (target == npc || npc.hasLineOfSight(target));
    }

    private static boolean continues(EntityNPCInterface npc, LivingEntity enemy, LivingEntity recipient, Entry entry) {
        SupportSpell support = entry.provider.supportSpell(npc, entry.rule.spellId);
        if (support == null) return enemy != null && recipient == enemy;
        return supportTarget(npc, recipient, Math.min(entry.rule.range, support.range())) && SupportSpell.ally(npc, recipient)
            && (recipient != npc || enemy != null);
    }

    private static void speak(EntityNPCInterface npc, MagicRule rule) {
        if (!rule.speechEnabled) return;
        List<String> lines = java.util.Arrays.stream(rule.speechLines).filter(line -> !line.isBlank()).toList();
        if (!lines.isEmpty()) npc.saySurrounding(new noppes.npcs.controllers.data.Line(lines.get(npc.getRandom().nextInt(lines.size()))));
    }

    private static void cancelIndependent(EntityNPCInterface npc, RuleState runtime) {
        try {
            NpcAnimationSync.withOwner(runtime, false, () -> { runtime.active.cancel(npc); return null; });
        } catch (RuntimeException | LinkageError e) {
            CNPCMagic.LOGGER.error("NPC {} failed to cancel independent cast", npc.getUUID(), e);
        } finally {
            runtime.active = null;
            runtime.readyAt = Math.max(runtime.readyAt, npc.level().getGameTime() + 20);
            NpcAnimationSync.withOwner(runtime, false, () -> { NpcAnimationSync.stop(npc); return null; });
        }
    }

    private static void cancelAll(EntityNPCInterface npc, NpcState state) {
        if (state.active != null) cancel(npc, state);
        for (RuleState runtime : new ArrayList<>(state.rules.values())) {
            if (runtime.active != null) cancelIndependent(npc, runtime);
        }
    }

    private static void cancel(EntityNPCInterface npc, NpcState state) {
        try {
            NpcAnimationSync.withOwner(state.rules.get(state.activeRule), true, () -> { state.active.cancel(npc); return null; });
        } catch (RuntimeException | LinkageError e) {
            CNPCMagic.LOGGER.error("NPC {} failed to cancel cast", npc.getUUID(), e);
        } finally {
            state.active = null;
            state.nextCast = npc.level().getGameTime() + 20;
            NpcAnimationSync.withOwner(state.rules.get(state.activeRule), true, () -> { NpcAnimationSync.stop(npc); return null; });
        }
    }

    public static void reset(EntityNPCInterface npc) {
        NpcState state = STATES.remove(npc.getUUID());
        if (state != null) cancelAll(npc, state);
        NpcAnimationSync.stopAll(npc);
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof EntityNPCInterface npc) {
            reset(npc);
            if (npc.getRemovalReason() != null && npc.getRemovalReason().shouldDestroy())
                top.cnpcmagic.data.MagicRuntimeData.get(npc.getServer()).removeSoulbound(npc.getUUID());
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        // Spell cleanup can remove auxiliary entities. Finish it before the world iterates sections to save/unload.
        List<EntityNPCInterface> npcs = new ArrayList<>();
        for (var level : event.getServer().getAllLevels()) {
            for (var entity : level.getAllEntities()) {
                if (entity instanceof EntityNPCInterface npc) npcs.add(npc);
            }
        }
        npcs.forEach(MagicCombatHandler::reset);
        STATES.clear();
        NpcAnimationSync.clear();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
        NpcAnimationSync.clear();
    }

    static void meleeFollowup(EntityNPCInterface npc, LivingEntity target) {
        float range = npc.stats.melee.getRange();
        if (target.isAlive() && npc.distanceToSqr(target) <= range * range + target.getBbWidth() && npc.hasLineOfSight(target)) {
            npc.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            npc.doHurtTarget(target);
        }
    }

    public static void face(LivingEntity npc, LivingEntity target) {
        double dx = target.getX() - npc.getX();
        double dz = target.getZ() - npc.getZ();
        double dy = target.getEyeY() - npc.getEyeY();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = (float) (Math.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float pitch = (float) (-(Math.atan2(dy, horizontal) * (180.0 / Math.PI)));
        npc.setYRot(yaw);
        npc.setXRot(pitch);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        if (npc instanceof Mob mob) mob.getLookControl().setLookAt(target, 30.0F, 30.0F);
    }

    private record Entry(MagicProvider provider, MagicRule rule) {
    }

    private static final class NpcState {
        private LivingEntity target;
        private int nextIndex;
        private long nextCast;
        private MagicCast active;
        private MagicRule activeRule;
        private boolean meleeFollowup;
        // Rule configuration is mutable; runtime ownership follows the rule instance, not its value hash.
        private final Map<MagicRule, RuleState> rules = new IdentityHashMap<>();
    }

    public static final class RuleState {
        private int casts;
        private long readyAt;
        private MagicCast active;
        private LivingEntity target;

        public boolean isReady(long now) {
            return now >= readyAt;
        }

        public boolean completed(long now, MagicRule rule) {
            if (rule.independent) {
                casts = 0;
                readyAt = now + Math.max(1, rule.cooldownTicks);
                return true;
            }
            if (++casts >= rule.casts) {
                casts = 0;
                readyAt = now + rule.cooldownTicks;
                return true;
            }
            return false;
        }
    }
}
