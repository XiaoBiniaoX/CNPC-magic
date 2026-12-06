package top.cnpcmagic.provider;

import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.entity.EntityNPCInterface;
import top.cnpcmagic.server.ScriptMagic;
import java.util.Arrays;
import java.util.function.Predicate;

/** Native support semantics, shared by recipient selection and optional adapters. */
public record SupportSpell(double range, Predicate<LivingEntity> needed) {
    public static SupportSpell healing(double range) {
        return new SupportSpell(range, target -> target.getHealth() < target.getMaxHealth());
    }
    public static SupportSpell buff(double range, MobEffect... effects) {
        return new SupportSpell(range, target -> Arrays.stream(effects).anyMatch(effect -> !target.hasEffect(effect)));
    }
    public static boolean ally(EntityNPCInterface npc, LivingEntity target) {
        if (target == npc) return true;
        if (npc.hasOwner()) return target == npc.getOwner();
        return target instanceof EntityNPCInterface other && npc.faction.id == other.faction.id
            && npc.getTarget() != null && other.getTarget() == npc.getTarget() && target != npc.getTarget();
    }
    /** Existing synchronous cast scope keeps simultaneous spells' recipients separate. */
    public static LivingEntity recipient(LivingEntity caster) {
        LivingEntity target = ScriptMagic.getCastTarget(caster);
        return caster instanceof EntityNPCInterface npc && target != null && ally(npc, target) ? target : caster;
    }
}
