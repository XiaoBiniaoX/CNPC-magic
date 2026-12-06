package top.cnpcmagic.compat.iron;

import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import io.redspace.ironsspellbooks.api.spells.CastType;
import io.redspace.ironsspellbooks.api.magic.SpellSelectionManager;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.capabilities.magic.SyncedSpellData;
import io.redspace.ironsspellbooks.capabilities.magic.TelekinesisData;
import io.redspace.ironsspellbooks.spells.CastingMobAimingData;
import io.redspace.ironsspellbooks.spells.ender.TeleportSpell;
import io.redspace.ironsspellbooks.spells.fire.BurningDashSpell;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import top.cnpcmagic.provider.MagicCast;
import top.cnpcmagic.provider.SupportSpell;
import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import top.cnpcmagic.server.NpcAnimationSync;
import top.cnpcmagic.server.SpellMobility;

import java.util.List;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.function.Supplier;

public final class IronAdapter {
    private static final ThreadLocal<CastData> INVOKING = new ThreadLocal<>();
    private static final Set<Session> CONTROLS = Collections.newSetFromMap(new IdentityHashMap<>());
    private static final Set<String> PLAYER_ONLY = Set.of(
        "irons_spellbooks:summon_ender_chest", "irons_spellbooks:recall", "irons_spellbooks:pocket_dimension"
    );
    private IronAdapter() {
    }

    public static AbstractSpell getSpell(String spellId) {
        if (spellId == null || spellId.isEmpty()) {
            return null;
        }
        return SpellRegistry.getSpell(spellId);
    }

    public static List<AbstractSpell> getEnabledSpells() {
        return SpellRegistry.getEnabledSpells().stream().filter(IronAdapter::isSupportedSpell).toList();
    }

    public static boolean isSupportedSpell(AbstractSpell spell) {
        return spell != null && spell != SpellRegistry.none() && spell.isEnabled()
            && !PLAYER_ONLY.contains(spell.getSpellId());
    }

