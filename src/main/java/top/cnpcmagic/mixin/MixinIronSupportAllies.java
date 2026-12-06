package top.cnpcmagic.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.provider.SupportSpell;

/** Native areas and lingering healing circles use the same CNPC relationship as selection. */
@Pseudo
@Mixin(targets = "io.redspace.ironsspellbooks.api.util.Utils", remap = false)
public abstract class MixinIronSupportAllies {
    @Inject(method = "shouldHealEntity", at = @At("HEAD"), cancellable = true, remap = false)
    private static void cnpcmagic$allies(Entity caster, Entity target, CallbackInfoReturnable<Boolean> cir) {
        if (caster instanceof EntityNPCInterface npc && target instanceof LivingEntity living)
            cir.setReturnValue(SupportSpell.ally(npc, living));
    }
}
