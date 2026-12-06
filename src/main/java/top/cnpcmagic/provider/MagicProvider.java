package top.cnpcmagic.provider;

import net.minecraft.world.entity.LivingEntity;

public interface MagicProvider {
    String getId();

    boolean isValidSpell(String spellId);

    int getMaxLevel(String spellId);

    default boolean requiresMeleeTarget(String spellId) { return false; }

    default SupportSpell supportSpell(LivingEntity caster, String spellId) { return null; }

    MagicCast startCast(LivingEntity caster, String spellId, int level, LivingEntity target);
}
