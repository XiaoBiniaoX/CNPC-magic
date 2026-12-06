package top.cnpcmagic.mixin;

import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.compat.iron.IronCombat;

@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.effect.EvasionEffect", remap = false)
public abstract class MixinIronEvasion {
    @Inject(method = "onEffectAdded", at = @At("TAIL"), remap = false)
    private void cnpcmagic$persistentCharges(LivingEntity entity, int amplifier, CallbackInfo ci) {
        if (entity instanceof EntityNPCInterface && !entity.level().isClientSide) IronCombat.initializeEvasion(entity, amplifier);
    }

    @Inject(method = "doEffect", at = @At("HEAD"), cancellable = true, remap = false)
    private static void cnpcmagic$safeDodge(LivingEntity entity, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (entity instanceof EntityNPCInterface) cir.setReturnValue(IronCombat.react(entity, source));
    }
}
