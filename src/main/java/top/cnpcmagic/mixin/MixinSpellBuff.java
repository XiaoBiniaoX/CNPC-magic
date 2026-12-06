package top.cnpcmagic.mixin;

import electroblob.wizardry.spell.Spell;
import electroblob.wizardry.spell.SpellBuff;
import electroblob.wizardry.util.SpellModifiers;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.EnumAction;
import net.minecraft.util.EnumHand;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import top.cnpcmagic.wizardry.WizardrySupport;

/** Reuses the native spell effect and particles on the chosen friendly recipient. */
@Mixin(value = SpellBuff.class, remap = false)
public abstract class MixinSpellBuff extends Spell {
    protected MixinSpellBuff() { super("ebwizardry", "cnpcmagic_buff_bridge", EnumAction.NONE, false); }

    @Shadow protected abstract boolean applyEffects(EntityLivingBase target, SpellModifiers modifiers);
    @Shadow protected abstract void spawnParticles(World world, EntityLivingBase target, SpellModifiers modifiers);

    @Inject(method = "cast(Lnet/minecraft/world/World;Lnet/minecraft/entity/EntityLiving;Lnet/minecraft/util/EnumHand;ILnet/minecraft/entity/EntityLivingBase;Lelectroblob/wizardry/util/SpellModifiers;)Z",
        at = @At("HEAD"), cancellable = true)
    private void cnpcmagic$buffAlly(World world, EntityLiving caster, EnumHand hand, int ticks,
                                  EntityLivingBase target, SpellModifiers modifiers, CallbackInfoReturnable<Boolean> ci) {
        if (!(caster instanceof EntityNPCInterface) || target == null || target == caster
            || !WizardrySupport.isSupport((Spell) (Object) this)) return;
        if (!world.isRemote && !WizardrySupport.isAlly((EntityNPCInterface) caster, target)) return;
        if (!applyEffects(target, modifiers) && !world.isRemote) {
            ci.setReturnValue(false);
            return;
        }
        if (world.isRemote) spawnParticles(world, target, modifiers);
        playSound(world, caster, ticks, -1, modifiers);
        ci.setReturnValue(true);
    }
}
