package top.cnpcmagic.compat;

import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;
import top.npcpathfindinglegacy.tactics.TacticsRuntime;

/** Loaded only when npcpathfindinglegacy is present. Never starts or replaces its async requests. */
public final class PathfindingCompat {
    private PathfindingCompat() {}

    public static Vec3 destination(EntityNPCInterface npc) {
        var state = TacticsRuntime.state(npc);
        return state != null && state.activeMovement && state.destination != null
            ? Vec3.atBottomCenterOf(state.destination) : null;
    }
}
