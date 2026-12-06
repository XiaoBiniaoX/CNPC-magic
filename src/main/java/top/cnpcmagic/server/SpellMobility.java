package top.cnpcmagic.server;

import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.compat.PathfindingCompat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** World queries stay on the server; workers receive immutable positions and numeric combat context. */
public final class SpellMobility {
    private SpellMobility() {}

    public static boolean teleport(String id) {
        return id.equals("irons_spellbooks:teleport") || id.equals("irons_spellbooks:frost_step")
            || id.equals("irons_spellbooks:blood_step");
    }

    public static boolean defensive(String id) { return teleport(id) || id.equals("irons_spellbooks:evasion"); }

    public record Threat(Entity entity, Vec3 position, Vec3 velocity) {}

    public static Threat threat(LivingEntity caster, LivingEntity target) {
        for (Projectile projectile : caster.level().getEntitiesOfClass(Projectile.class, caster.getBoundingBox().inflate(12))) {
            if (projectile.getOwner() == caster || projectile.getOwner() != null && caster.isAlliedTo(projectile.getOwner())) continue;
            Vec3 motion = projectile.getDeltaMovement().subtract(caster.getDeltaMovement());
            if (motion.lengthSqr() < 0.01) continue;
            Vec3 start = projectile.position(), end = start.add(motion.scale(6));
            AABB danger = caster.getBoundingBox().inflate(0.4 + projectile.getBbWidth() / 2);
            if (danger.contains(start) || danger.clip(start, end).isPresent())
                return new Threat(projectile, start, projectile.getDeltaMovement());
        }
        if (target != null && target.swinging && caster.distanceToSqr(target) < 16 && caster.hasLineOfSight(target)
            && (!(target instanceof Mob mob) || mob.getTarget() == caster)
            && target.getViewVector(1).dot(caster.getBoundingBox().getCenter().subtract(target.getEyePosition()).normalize()) > 0.25)
            return new Threat(target, target.position(), Vec3.ZERO);
        return null;
    }

    public record Plan(Vec3 origin, List<Vec3> candidates, CompletableFuture<List<Vec3>> result) {}
    private record Snapshot(Vec3 origin, Vec3 target, Vec3 desired, Vec3 danger, Vec3 velocity,
                            double preferred, boolean evade, List<Vec3> enemies, List<Vec3> candidates) {
        double score(Vec3 point) {
            double distance = point.distanceTo(target);
            double score = -Math.abs(distance - preferred) * 2 - point.distanceTo(desired) * 1.5;
            for (Vec3 enemy : enemies) score -= 8 / Math.max(0.5, point.distanceTo(enemy));
            if (evade) {
                // Defense values separation first; offensive preferred range must not pull a dodge toward the threat.
                score = Math.min(12, point.distanceTo(danger)) * 2 - point.distanceTo(origin) * 0.2
                    - point.distanceTo(desired) * 0.2;
                for (Vec3 enemy : enemies) score -= 12 / Math.max(0.5, point.distanceTo(enemy));
                if (velocity.lengthSqr() > 0.01) {
                    Vec3 offset = point.subtract(danger), direction = velocity.normalize();
                    score += Math.min(6, offset.subtract(direction.scale(offset.dot(direction))).length()) * 4;
                }
            }
            return score;
        }
    }

