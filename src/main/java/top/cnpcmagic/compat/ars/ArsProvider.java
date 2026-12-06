package top.cnpcmagic.compat.ars;

import net.minecraft.world.entity.LivingEntity;
import top.cnpcmagic.provider.MagicCast;
import top.cnpcmagic.provider.MagicProvider;

public class ArsProvider implements MagicProvider {
    @Override
    public String getId() {
        return "ars_nouveau";
    }

    @Override
    public boolean isValidSpell(String id) {
        return ArsAdapter.getSpell(id, 1) != null;
    }

    @Override
    public int getMaxLevel(String id) {
        return ArsAdapter.getMaxLevel(id);
    }

    @Override
    public top.cnpcmagic.provider.SupportSpell supportSpell(LivingEntity caster, String id) {
        if (id.endsWith("+ars_nouveau:glyph_heal")) return new top.cnpcmagic.provider.SupportSpell(32,
            target -> !target.isInvertedHealAndHarm() && target.getHealth() < target.getMaxHealth());
        if (id.endsWith("+ars_nouveau:glyph_invisibility")) return top.cnpcmagic.provider.SupportSpell.buff(32, net.minecraft.world.effect.MobEffects.INVISIBILITY);
        if (id.endsWith("+ars_nouveau:glyph_slowfall")) return top.cnpcmagic.provider.SupportSpell.buff(32, net.minecraft.world.effect.MobEffects.SLOW_FALLING);
        if (id.endsWith("+ars_nouveau:glyph_glide")) return top.cnpcmagic.provider.SupportSpell.buff(32, com.hollingsworth.arsnouveau.setup.registry.ModPotions.GLIDE_EFFECT.get());
        if (id.endsWith("+ars_nouveau:glyph_bounce")) return top.cnpcmagic.provider.SupportSpell.buff(32, com.hollingsworth.arsnouveau.setup.registry.ModPotions.BOUNCE_EFFECT.get());
        if (id.endsWith("+ars_nouveau:glyph_sense_magic")) return top.cnpcmagic.provider.SupportSpell.buff(32, com.hollingsworth.arsnouveau.setup.registry.ModPotions.MAGIC_FIND_EFFECT.get());
        return null;
    }

    @Override
    public MagicCast startCast(LivingEntity caster, String id, int level, LivingEntity target) {
        return ArsAdapter.startCast(caster, id, level, target);
    }
}
