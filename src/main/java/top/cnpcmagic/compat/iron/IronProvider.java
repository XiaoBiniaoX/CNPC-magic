package top.cnpcmagic.compat.iron;

import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import net.minecraft.world.entity.LivingEntity;
import top.cnpcmagic.provider.MagicProvider;
import top.cnpcmagic.provider.MagicCast;

public class IronProvider implements MagicProvider {
    public static final String ID = "irons_spellbooks";
    public static final int EXTENDED_LEVEL_LIMIT = 100;

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public boolean isValidSpell(String spellId) {
        return IronAdapter.isSupportedSpell(IronAdapter.getSpell(spellId));
    }

    @Override
    public int getMaxLevel(String spellId) {
        AbstractSpell spell = IronAdapter.getSpell(spellId);
        return spell == null ? 0 : Math.max(EXTENDED_LEVEL_LIMIT, spell.getMaxLevel());
    }

    @Override
    public boolean requiresMeleeTarget(String spellId) {
        return spellId.equals("irons_spellbooks:echoing_strikes");
    }

    @Override
    public top.cnpcmagic.provider.SupportSpell supportSpell(LivingEntity caster, String id) {
        return IronAdapter.supportSpell(id);
    }

    @Override
    public MagicCast startCast(LivingEntity caster, String spellId, int level, LivingEntity target) {
        return IronAdapter.startCast(caster, spellId, level, target);
    }
}