    public static Plan plan(LivingEntity caster, LivingEntity target, double range, boolean evade, Threat threat) {
        ServerLevel world = (ServerLevel)caster.level();
        if (!world.getServer().isSameThread()) throw new IllegalStateException("Mobility snapshot requires server thread");
        Vec3 origin = caster.position(), enemy = target == null ? origin : target.position();
        Vec3 desired = enemy;
        double preferred = 3;
        if (caster instanceof EntityNPCInterface npc) {
            preferred = npc.inventory.getProjectile() != null ? Math.max(4, Math.min(12, npc.stats.ranged.getRange() * 0.7))
                : Math.max(1.5, npc.stats.melee.getRange() * 0.8);
            if (ModList.get().isLoaded("npcpathfindinglegacy")) {
                Vec3 tactical = PathfindingCompat.destination(npc);
                if (tactical != null) desired = tactical;
            }
        }
        List<Vec3> raw = new ArrayList<>();
        raw.add(desired);
        if (caster instanceof Mob mob) {
            var path = mob.getNavigation().getPath();
            if (path != null && !path.isDone()) {
                for (int i = path.getNextNodeIndex(); i < path.getNodeCount() && raw.size() < 12; i++) {
                    Vec3 node = path.getEntityPosAtNode(caster, i);
                    if (origin.distanceToSqr(node) <= range * range) raw.add(node);
                }
            }
        }
        // Bounded local sampling; long-range travel remains the navigator's job.
        double radius = Math.min(16, range);
        for (double scale : new double[]{0.5, 0.9}) {
            for (int i = 0; i < 12; i++) {
                double angle = i * Math.PI / 6;
                raw.add(origin.add(Math.cos(angle) * radius * scale, 0, Math.sin(angle) * radius * scale));
            }
        }
        List<Vec3> candidates = new ArrayList<>();
        for (Vec3 point : raw) {
            if (origin.distanceToSqr(point) > range * range + 16 || !world.hasChunkAt(BlockPos.containing(point))) continue;
            var ground = world.clip(new ClipContext(point.add(0, 3, 0), point.add(0, -4, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
            if (ground.getType() == HitResult.Type.MISS) continue;
            Vec3 destination = ground.getLocation().add(0, 0.01, 0);
            if (valid(caster, destination, range, false)) candidates.add(destination);
        }
        List<Vec3> enemies = world.getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(12),
            entity -> entity != caster && entity.isAlive() && !caster.isAlliedTo(entity)
                && (entity == target || entity instanceof Mob mob && mob.getTarget() == caster))
            .stream().map(Entity::position).toList();
        Snapshot snapshot = new Snapshot(origin, enemy, desired,
            threat == null ? enemy : threat.position(), threat == null ? Vec3.ZERO : threat.velocity(),
            preferred, evade, enemies, List.copyOf(candidates));
        return new Plan(origin, snapshot.candidates, CompletableFuture.supplyAsync(() -> snapshot.candidates.stream()
            .filter(point -> snapshot.evade || snapshot.score(point) > snapshot.score(snapshot.origin) + 1)
            .sorted(Comparator.comparingDouble(snapshot::score).reversed()).toList(), Util.backgroundExecutor()));
    }

    public static Vec3 choose(LivingEntity caster, Plan plan, double range) {
        if (plan.result.isCancelled() || caster.position().distanceToSqr(plan.origin) > 4) return null;
        // An imminent hit cannot wait for a worker. The same sampled candidates still undergo full validation.
        for (Vec3 point : plan.result.getNow(plan.candidates)) if (valid(caster, point, range, true)) return point;
        return null;
    }

    /** Also called immediately before native teleport, so edits/movement during a cast cannot invalidate safety. */
    public static boolean valid(LivingEntity caster, Vec3 point, double range, boolean corridor) {
        var world = caster.level();
        Vec3 offset = point.subtract(caster.position());
        if (offset.lengthSqr() < 1 || offset.lengthSqr() > range * range) return false;
        AABB body = caster.getBoundingBox().move(offset);
        if (body.minY < world.getMinBuildHeight() || body.maxY >= world.getMaxBuildHeight()
            || !world.getWorldBorder().isWithinBounds(body)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(body.minX - 0.1, body.minY - 0.15, body.minZ - 0.1),
            BlockPos.containing(body.maxX + 0.1, body.maxY, body.maxZ + 0.1))) {
            if (!world.hasChunkAt(pos)) return false;
            var state = world.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK)
                || state.is(Blocks.CACTUS) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POWDER_SNOW)) return false;
        }
        if (!world.noCollision(caster, body) || world.noCollision(caster, body.move(0, -0.1, 0))) return false;
        if (!world.getEntities(caster, body, Entity::isPickable).isEmpty()) return false;
        if (corridor) {
            double step = Math.max(0.05, Math.min(0.4, Math.min(body.getXsize(), body.getZsize()) * 0.5));
            int steps = (int)Math.ceil(offset.length() / step);
            for (int i = 1; i < steps; i++) {
                AABB swept = caster.getBoundingBox().move(offset.scale((double)i / steps));
                if (!world.hasChunkAt(BlockPos.containing(swept.minX, swept.minY, swept.minZ))
                    || !world.hasChunkAt(BlockPos.containing(swept.maxX, swept.maxY, swept.maxZ))
                    || world.getBlockCollisions(caster, swept).iterator().hasNext()) return false;
            }
        }
        return true;
    }
}
