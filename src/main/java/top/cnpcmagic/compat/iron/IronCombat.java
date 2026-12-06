package top.cnpcmagic.compat.iron;

import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.events.SpellTeleportEvent;
import io.redspace.ironsspellbooks.api.util.Utils;
import io.redspace.ironsspellbooks.datagen.DamageTypeTagGenerator;
import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.server.SpellMobility;

import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/** NPC-only native effect integration; player spell behavior is left to Iron. */
public final class IronCombat {
    private IronCombat() {}
    private static final Map<LivingEntity, Dodge> DODGES = new WeakHashMap<>();
    private static final Set<UUID> RESPAWNS = new HashSet<>();
    private static final Map<UUID, LivingEntity> DEATH_CLEANUP = new HashMap<>();
    private static final class Dodge {
        SpellMobility.Plan plan;
        long plannedAt, nextDodge;
    }

    public static void initializeEvasion(LivingEntity npc, int amplifier) {
        IronAdapter.persistentData(npc).getSyncedData().setEvasionHitsRemaining(amplifier);
        DODGES.remove(npc);
    }

    public static void tick(EntityNPCInterface npc, LivingEntity target, SpellMobility.Threat threat) {
        if (!npc.hasEffect(MobEffectRegistry.EVASION.get())) { DODGES.remove(npc); return; }
        Dodge dodge = warm(npc, target, threat);
        if (threat != null && npc.level().getGameTime() >= dodge.nextDodge) evade(npc, target, threat);
    }

    private static Dodge warm(LivingEntity npc, LivingEntity target, SpellMobility.Threat threat) {
        Dodge dodge = DODGES.computeIfAbsent(npc, key -> new Dodge());
        long now = npc.level().getGameTime();
        if (dodge.plan == null || now - dodge.plannedAt >= 6 || npc.position().distanceToSqr(dodge.plan.origin()) > 4) {
            if (dodge.plan != null) dodge.plan.result().cancel(false);
            dodge.plan = SpellMobility.plan(npc, target, 12, true, threat);
            dodge.plannedAt = now;
        }
        return dodge;
    }

    public static boolean react(LivingEntity npc, DamageSource damage) {
        if (npc.level().isClientSide || damage.is(DamageTypeTags.IS_FALL) || damage.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
            || damage.is(DamageTypeTagGenerator.BYPASS_EVASION)) return false;
        LivingEntity attacker = damage.getEntity() instanceof LivingEntity living ? living : null;
        var direct = damage.getDirectEntity();
        var threat = direct == null ? null : new SpellMobility.Threat(direct, direct.position(), direct.getDeltaMovement());
        return evade(npc, attacker, threat);
    }

    private static boolean evade(LivingEntity npc, LivingEntity target, SpellMobility.Threat threat) {
        if (!npc.hasEffect(MobEffectRegistry.EVASION.get())) return false;
        var charges = IronAdapter.persistentData(npc).getSyncedData();
        if (charges.getEvasionHitsRemaining() < 0) { npc.removeEffect(MobEffectRegistry.EVASION.get()); return false; }
        Dodge dodge = warm(npc, target, threat);
        Vec3 destination = SpellMobility.choose(npc, dodge.plan, 12);
        if (destination == null) return false;
        Vec3 origin = npc.position();
        if (Utils.handleSpellTeleport(SpellRegistry.EVASION_SPELL.get(), npc, destination)
            || npc.position().distanceToSqr(origin) < 0.5) return false;
        charges.subtractEvasionHit();
        if (charges.getEvasionHitsRemaining() < 0) npc.removeEffect(MobEffectRegistry.EVASION.get());
        if (npc instanceof net.minecraft.world.entity.Mob mob) mob.getNavigation().stop();
        npc.resetFallDistance();
        dodge.nextDodge = npc.level().getGameTime() + 6;
        dodge.plan.result().cancel(false); dodge.plan = null;
        ServerLevel world = (ServerLevel)npc.level();
        for (Vec3 point : new Vec3[]{origin, npc.position()}) {
            world.sendParticles(ParticleTypes.PORTAL, point.x, point.y + npc.getBbHeight() / 2, point.z, 40, 0.3, 0.5, 0.3, 0.03);
            world.playSound(null, point.x, point.y, point.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1, 1);
        }
        return true;
    }

    public static void clearMotion(LivingEntity entity) {
        entity.setDeltaMovement(Vec3.ZERO);
        entity.hurtMarked = true;
        entity.resetFallDistance();
        entity.removeEffect(MobEffectRegistry.AIRBORNE.get());
        entity.removeEffect(MobEffectRegistry.ANTIGRAVITY.get());
        if (entity instanceof ServerPlayer player && player.connection != null)
            player.connection.send(new ClientboundSetEntityMotionPacket(player));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void teleporting(SpellTeleportEvent event) {
        if (!(event.getEntity() instanceof EntityNPCInterface npc) || npc.level().isClientSide) return;
        String id = event.getSpell().getSpellId();
        var data = IronAdapter.getCastData(npc);
        double range;
        if (id.equals("irons_spellbooks:evasion")) range = 12;
        else if (SpellMobility.teleport(id) && data != null)
            range = IronAdapter.teleportRange(event.getSpell(), data.getSyncedData().getCastingSpellLevel(), npc);
        else return;
        if (!SpellMobility.valid(npc, new Vec3(event.getTargetX(), event.getTargetY(), event.getTargetZ()), range, true))
            event.setCanceled(true);
    }

    @SubscribeEvent public static void died(LivingDeathEvent event) {
        if (event.getEntity().level().isClientSide) return;
        if (IronAdapter.releaseControlled(event.getEntity()) && event.getEntity() instanceof ServerPlayer player) {
            RESPAWNS.add(player.getUUID());
            DEATH_CLEANUP.put(player.getUUID(), player);
        }
        DODGES.remove(event.getEntity());
    }
    @SubscribeEvent public static void cloned(PlayerEvent.Clone event) {
        if (!event.getEntity().level().isClientSide && RESPAWNS.contains(event.getEntity().getUUID())) clearMotion(event.getEntity());
    }
    @SubscribeEvent public static void respawned(PlayerEvent.PlayerRespawnEvent event) {
        if (RESPAWNS.remove(event.getEntity().getUUID())) clearMotion(event.getEntity());
    }
    @SubscribeEvent public static void tickEnd(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // Player.die may set death knockback after LivingDeathEvent has returned.
        DEATH_CLEANUP.values().forEach(IronCombat::clearMotion);
        DEATH_CLEANUP.clear();
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        IronAdapter.releaseControlled(event.getEntity()); RESPAWNS.remove(event.getEntity().getUUID());
    }
    @SubscribeEvent public static void left(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity entity) {
            IronAdapter.releaseControlled(entity); DODGES.remove(entity);
        }
    }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { DODGES.clear(); RESPAWNS.clear(); DEATH_CLEANUP.clear(); }
}
