package top.cnpcmagic.verify;

import com.mojang.authlib.GameProfile;
import io.redspace.ironsspellbooks.capabilities.magic.TelekinesisData;
import io.redspace.ironsspellbooks.registries.MobEffectRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.world.level.GameType;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import noppes.npcs.CustomEntities;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.CNPCMagic;
import top.cnpcmagic.casting.CastingService;
import top.cnpcmagic.casting.SpellTarget;
import top.cnpcmagic.compat.iron.IronAdapter;
import top.cnpcmagic.provider.MagicCast;
import top.cnpcmagic.server.MagicCombatHandler;
import top.cnpcmagic.server.SpellMobility;

import java.util.UUID;
import java.util.ArrayList;
import net.minecraft.world.entity.Entity;

/** Opt-in isolated dedicated-server checks. Runs real NPC casts and Forge damage/death events. */
public final class MobilityVerification {
    private static ServerLevel world;
    private static EntityNPCInterface npc;
    private static Mob target;
    private static MagicCast cast;
    private static int stage, tick, hits;
    private static Vec3 origin;
    private static ServerPlayer controlled;
    private static Arrow arrow;
    private static final String[] STAGES = {"safety", "teleport", "frost_step", "blood_step", "evasion1", "evasion3",
        "evasion5", "blocked", "projectile", "telekinesis", "pathfinding"};