    public static SupportSpell supportSpell(String id) {
        return switch (id) {
            case "irons_spellbooks:heal", "irons_spellbooks:greater_heal", "irons_spellbooks:blessing_of_life",
                 "irons_spellbooks:healing_circle" -> SupportSpell.healing(32);
            case "irons_spellbooks:cloud_of_regeneration" -> new SupportSpell(5,
                target -> target.getHealth() < target.getMaxHealth() && !target.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION));
            case "irons_spellbooks:fortify" -> SupportSpell.buff(8, MobEffectRegistry.FORTIFY.get());
            case "irons_spellbooks:haste" -> SupportSpell.buff(32, MobEffectRegistry.HASTENED.get());
            case "irons_spellbooks:oakskin" -> SupportSpell.buff(32, MobEffectRegistry.OAKSKIN.get());
            case "irons_spellbooks:spider_aspect" -> SupportSpell.buff(32, MobEffectRegistry.SPIDER_ASPECT.get());
            case "irons_spellbooks:invisibility" -> SupportSpell.buff(32, net.minecraft.world.effect.MobEffects.INVISIBILITY);
            case "irons_spellbooks:evasion" -> SupportSpell.buff(32, MobEffectRegistry.EVASION.get());
            case "irons_spellbooks:echoing_strikes" -> SupportSpell.buff(32, MobEffectRegistry.ECHOING_STRIKES.get());
            case "irons_spellbooks:angel_wing" -> SupportSpell.buff(32, MobEffectRegistry.ANGEL_WINGS.get());
            case "irons_spellbooks:gluttony" -> SupportSpell.buff(32, MobEffectRegistry.GLUTTONY.get());
            case "irons_spellbooks:heartstop" -> SupportSpell.buff(32, MobEffectRegistry.HEARTSTOP.get());
            case "irons_spellbooks:abyssal_shroud" -> SupportSpell.buff(32, MobEffectRegistry.ABYSSAL_SHROUD.get());
            case "irons_spellbooks:planar_sight" -> SupportSpell.buff(32, MobEffectRegistry.PLANAR_SIGHT.get());
            case "irons_spellbooks:cleanse" -> new SupportSpell(3,
                target -> target.getActiveEffects().stream().anyMatch(effect -> effect.getEffect().getCategory() == net.minecraft.world.effect.MobEffectCategory.HARMFUL));
            default -> null;
        };
    }

    public static MagicCast startCast(LivingEntity caster, String spellId, int level, LivingEntity target) {
        AbstractSpell spell = getSpell(spellId);
        if (!isSupportedSpell(spell)) {
            return null;
        }
        MagicData nativeData = MagicData.getPlayerMagicData(caster);
        if (nativeData == null || nativeData.isCasting()) {
            return null;
        }
        // Each session owns casting/aiming data; native player ticks must not advance it, nor sibling casts overwrite it.
        MagicData magicData = new MagicData(true);
        if (SpellMobility.teleport(spellId)) return new MovementSession(caster, target, spell, level, magicData);
        return withData(caster, magicData, () -> prepareCast(caster, spellId, level, target, spell, magicData, null));
    }

    public static MagicData persistentData(LivingEntity caster) {
        CastData previous = INVOKING.get();
        INVOKING.remove();
        try { return MagicData.getPlayerMagicData(caster); }
        finally { if (previous != null) INVOKING.set(previous); }
    }

    public static boolean releaseControlled(LivingEntity entity) {
        boolean released = false;
        for (Session session : new ArrayList<>(CONTROLS)) {
            if (session.controlled == entity) { session.cancel(session.caster); released = true; }
        }
        return released;
    }

    public static double teleportRange(AbstractSpell spell, int level, LivingEntity caster) {
        return spell.getSpellId().equals("irons_spellbooks:frost_step")
            ? (8 + (level - 1) * 0.5) * spell.getEntityPowerMultiplier(caster)
            : Utils.softCapFormula(spell.getEntityPowerMultiplier(caster)) * spell.getSpellPower(level, null);
    }

    /** Optional Mixin hook, only substitutes data during this session's synchronous native calls. */
    public static MagicData getCastData(LivingEntity caster) {
        CastData current = INVOKING.get();
        return current != null && current.caster == caster ? current.data : null;
    }

    private static <T> T withData(LivingEntity caster, MagicData data, Supplier<T> action) {
        CastData previous = INVOKING.get();
        INVOKING.set(new CastData(caster, data));
        try {
            return action.get();
        } finally {
            if (previous == null) INVOKING.remove();
            else INVOKING.set(previous);
        }
    }

    private record CastData(LivingEntity caster, MagicData data) {
    }

    private static MagicCast prepareCast(LivingEntity caster, String spellId, int level, LivingEntity target,
                                         AbstractSpell spell, MagicData magicData, Vec3 destination) {
        if (magicData.getSyncedData().getServerPlayerId() != caster.getId()) {
            magicData.setSyncedData(new SyncedSpellData(caster));
        }
        magicData.resetAdditionalCastData();
        try {
            if (!spell.checkPreCastConditions(caster.level(), level, caster, magicData)) {
                magicData.resetAdditionalCastData();
                return null;
            }
            switch (spellId) {
                case "irons_spellbooks:haste", "irons_spellbooks:blessing_of_life", "irons_spellbooks:healing_circle" -> {
                    if (SupportSpell.recipient(caster) == target)
                        magicData.setAdditionalCastData(new io.redspace.ironsspellbooks.capabilities.magic.TargetEntityCastData(target));
                }
                case "irons_spellbooks:teleport", "irons_spellbooks:frost_step", "irons_spellbooks:blood_step" -> {
                    if (destination == null || !SpellMobility.valid(caster, destination, teleportRange(spell, level, caster), true)) return null;
                    magicData.setAdditionalCastData(new TeleportSpell.TeleportData(destination));
                }
                case "irons_spellbooks:burning_dash" ->
                    magicData.setAdditionalCastData(new BurningDashSpell.BurningDashDirectionOverrideCastData());
                case "irons_spellbooks:ray_of_siphoning" -> {
                    CastingMobAimingData aiming = new CastingMobAimingData();
                    if (caster instanceof Mob) {
                        aiming.updateAim(target, 1);
                        magicData.setAdditionalCastData(aiming);
                    }
                }
            }
            int duration = Math.max(0, spell.getEffectiveCastTime(level, caster));
            magicData.initiateCast(spell, level, duration, caster instanceof Player ? CastSource.COMMAND : CastSource.MOB,
                SpellSelectionManager.MAINHAND);
            spell.onServerPreCast(caster.level(), level, caster, magicData);
            NpcAnimationSync.play(caster, spell.getCastStartAnimation().getForPlayer().map(Object::toString).orElse(""),
                Math.max(10, duration));
            return new Session(caster, spell, level, magicData);
        } catch (RuntimeException | LinkageError e) {
            magicData.resetCastingState();
            magicData.resetAdditionalCastData();
            throw e;
        }
    }

    private static final class MovementSession implements MagicCast {
        private final AbstractSpell spell;
        private final int level;
        private final MagicData data;
        private final SpellMobility.Plan plan;
        private final double range;
        private int ticks;
        private MagicCast delegate;
        private boolean finished;

        MovementSession(LivingEntity caster, LivingEntity target, AbstractSpell spell, int level, MagicData data) {
            this.spell = spell; this.level = level; this.data = data;
            range = teleportRange(spell, level, caster);
            var threat = SpellMobility.threat(caster, target);
            plan = SpellMobility.plan(caster, target, range, threat != null || caster.getHealth() < caster.getMaxHealth() * 0.35, threat);
        }
        public boolean tick(LivingEntity caster, LivingEntity target) {
            if (finished) return true;
            if (delegate == null) {
                if (!plan.result().isDone() && ++ticks < 20) return false;
                Vec3 destination = SpellMobility.choose(caster, plan, range);
                if (destination == null) { finished = true; return true; }
                delegate = withData(caster, data, () -> prepareCast(caster, spell.getSpellId(), level, target, spell, data, destination));
                if (delegate == null) { finished = true; return true; }
            }
            finished = delegate.tick(caster, target);
            if (finished && delegate.wasSuccessful() && caster instanceof Mob mob) mob.getNavigation().stop();
            return finished;
        }
        public boolean wasSuccessful() { return finished && delegate != null && delegate.wasSuccessful(); }
        public void cancel(LivingEntity caster) {
            finished = true; plan.result().cancel(false);
            if (delegate != null) delegate.cancel(caster);
        }
    }

    private static final class Session implements MagicCast {
        private final LivingEntity caster;
        private final LivingEntity controlled;
        private final AbstractSpell spell;
        private final int level;
        private final MagicData data;
        private boolean successful;
        private boolean finished;

        private Session(LivingEntity caster, AbstractSpell spell, int level, MagicData data) {
            this.caster = caster;
            this.spell = spell;
            this.level = level;
            this.data = data;
            controlled = data.getAdditionalCastData() instanceof TelekinesisData control
                ? control.getTarget((ServerLevel)caster.level()) : null;
            if (controlled != null) CONTROLS.add(this);
        }

        @Override
        public boolean tick(LivingEntity caster, LivingEntity target) {
            return withData(caster, data, () -> tickScoped(caster, target));
        }

        private boolean tickScoped(LivingEntity caster, LivingEntity target) {
            if (finished) {
                return true;
            }
            if (controlled != null && (!controlled.isAlive() || controlled.isRemoved() || controlled.level() != caster.level()
                || ((TelekinesisData)data.getAdditionalCastData()).getTarget((ServerLevel)caster.level()) != controlled)) {
                cancel(caster); return true;
            }
            if (!data.isCasting()) {
                cancel(caster);
                return true;
            }
            if (data.getAdditionalCastData() instanceof CastingMobAimingData aiming) {
                aiming.updateAim(target, 1);
            }
            data.handleCastDuration();
            spell.onServerCastTick(caster.level(), level, caster, data);
            int remaining = data.getCastDurationRemaining();
            if (remaining <= 0) {
                if (spell.getCastType() != CastType.CONTINUOUS) {
                    Vec3 origin = caster.position();
                    if (SpellMobility.teleport(spell.getSpellId()) && (!(data.getAdditionalCastData() instanceof TeleportSpell.TeleportData teleport)
                        || !SpellMobility.valid(caster, teleport.getTeleportTargetPosition(), teleportRange(spell, level, caster), true))) {
                        cancel(caster); return true;
                    }
                    spell.onCast(caster.level(), level, caster, data.getCastSource(), data);
                    successful = !SpellMobility.teleport(spell.getSpellId()) || caster.position().distanceToSqr(origin) > 0.5;
                }
                complete(caster, false);
                return true;
            }
            if (spell.getCastType() == CastType.CONTINUOUS && (remaining + 1) % 10 == 0) {
                spell.onCast(caster.level(), level, caster, data.getCastSource(), data);
                successful = true;
            }
            return false;
        }

        @Override
        public boolean wasSuccessful() {
            return successful;
        }

        @Override
        public void cancel(LivingEntity caster) {
            successful = false;
            withData(caster, data, () -> { complete(caster, true); return null; });
        }

        private void complete(LivingEntity caster, boolean cancelled) {
            if (finished) {
                return;
            }
            finished = true;
            try {
                spell.onServerCastComplete(caster.level(), level, caster, data, cancelled);
            } finally {
                CONTROLS.remove(this);
                if (controlled != null) IronCombat.clearMotion(controlled);
                data.resetCastingState();
                data.resetAdditionalCastData();
                if (cancelled) {
                    NpcAnimationSync.stop(caster);
                } else {
                    NpcAnimationSync.play(caster,
                        spell.getCastFinishAnimation().getForPlayer().map(Object::toString).orElse(""), 10);
                }
            }
        }
    }
}
