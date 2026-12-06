package top.cnpcmagic.verify;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.CustomEntities;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.roles.RoleFollower;
import top.cnpcmagic.CNPCMagic;
import top.cnpcmagic.casting.*;
import top.cnpcmagic.data.*;
import top.cnpcmagic.provider.MagicProviders;
import top.cnpcmagic.server.MagicCombatHandler;
import java.util.*;

/** Opt-in dedicated-server tests exercise real scheduler recipients and native effects. */
final class SupportVerification {
    private static final List<CastingService.Context> STARTS = new ArrayList<>();
    private static boolean veto;
    private static void check(boolean value, String message) { if (!value) throw new IllegalStateException(message); }
    @SubscribeEvent public static void started(SpellEvent.Before event) {
        if (event.context.source().equals("npc_ai") && event.phase.equals("spellPreCast")) {
            STARTS.add(event.context);
            if (veto) event.setCanceled(true);
        }
    }
    static void run(ServerLevel world) {
        MinecraftForge.EVENT_BUS.register(SupportVerification.class);
        List<String> failures = new ArrayList<>();
        try {
            for (boolean independent : List.of(false, true)) {
                for (String kind : List.of("heal", "buff", "damage", "mixed")) {
                    var d = SpellDefinition.template("support_verify_" + kind, SpellDefinition.Delivery.INSTANT,
                        kind.equals("heal") ? SpellDefinition.EffectType.HEALING : kind.equals("buff") ? SpellDefinition.EffectType.STATUS : SpellDefinition.EffectType.DAMAGE);
                    d.castTicks = 4; d.cooldownTicks = 0; d.filter = kind.equals("damage") ? SpellDefinition.Filter.ENEMIES : SpellDefinition.Filter.ALLIES;
                    if (kind.equals("mixed")) { var e = new SpellDefinition.Effect(); e.type = SpellDefinition.EffectType.HEALING; d.effects.add(e); }
                    SpellLibrary.get(world.getServer()).spells.put(d.id, d);
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_heal", true)) {
                    f.npc.setTarget(null); f.tick(12);
                    check(f.owner.getHealth() > 5 && f.npc.getHealth() == f.npc.getMaxHealth(), "idle hired owner actually healed " + independent);
                    check(STARTS.size() == 1 && STARTS.get(0).target().entity() == f.owner, "one cast, actual owner descriptor");
                    f.owner.setHealth(5); f.tick(20); check(STARTS.size() == 1, "rule cooldown retained");
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_buff", true)) {
                    f.npc.setTarget(null); f.tick(12);
                    check(f.owner.hasEffect(MobEffects.DAMAGE_RESISTANCE) && !f.npc.hasEffect(MobEffects.DAMAGE_RESISTANCE), "idle hired owner receives buff");
                    check(f.enemy.getHealth() == 5 && !f.enemy.hasEffect(MobEffects.DAMAGE_RESISTANCE), "enemy not supported");
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_heal", false)) {
                    var ally = f.ally(4, 10, f.enemy, 6);
                    var wrongFaction = f.ally(2, 11, f.enemy, 1);
                    var wrongTarget = f.ally(3, 10, f.owner, 1);
                    f.tick(1); var chosen = STARTS.get(0).target().entity();
                    f.ally(5, 10, f.enemy, 1); f.tick(12);
                    check(chosen == ally && ally.getHealth() > 6 && wrongFaction.getHealth() == 1 && wrongTarget.getHealth() == 1,
                        "same faction AND same target; stable recipient through windup " + independent);
                    check(f.npc.getTarget() == f.enemy, "support never overwrites combat target");
                }
                for (String exclusion : List.of("full", "far", "blocked", "disabled", "condition", "veto", "idle")) {
                    try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_heal", true)) {
                        switch (exclusion) {
                            case "full" -> f.owner.setHealth(f.owner.getMaxHealth());
                            case "far" -> f.owner.setPos(40, 90, 0);
                            case "blocked" -> { for (int y = 89; y <= 93; y++) world.setBlock(new net.minecraft.core.BlockPos(2, y, 0), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3); }
                            case "disabled" -> f.rule.enabled = false;
                            case "condition" -> { f.rule.conditions.enabled.add(RuleConditions.Type.TARGET_HEALTH); f.rule.conditions.targetHealth = 10; }
                            case "veto" -> veto = true;
                            case "idle" -> { f.npc.role = f.originalRole; f.npc.setTarget(null); }
                        }
                        f.tick(12);
                        check(f.owner.getHealth() == (exclusion.equals("full") ? f.owner.getMaxHealth() : 5), "no heal " + exclusion);
                        if (!exclusion.equals("veto")) check(STARTS.isEmpty(), "no accepted start " + exclusion);
                        veto = false;
                        if (exclusion.equals("blocked")) for (int y = 89; y <= 93; y++) world.removeBlock(new net.minecraft.core.BlockPos(2, y, 0), false);
                    }
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_heal", true)) {
                    f.tick(1); f.npc.role = f.originalRole; f.tick(12);
                    check(f.owner.getHealth() == 5, "dismissed owner cancels active support");
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_damage", true)) {
                    f.tick(12); check(f.enemy.getHealth() < 5 && f.owner.getHealth() == 5, "attack still hits enemy");
                    check(STARTS.get(0).target().entity() == f.enemy, "attack descriptor unchanged");
                }
                try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_mixed", true)) {
                    check(MagicProviders.get("cnpcmagic").supportSpell(f.npc, f.rule.spellId) == null, "mixed damage/healing never classified as support");
                }
                for (String change : List.of("faction", "target", "range", "death")) {
                    try (Fixture f = new Fixture(world, independent, "cnpcmagic:support_verify_heal", false)) {
                        var ally = f.ally(4, 10, f.enemy, 5); f.tick(1);
                        switch (change) {
                            case "faction" -> ally.faction.id = 11;
                            case "target" -> ally.setTarget(f.owner);
                            case "range" -> ally.setPos(40, 90, 0);
                            case "death" -> ally.setHealth(0);
                        }
                        f.tick(12);
                        check(ally.getHealth() == (change.equals("death") ? 0 : 5), "active ally support cancelled on " + change);
                    }
                }
                for (var delivery : SpellDefinition.Delivery.values()) {
                    if (delivery == SpellDefinition.Delivery.SELF) continue;
                    var d = SpellDefinition.template("support_delivery_" + delivery.name().toLowerCase(Locale.ROOT), delivery, SpellDefinition.EffectType.HEALING);
                    d.filter = independent ? SpellDefinition.Filter.ALL : SpellDefinition.Filter.ALLIES;
                    d.castTicks = 2; d.cooldownTicks = 0; d.duration = 20; d.radius = 4;
                    SpellLibrary.get(world.getServer()).spells.put(d.id, d);
                    for (boolean hired : List.of(false, true)) try (Fixture f = new Fixture(world, independent, d.id, hired)) {
                        LivingEntity recipient = hired ? f.owner : f.ally(4, 10, f.enemy, 5);
                        if (hired) f.npc.setTarget(null);
                        var wrongFaction = f.ally(3, 11, f.enemy, 1); wrongFaction.setPos(3, 90, 2);
                        var wrongTarget = f.ally(5, 10, f.owner, 1); wrongTarget.setPos(5, 90, 2);
                        f.tick(60);
                        if (recipient.getHealth() <= 5) failures.add("builtin support delivery " + delivery + " hired=" + hired + " independent=" + independent
                            + " starts=" + STARTS.size() + " result=" + (STARTS.isEmpty() ? "none" : CastingService.result(STARTS.get(0).instanceId().toString()).state()));
                        check(wrongFaction.getHealth() == 1 && wrongTarget.getHealth() == 1 && f.enemy.getHealth() == 5,
                            "builtin support delivery excludes unrelated " + delivery);
                    } catch (IllegalStateException error) { failures.add(error.getMessage()); }
                }
            }
            CNPCMagic.LOGGER.info("REWRITE PASS support: ordered/independent actual owner healing/buff while idle, faction AND shared target, stable recipients, dismissal, range/sight/full/condition/off/veto/cooldown, attack isolation");
            int nativeCases = 0;
            List<String> nativeIds = new ArrayList<>(List.of("irons_spellbooks:heal", "irons_spellbooks:greater_heal", "irons_spellbooks:blessing_of_life", "irons_spellbooks:haste", "irons_spellbooks:oakskin",
                "irons_spellbooks:spider_aspect", "irons_spellbooks:invisibility", "irons_spellbooks:evasion", "irons_spellbooks:echoing_strikes",
                "irons_spellbooks:angel_wing", "irons_spellbooks:gluttony", "irons_spellbooks:heartstop", "irons_spellbooks:abyssal_shroud", "irons_spellbooks:planar_sight",
                "irons_spellbooks:healing_circle", "irons_spellbooks:cloud_of_regeneration", "irons_spellbooks:fortify", "irons_spellbooks:cleanse",
                "goety:soul_heal_focus", "goety:iron_hide_focus",
                "ebwizardry:heal", "ebwizardry:greater_heal", "ebwizardry:heal_ally", "ebwizardry:group_heal", "ebwizardry:ward",
                "ars_nouveau:glyph_touch+ars_nouveau:glyph_heal", "ars_nouveau:glyph_touch+ars_nouveau:glyph_invisibility",
                "ars_nouveau:glyph_touch+ars_nouveau:glyph_slowfall", "ars_nouveau:glyph_touch+ars_nouveau:glyph_glide",
                "ars_nouveau:glyph_touch+ars_nouveau:glyph_bounce", "ars_nouveau:glyph_touch+ars_nouveau:glyph_sense_magic",
                "ars_nouveau:glyph_self+ars_nouveau:glyph_heal", "ars_nouveau:glyph_underfoot+ars_nouveau:glyph_heal",
                "ars_nouveau:glyph_projectile+ars_nouveau:glyph_heal"));
            if (MagicProviders.get("ebwizardry") != null)
                for (String id : top.cnpcmagic.compat.ebwizardry.EbWizardryAdapter.getSpellIds())
                    if (!nativeIds.contains(id) && MagicProviders.get("ebwizardry").supportSpell(null, id) != null) nativeIds.add(id);
            for (String id : nativeIds) {
                var provider = MagicProviders.forSpell(id);
                if (provider == null) continue;
                check(provider.isValidSpell(id), "native support ID " + id);
                for (boolean hired : List.of(false, true)) for (boolean independent : List.of(false, true)) {
                    try (Fixture f = new Fixture(world, independent, id, hired)) {
                        LivingEntity recipient = hired ? f.owner : f.ally(4, 10, f.enemy, 5);
                        boolean cleanse = id.endsWith(":cleanse");
                        if (cleanse) {
                            recipient.setPos(2, 90, 0);
                            recipient.addEffect(new net.minecraft.world.effect.MobEffectInstance(MobEffects.POISON, 1000));
                        }
                        if (hired) f.npc.setTarget(null);
                        var support = provider.supportSpell(f.npc, id);
                        check(support != null && support.needed().test(recipient), "native classification " + id);
                        var wrongFaction = f.ally(2, 11, f.enemy, 1); wrongFaction.setPos(2, 90, 2);
                        var wrongTarget = f.ally(3, 10, f.owner, 1); wrongTarget.setPos(3, 90, 2);
                        f.rule.cooldownTicks = 1000;
                        boolean healing = id.contains("heal") || id.endsWith("blessing_of_life") || id.endsWith("cloud_of_regeneration");
                        boolean applied = false;
                        for (int tick = 0; tick < 260; tick++) {
                            f.tick(1);
                            applied |= cleanse ? !recipient.hasEffect(MobEffects.POISON) : healing ? recipient.getHealth() > 5 : !recipient.getActiveEffects().isEmpty();
                            check(f.enemy.getHealth() == 5 && f.enemy.getActiveEffects().isEmpty(), "native enemy untouched " + id);
                            check(wrongFaction.getHealth() == 1 && wrongTarget.getHealth() == 1
                                && wrongFaction.getActiveEffects().isEmpty() && wrongTarget.getActiveEffects().isEmpty(), "native area relation exclusions " + id);
                            if (!id.endsWith("group_heal") && !id.endsWith("fortify") && !id.endsWith("cloud_of_regeneration"))
                                check(f.npc.getActiveEffects().isEmpty(), "native self buff redirected " + id);
                        }
                        check(applied, "native support actually applies " + id + " hired=" + hired);
                        check(STARTS.size() == 1 && STARTS.get(0).target().entity() == recipient, "native cast recipient and cooldown " + id);
                        CNPCMagic.LOGGER.info("REWRITE SUPPORT native pass {} hired={} independent={}", id, hired, f.rule.independent);
                        nativeCases++;
                    } catch (IllegalStateException error) {
                        failures.add(error.getMessage());
                        CNPCMagic.LOGGER.error("REWRITE SUPPORT case failed {} hired={} independent={}: {}", id, hired, independent, error.getMessage());
                    }
                }
            }
            check(failures.isEmpty(), "support failures: " + failures);
            CNPCMagic.LOGGER.info("REWRITE PASS support native: {} real owner/ally spell cases across installed providers", nativeCases);
        } finally { veto = false; STARTS.clear(); MinecraftForge.EVENT_BUS.unregister(SupportVerification.class); }
    }
    private static final class Fixture implements AutoCloseable {
        final ServerLevel world;
        final EntityNPCInterface npc;
        final LivingEntity enemy;
        final FakePlayer owner;
        final noppes.npcs.roles.RoleInterface originalRole;
        final MagicRule rule = new MagicRule();
        final List<LivingEntity> entities = new ArrayList<>();
        final Set<net.minecraft.world.entity.Entity> existing = new HashSet<>();
        Fixture(ServerLevel world, boolean independent, String spellId, boolean hired) {
            STARTS.clear(); this.world = world;
            world.getAllEntities().forEach(existing::add);
            for (int x = -1; x <= 10; x++) for (int z = -1; z <= 3; z++)
                world.setBlock(new net.minecraft.core.BlockPos(x, 89, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
            npc = CustomEntities.entityCustomNpc.create(world); npc.moveTo(0, 90, 0, -90, 0); npc.setNoAi(true);
            originalRole = npc.role;
            npc.faction = new noppes.npcs.controllers.data.Faction(); npc.faction.id = 10;
            world.addFreshEntity(npc); entities.add(npc);
            enemy = EntityType.HUSK.create(world); enemy.moveTo(8, 90, 0, 0, 0); enemy.setHealth(5); ((net.minecraft.world.entity.Mob)enemy).setNoAi(true);
            world.addFreshEntity(enemy); entities.add(enemy); npc.setTarget(enemy);
            owner = new FakePlayer(world, new GameProfile(UUID.randomUUID(), "SupportOwner")); owner.moveTo(4, 90, 0, 0, 0); owner.setHealth(5);
            world.addNewPlayer(owner); entities.add(owner);
            if (hired) { var follower = new RoleFollower(npc); npc.role = follower; follower.setOwner(owner); follower.owner = owner; follower.infiniteDays = true; }
            rule.enabled = true; rule.independent = independent; rule.spellId = spellId; rule.range = 16; rule.cooldownTicks = 200; rule.casts = 1; rule.conditions.enabled.clear();
            MagicDataStore.get(world.getServer()).setRules(npc.getUUID(), MagicProviders.forSpell(spellId).getId(), List.of(rule));
        }
        EntityNPCInterface ally(double x, int faction, LivingEntity target, float health) {
            var ally = CustomEntities.entityCustomNpc.create(world); ally.moveTo(x, 90, 0, 0, 0); ally.setNoAi(true);
            ally.faction = new noppes.npcs.controllers.data.Faction(); ally.faction.id = faction; ally.setTarget(target); ally.setHealth(health);
            world.addFreshEntity(ally); entities.add(ally); return ally;
        }
        void tick(int count) {
            for (int i = 0; i < count; i++) {
                world.getServer().getWorldData().overworldData().setGameTime(world.getGameTime() + 1);
                MagicCombatHandler.onLivingTick(new LivingEvent.LivingTickEvent(npc));
                var auxiliaries = new ArrayList<net.minecraft.world.entity.Entity>();
                world.getAllEntities().forEach(entity -> { if (!existing.contains(entity) && !entities.contains(entity) && !entity.isRemoved()) auxiliaries.add(entity); });
                auxiliaries.forEach(entity -> { entity.tickCount++; entity.tick(); });
                for (LivingEntity entity : entities) for (var effect : new ArrayList<>(entity.getActiveEffects()))
                    if (!effect.tick(entity, () -> {})) entity.removeEffect(effect.getEffect());
            }
        }
        public void close() {
            MagicCombatHandler.reset(npc);
            var created = new ArrayList<net.minecraft.world.entity.Entity>();
            world.getAllEntities().forEach(entity -> { if (!existing.contains(entity)) created.add(entity); });
            created.forEach(net.minecraft.world.entity.Entity::discard);
        }
    }
}