    @SubscribeEvent public static void started(ServerStartedEvent event) {
        world = event.getServer().overworld();
        world.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, event.getServer());
        world.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, event.getServer());
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) world.setChunkForced(x, z, true);
        for (BlockPos pos : BlockPos.betweenClosed(-40, 79, -40, 40, 79, 40)) world.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
        CNPCMagic.LOGGER.info("MOBILITY START pathfinding={}", ModList.get().isLoaded("npcpathfindinglegacy"));
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
    private static void pass(String message) { CNPCMagic.LOGGER.info("MOBILITY PASS {}", message); }
    private static void fixture() {
        if (cast != null) cast.cancel(npc);
        if (npc != null) npc.discard();
        if (target != null) target.discard();
        if (arrow != null) { arrow.discard(); arrow = null; }
        // Native frost_step leaves a collidable decoy. Each scenario starts without previous spell constructs.
        var leftovers = new ArrayList<Entity>(); world.getAllEntities().forEach(leftovers::add);
        leftovers.forEach(Entity::discard);
        cast = null; hits = 0;
        npc = CustomEntities.entityCustomNpc.create(world);
        target = EntityType.PILLAGER.create(world);
        npc.moveTo(0.5, 80.01, 0.5, -90, 0); npc.setNoAi(true); npc.setPersistenceRequired();
        target.moveTo(10.5, 80.01, 0.5, 90, 0); target.setNoAi(true); target.setPersistenceRequired();
        npc.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); npc.setHealth(200);
        target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(200); target.setHealth(200);
        world.addFreshEntity(npc); world.addFreshEntity(target);
        npc.setTarget(target); target.setTarget(npc);
        MagicCombatHandler.face(npc, target);
        origin = npc.position();
    }
    private static void start(String id, int level) {
        var attempt = CastingService.start(npc, "irons_spellbooks:" + id, level, SpellTarget.entity(target), "verify_mobility");
        cast = attempt.cast();
        require(cast != null, id + " rejected " + attempt.result().code());
    }
    private static boolean advance() {
        if (cast == null) return false;
        if (!cast.tick(npc, target)) return false;
        require(cast.wasSuccessful(), "cast failed: " + STAGES[stage]);
        cast = null; return true;
    }
    private static void next() { pass(STAGES[stage]); stage++; tick = 0; }

    private static ServerPlayer player(GameProfile profile) {
        ServerPlayer player = new ServerPlayer(world.getServer(), world, profile);
        player.connection = new ServerGamePacketListenerImpl(world.getServer(), new Connection(PacketFlow.SERVERBOUND), player) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener listener) {}
        };
        player.setGameMode(GameType.SURVIVAL);
        return player;
    }

    @SubscribeEvent public static void tick(TickEvent.ServerTickEvent event) {
        if (world == null || event.phase != TickEvent.Phase.END) return;
        try {
            if (stage == STAGES.length) {
                pass("COMPLETE cases=" + stage); world = null; return;
            }
            if (++tick == 1) fixture();
            require(tick < 200, "timeout " + STAGES[stage]);
            MagicCombatHandler.face(npc, target);
            switch (STAGES[stage]) {
                case "safety" -> {
                    Vec3 point = new Vec3(6.5, 80.01, 0.5);
                    require(SpellMobility.valid(npc, point, 12, true), "open floor rejected");
                    require(!SpellMobility.valid(npc, point, 3, true), "range bypass");
                    world.setBlock(new BlockPos(3, 80, 0), Blocks.STONE.defaultBlockState(), 3);
                    world.setBlock(new BlockPos(3, 81, 0), Blocks.STONE.defaultBlockState(), 3);
                    require(!SpellMobility.valid(npc, point, 12, true), "wall bypass");
                    world.setBlock(new BlockPos(3, 80, 0), Blocks.AIR.defaultBlockState(), 3);
                    world.setBlock(new BlockPos(3, 81, 0), Blocks.AIR.defaultBlockState(), 3);
                    world.setBlock(new BlockPos(6, 79, 0), Blocks.MAGMA_BLOCK.defaultBlockState(), 3);
                    require(!SpellMobility.valid(npc, point, 12, true), "magma accepted");
                    world.setBlock(new BlockPos(6, 79, 0), Blocks.AIR.defaultBlockState(), 3);
                    require(!SpellMobility.valid(npc, point, 12, true), "void accepted");
                    world.setBlock(new BlockPos(6, 79, 0), Blocks.STONE.defaultBlockState(), 3);
                    world.setBlock(new BlockPos(6, 80, 0), Blocks.WATER.defaultBlockState(), 3);
                    require(!SpellMobility.valid(npc, point, 12, true), "water accepted");
                    world.setBlock(new BlockPos(6, 80, 0), Blocks.AIR.defaultBlockState(), 3);
                    var plan = SpellMobility.plan(npc, target, 12, false, null);
                    for (Vec3 candidate : plan.candidates()) for (int y = 80; y <= 82; y++)
                        world.setBlock(new BlockPos((int)Math.floor(candidate.x), y, (int)Math.floor(candidate.z)), Blocks.STONE.defaultBlockState(), 3);
                    require(SpellMobility.choose(npc, plan, 12) == null, "stale obstacle accepted");
                    for (Vec3 candidate : plan.candidates()) for (int y = 80; y <= 82; y++)
                        world.setBlock(new BlockPos((int)Math.floor(candidate.x), y, (int)Math.floor(candidate.z)), Blocks.AIR.defaultBlockState(), 3);
                    next();
                }
                case "teleport", "frost_step", "blood_step" -> {
                    if (tick == 2) start(STAGES[stage], 3);
                    if (advance()) {
                        double range = IronAdapter.teleportRange(IronAdapter.getSpell("irons_spellbooks:" + STAGES[stage]), 3, npc);
                        require(origin.distanceToSqr(npc.position()) > 1 && origin.distanceToSqr(npc.position()) <= range * range, "teleport range/movement");
                        require(world.noCollision(npc, npc.getBoundingBox()), "teleport in block");
                        next();
                    }
                }
                case "evasion1", "evasion3", "evasion5" -> {
                    int level = Integer.parseInt(STAGES[stage].substring(7));
                    if (tick == 2) start("evasion", level);
                    if (advance()) {
                        int expected = (int)IronAdapter.getSpell("irons_spellbooks:evasion").getSpellPower(level, npc);
                        require(IronAdapter.persistentData(npc).getSyncedData().getEvasionHitsRemaining() == expected, "persistent charges do not match level");
                        hits = expected + 1;
                    }
                    if (tick > 3 && tick % 4 == 0 && hits > 0) {
                        npc.invulnerableTime = 0;
                        float health = npc.getHealth(); Vec3 before = npc.position();
                        npc.hurt(world.damageSources().mobAttack(target), 4);
                        require(npc.getHealth() == health && npc.position().distanceToSqr(before) > 1, "repeated incoming attack did not dodge, remaining=" + hits);
                        hits--;
                        if (hits == 0) {
                            require(!npc.hasEffect(MobEffectRegistry.EVASION.get()), "exhausted evasion retained");
                            npc.invulnerableTime = 0; npc.hurt(world.damageSources().mobAttack(target), 4);
                            require(npc.getHealth() < health, "exhausted evasion still grants immunity");
                            next();
                        }
                    }
                }
                case "blocked" -> {
                    if (tick == 2) start("evasion", 3);
                    if (advance()) {
                        for (BlockPos pos : BlockPos.betweenClosed(-1, 80, -1, 1, 83, 1))
                            if (pos.getX() != 0 || pos.getZ() != 0) world.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
                        float health = npc.getHealth(); int charges = IronAdapter.persistentData(npc).getSyncedData().getEvasionHitsRemaining();
                        npc.invulnerableTime = 0; npc.hurt(world.damageSources().mobAttack(target), 4);
                        require(npc.getHealth() < health, "blocked dodge granted immunity");
                        require(IronAdapter.persistentData(npc).getSyncedData().getEvasionHitsRemaining() == charges, "blocked dodge consumed charge");
                        for (BlockPos pos : BlockPos.betweenClosed(-1, 80, -1, 1, 83, 1)) world.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
                        next();
                    }
                }
                case "projectile" -> {
                    if (tick == 2) start("evasion", 3);
                    if (advance()) {
                        arrow = new Arrow(world, target); arrow.setPos(8.5, 80.8, 0.5); arrow.setDeltaMovement(-1.2, 0, 0);
                        arrow.setNoGravity(true); world.addFreshEntity(arrow); origin = npc.position();
                    }
                    if (arrow != null && tick > 4 && npc.position().distanceToSqr(origin) > 1) {
                        require(npc.getHealth() == 200, "proactive dodge took damage");
                        require(arrow.isAlive(), "dodge only happened after impact");
                        next();
                    }
                }
                case "telekinesis" -> {
                    if (tick == 2) {
                        controlled = player(new GameProfile(UUID.fromString("a007105e-ffb8-44b4-a513-c795f5505626"), "MobilityVerify"));
                        controlled.moveTo(6.5, 80, 0.5, 90, 0); world.addNewPlayer(controlled);
                        npc.setTarget(controlled); MagicCombatHandler.face(npc, controlled);
                        var attempt = CastingService.start(npc, "irons_spellbooks:telekinesis", 3, SpellTarget.entity(controlled), "verify_mobility");
                        cast = attempt.cast(); require(cast != null, "telekinesis rejected");
                    }
                    if (tick >= 2 && tick < 16) {
                        npc.setTarget(controlled); MagicCombatHandler.face(npc, controlled);
                        require(!cast.tick(npc, controlled), "telekinesis ended before death");
                    }
                    if (tick == 16) {
                        require(controlled.getDeltaMovement().lengthSqr() > 0.001 || controlled.hasEffect(MobEffectRegistry.ANTIGRAVITY.get()), "no native control observed");
                        controlled.setHealth(0);
                        controlled.die(world.damageSources().genericKill());
                        require(!controlled.isAlive(), "controlled player did not die");
                        require(!controlled.hasEffect(MobEffectRegistry.ANTIGRAVITY.get()), "death left antigravity");
                    }
                    if (tick == 17) {
                        require(controlled.getDeltaMovement().lengthSqr() < 1e-8 && !controlled.hasEffect(MobEffectRegistry.ANTIGRAVITY.get()), "death left motion or antigravity");
                        ServerPlayer original = controlled; original.discard();
                        controlled = player(original.getGameProfile()); controlled.moveTo(6.5, 80, 0.5, 90, 0);
                        controlled.setDeltaMovement(1, 1, -1);
                        MinecraftForge.EVENT_BUS.post(new PlayerEvent.Clone(controlled, original, true));
                        world.addNewPlayer(controlled);
                        MinecraftForge.EVENT_BUS.post(new PlayerEvent.PlayerRespawnEvent(controlled, false));
                        require(controlled.getDeltaMovement().lengthSqr() < 1e-8, "respawn retained motion");
                    }
                    if (tick > 17) {
                        require(cast.tick(npc, controlled), "dead target rebound to respawn UUID");
                        require(!cast.wasSuccessful(), "death-cancelled cast marked successful");
                        require(controlled.getDeltaMovement().horizontalDistanceSqr() < 1e-8, "respawn received stale force");
                        if (tick == 24) { cast = null; controlled.discard(); next(); }
                    }
                }
                case "pathfinding" -> {
                    if (ModList.get().isLoaded("npcpathfindinglegacy")) {
                        if (tick == 1) {
                            ((top.npcpathfindinglegacy.pathfinding.IDataAIPathfinding)npc.ais).npcpathfindinglegacy$setMode(3);
                            ((top.npcpathfindinglegacy.pathfinding.INpcPathfindingEntity)npc).npcpathfindinglegacy$refreshNavigationMode();
                            require(npc.getNavigation() instanceof top.npcpathfindinglegacy.pathfinding.EnhancedPathNavigator, "enhanced navigation not selected");
                            var state = top.npcpathfindinglegacy.tactics.TacticsRuntime.state(npc);
                            require(state != null, "pathfinding NPC bridge absent");
                            state.activeMovement = true; state.destination = new BlockPos(0, 80, 8);
                            require(top.cnpcmagic.compat.PathfindingCompat.destination(npc).equals(Vec3.atBottomCenterOf(state.destination)), "tactical destination not read");
                            state.activeMovement = false;
                            var deferred = npc.getNavigation().createPath(new BlockPos(12, 80, 0), 0);
                            require(deferred != null, "async path request rejected");
                            npc.getNavigation().moveTo(deferred, 1);
                        }
                        npc.getNavigation().tick();
                        var path = npc.getNavigation().getPath();
                        if (path != null && !path.isDone() && path.getNodeCount() > 2) {
                            var plan = SpellMobility.plan(npc, target, 12, false, null);
                            Vec3 node = path.getEntityPosAtNode(npc, path.getNextNodeIndex() + 1);
                            require(plan.candidates().stream().anyMatch(p -> Math.abs(p.x - node.x) < 0.01 && Math.abs(p.z - node.z) < 0.01), "completed async route not used by mobility");
                            pass("optional tactics bridge and completed asynchronous path nodes=" + path.getNodeCount());
                            next();
                        }
                    } else { pass("pathfinding absent; native NPC casts and evasion still work"); next(); }
                }
            }
        } catch (Throwable error) {
            CNPCMagic.LOGGER.error("MOBILITY FAIL stage=" + STAGES[stage] + " tick=" + tick, error);
            world = null;
        }
    }
}
