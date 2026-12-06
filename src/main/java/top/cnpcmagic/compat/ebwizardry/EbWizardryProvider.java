package top.cnpcmagic.compat.ebwizardry;

import net.minecraft.world.entity.LivingEntity;
import top.cnpcmagic.provider.MagicCast;
import top.cnpcmagic.provider.MagicProvider;

public class EbWizardryProvider implements MagicProvider {
    @Override
    public String getId() {
        return "ebwizardry";
    }

    @Override
    public boolean isValidSpell(String id) {
        return EbWizardryAdapter.getSpell(id) != null;
    }

    @Override
    public int getMaxLevel(String id) {
        return EbWizardryAdapter.getMaxLevel(id);
    }

    @Override
    public top.cnpcmagic.provider.SupportSpell supportSpell(LivingEntity caster, String id) {
        var spell = EbWizardryAdapter.getSpell(id);
        if (spell instanceof com.binaris.wizardry.content.spell.healing.Heal
            || spell instanceof com.binaris.wizardry.content.spell.healing.GreaterHeal
            || spell instanceof com.binaris.wizardry.content.spell.healing.GroupHeal)
            return top.cnpcmagic.provider.SupportSpell.healing(spell instanceof com.binaris.wizardry.content.spell.healing.GroupHeal ? 5 : 32);
        if (id.equals("ebwizardry:heal_ally")) return top.cnpcmagic.provider.SupportSpell.healing(10);
        if (spell instanceof com.binaris.wizardry.content.spell.abstr.BuffSpell buff && !buff.getMobEffects().isEmpty()
            && buff.getMobEffects().stream().allMatch(net.minecraft.world.effect.MobEffect::isBeneficial))
            return top.cnpcmagic.provider.SupportSpell.buff(32, buff.getMobEffects().toArray(net.minecraft.world.effect.MobEffect[]::new));
        return null;
    }

    @Override
    public MagicCast startCast(LivingEntity caster, String id, int level, LivingEntity target) {
        return EbWizardryAdapter.startCast(caster, id, level, target);
    }
}
