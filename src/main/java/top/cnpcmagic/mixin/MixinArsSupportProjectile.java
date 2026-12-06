package top.cnpcmagic.mixin;

import com.hollingsworth.arsnouveau.common.entity.EntityProjectileSpell;
import com.hollingsworth.arsnouveau.common.spell.augment.AugmentAmplify;
import com.hollingsworth.arsnouveau.common.spell.method.MethodProjectile;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.compat.ars.ArsAdapter;
import top.cnpcmagic.provider.MagicProviders;
import top.cnpcmagic.provider.SupportSpell;

/** Support recipes must hit allies even with Goety's global friendly projectile veto. */
@Pseudo
@Mixin(targets = "com.hollingsworth.arsnouveau.common.entity.EntityProjectileSpell", remap = false)
public abstract class MixinArsSupportProjectile {
    @Inject(method = {"canHitEntity", "m_5603_"}, at = @At("RETURN"), cancellable = true)
    private void cnpcmagic$supportCollision(Entity target, CallbackInfoReturnable<Boolean> cir) {
        var projectile = (EntityProjectileSpell)(Object)this;
        if (!(projectile.getOwner() instanceof EntityNPCInterface npc) || projectile.spellResolver == null) return;
        var recipe = projectile.spellResolver.spell.recipe;
        if (recipe.size() >= 2 && recipe.get(0) instanceof MethodProjectile
            && recipe.subList(2, recipe.size()).stream().allMatch(part -> part instanceof AugmentAmplify)
            && MagicProviders.get("ars_nouveau").supportSpell(npc, ArsAdapter.getId(recipe.get(0), recipe.get(1))) != null)
            cir.setReturnValue(target != npc && target.canBeHitByProjectile() && target instanceof LivingEntity living && SupportSpell.ally(npc, living));
    }
}
