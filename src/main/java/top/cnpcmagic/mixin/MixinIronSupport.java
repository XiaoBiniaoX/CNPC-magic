package top.cnpcmagic.mixin;

import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.cnpcmagic.provider.SupportSpell;

/** Retain native spell power and cast lifecycle; redirect only the self recipient. */
@Pseudo
@Mixin(targets = {
    "io.redspace.ironsspellbooks.spells.holy.HealSpell",
    "io.redspace.ironsspellbooks.spells.holy.GreaterHealSpell",
    "io.redspace.ironsspellbooks.spells.nature.OakskinSpell",
    "io.redspace.ironsspellbooks.spells.nature.SpiderAspectSpell",
    "io.redspace.ironsspellbooks.spells.evocation.InvisibilitySpell",
    "io.redspace.ironsspellbooks.spells.ender.EvasionSpell",
    "io.redspace.ironsspellbooks.spells.ender.EchoingStrikesSpell",
    "io.redspace.ironsspellbooks.spells.holy.AngelWingsSpell",
    "io.redspace.ironsspellbooks.spells.nature.GluttonySpell",
    "io.redspace.ironsspellbooks.spells.blood.HeartstopSpell",
    "io.redspace.ironsspellbooks.spells.eldritch.AbyssalShroudSpell",
    "io.redspace.ironsspellbooks.spells.eldritch.PlanarSightSpell"
}, remap = false)
public abstract class MixinIronSupport {
    @Redirect(method = "onCast", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;heal(F)V", remap = true), require = 0)
    private void cnpcmagic$heal(LivingEntity caster, float amount) { SupportSpell.recipient(caster).heal(amount); }

    @Redirect(method = "onCast", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;)Z", remap = true), require = 0)
    private boolean cnpcmagic$buff(LivingEntity caster, MobEffectInstance effect) { return SupportSpell.recipient(caster).addEffect(effect, caster); }

    @Redirect(method = "onCast", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z", remap = true), require = 0)
    private boolean cnpcmagic$sourcedBuff(LivingEntity caster, MobEffectInstance effect, Entity source) { return SupportSpell.recipient(caster).addEffect(effect, source); }

    @ModifyArg(method = "onCast", at = @At(value = "INVOKE", target = "Lio/redspace/ironsspellbooks/effect/EchoingStrikesData;get(Lnet/minecraft/world/entity/LivingEntity;)Lio/redspace/ironsspellbooks/effect/EchoingStrikesData;"), index = 0, require = 0)
    private LivingEntity cnpcmagic$echoHits(LivingEntity caster) { return SupportSpell.recipient(caster); }

    @ModifyArg(method = "onCast", at = @At(value = "INVOKE", target = "Lio/redspace/ironsspellbooks/api/events/SpellHealEvent;<init>(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/entity/LivingEntity;FLio/redspace/ironsspellbooks/api/spells/SchoolType;)V"), index = 1, require = 0)
    private LivingEntity cnpcmagic$healEvent(LivingEntity caster) { return SupportSpell.recipient(caster); }
}
