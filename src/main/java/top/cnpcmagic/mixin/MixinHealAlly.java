package top.cnpcmagic.mixin;

import electroblob.wizardry.spell.HealAlly;
import electroblob.wizardry.util.SpellModifiers;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.wizardry.WizardrySupport;

/** Heal Ally already has a native ray implementation, but explicitly disables NPC casters. */
@Mixin(value = HealAlly.class, remap = false)
public abstract class MixinHealAlly {
    @Inject(method = "canBeCastBy(Lnet/minecraft/entity/EntityLiving;Z)Z", at = @At("HEAD"), cancellable = true)
    private void cnpcmagic$allowNpc(EntityLiving caster, boolean override, CallbackInfoReturnable<Boolean> ci) {
        if (caster instanceof EntityNPCInterface) ci.setReturnValue(true);
    }

    @Inject(method = "onEntityHit", at = @At("HEAD"), cancellable = true)
    private void cnpcmagic$healFriendlyHit(World world, Entity entity, Vec3d hit, EntityLivingBase caster,
                                         Vec3d direction, int ticks, SpellModifiers modifiers,
                                         CallbackInfoReturnable<Boolean> ci) {
        // An enemy can intercept the native ray before it reaches the selected ally.
        if (!world.isRemote && caster instanceof EntityNPCInterface
            && (!(entity instanceof EntityLivingBase)
                || !WizardrySupport.isAlly((EntityNPCInterface) caster, (EntityLivingBase) entity))) {
            ci.setReturnValue(false);
        }
    }
}
