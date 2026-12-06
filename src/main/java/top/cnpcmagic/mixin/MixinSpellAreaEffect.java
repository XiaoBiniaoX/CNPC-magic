package top.cnpcmagic.mixin;

import electroblob.wizardry.spell.SpellAreaEffect;
import electroblob.wizardry.util.SpellModifiers;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
import top.cnpcmagic.wizardry.WizardrySupport;

@Mixin(value = SpellAreaEffect.class, remap = false)
public abstract class MixinSpellAreaEffect {
    @Shadow protected boolean targetAllies;

    @Redirect(method = "findAndAffectEntities", at = @At(value = "INVOKE",
        target = "Ljava/util/List;removeIf(Ljava/util/function/Predicate;)Z"), require = 2)
    private boolean cnpcmagic$filterAllies(List<EntityLivingBase> entities, Predicate<EntityLivingBase> nativeFilter,
                                         World world, Vec3d origin, EntityLivingBase caster, int ticks,
                                         SpellModifiers modifiers) {
        if (!targetAllies || !(caster instanceof EntityNPCInterface)) return entities.removeIf(nativeFilter);
        if (world.isRemote) {
            // The existing cast packet carries the server's recipients, including owners whose role isn't synced.
            return entities.removeIf(entity -> modifiers.get("cnpcmagic:ally_" + entity.getEntityId()) != 2);
        }
        boolean changed = entities.removeIf(entity -> entity != caster
            && !WizardrySupport.isAlly((EntityNPCInterface) caster, entity));
        for (EntityLivingBase entity : entities) modifiers.set("cnpcmagic:ally_" + entity.getEntityId(), 2, true);
        return changed;
    }
}
