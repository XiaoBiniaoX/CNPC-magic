package top.cnpcmagic.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.provider.SupportSpell;

@Pseudo
@Mixin(targets = {
    "com.Polarice3.Goety.common.magic.spells.SoulHealSpell",
    "com.Polarice3.Goety.common.magic.spells.IronHideSpell"
}, remap = false)
public abstract class MixinGoetySupport {
    @Redirect(method = "SpellResult", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V", ordinal = 0, remap = true), require = 0)
    private void cnpcmagic$heal(LivingEntity target, float amount) { SupportSpell.recipient(target).heal(amount); }

    @Redirect(method = "SpellResult", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = true), require = 0)
    private boolean cnpcmagic$buff(LivingEntity target, MobEffectInstance effect) { return SupportSpell.recipient(target).addEffect(effect, target); }

    @Inject(method = "lambda$SpellResult$0", at = @At("HEAD"), cancellable = true, require = 0)
    private static void cnpcmagic$areaTargets(LivingEntity caster, LivingEntity target, CallbackInfoReturnable<Boolean> cir) {
        if (caster instanceof EntityNPCInterface npc)
            cir.setReturnValue(target.isAlive() && !target.isSpectator() && SupportSpell.ally(npc, target));
    }

    @Redirect(method = "SpellResult", at = @At(value = "INVOKE", target = "Lcom/Polarice3/Goety/utils/MobUtil;areAllies(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;)Z"), require = 0)
    private boolean cnpcmagic$areaAllies(Entity caster, Entity target) {
        return caster instanceof EntityNPCInterface npc && target instanceof LivingEntity living
            ? SupportSpell.ally(npc, living) : com.Polarice3.Goety.utils.MobUtil.areAllies(caster, target);
    }
}
