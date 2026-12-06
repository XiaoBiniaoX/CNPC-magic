package top.cnpcmagic.wizardry;

import electroblob.wizardry.registry.Spells;
import electroblob.wizardry.registry.WizardryPotions;
import electroblob.wizardry.spell.Spell;
import electroblob.wizardry.spell.SpellBuff;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.init.MobEffects;
import net.minecraft.potion.Potion;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.roles.RoleFollower;
import top.cnpcmagic.data.MagicRule;

/** Selects recipients without changing the NPC's AI attack target. */
public final class WizardrySupport {
    private WizardrySupport() { }

    public static boolean isHealing(Spell spell) {
        return spell == Spells.heal || spell == Spells.greater_heal
            || spell == Spells.heal_ally || spell == Spells.group_heal;
    }

    public static boolean isSupport(Spell spell) {
        if (spell == null) return false;
        if (isHealing(spell) || spell == Spells.invigorating_presence || spell == Spells.empowering_presence) {
            return true;
        }
        if (!(spell instanceof SpellBuff)) return false;
        java.util.Set<Potion> effects = ((SpellBuff) spell).getPotionSet();
        return !effects.isEmpty() && effects.stream().noneMatch(Potion::isBadEffect);
    }

    public static boolean isAlly(EntityNPCInterface npc, EntityLivingBase entity) {
        if (!alive(npc, entity) || entity == npc || entity == npc.getAttackTarget()) return false;
        // Waiting in place does not end a hire; getDays also handles expired contracts.
        if (npc.roleInterface instanceof RoleFollower) {
            RoleFollower follower = (RoleFollower) npc.roleInterface;
            if (follower.hasOwner() && follower.getDays() > 0) return entity == follower.getOwner();
        } else {
            EntityLivingBase owner = npc.getOwner();
            if (owner != null || npc.hasOwner()) return entity == owner;
        }
        if (!(entity instanceof EntityNPCInterface) || !alive(npc, npc.getAttackTarget())) return false;
        EntityNPCInterface ally = (EntityNPCInterface) entity;
        return ally.getFaction().id == npc.getFaction().id && ally.getAttackTarget() == npc.getAttackTarget();
    }

    public static EntityLivingBase selectTarget(EntityNPCInterface npc, EntityLivingBase enemy, MagicRule rule) {
        Spell spell = WizardrySpells.get(rule.spellId);
        if (!isSupport(spell)) return alive(npc, enemy) ? enemy : null;
        double range = rule.range;
        if (spell == Spells.group_heal || spell == Spells.invigorating_presence || spell == Spells.empowering_presence) {
            range = Math.min(range, spell.getProperty(Spell.EFFECT_RADIUS).doubleValue());
        } else if (spell == Spells.heal_ally) {
            range = Math.min(range, spell.getProperty(Spell.RANGE).doubleValue());
        }
        EntityLivingBase selected = null;
        double best = Double.MAX_VALUE;
        for (EntityLivingBase candidate : npc.world.getEntitiesWithinAABB(EntityLivingBase.class,
            npc.getEntityBoundingBox().grow(range))) {
            double distance = npc.getDistanceSq(candidate);
            if (distance > range * range || !isAlly(npc, candidate) || !needs(spell, candidate)) continue;
            double score = isHealing(spell) ? candidate.getHealth() / candidate.getMaxHealth() : distance;
            if (score < best || score == best && selected != null && candidate.getEntityId() < selected.getEntityId()) {
                selected = candidate;
                best = score;
            }
        }
        if (selected != null) return selected;
        // Keep native self support available during combat when nobody else needs the spell.
        if (spell != Spells.heal_ally && alive(npc, enemy) && npc.getDistanceSq(enemy) <= rule.range * rule.range
            && needs(spell, npc)) return npc;
        return null;
    }

    public static boolean validTarget(EntityNPCInterface npc, EntityLivingBase enemy, MagicRule rule,
                                      EntityLivingBase target) {
        if (!alive(npc, target)) return false;
        if (!isSupport(WizardrySpells.get(rule.spellId))) return target == enemy;
        return target == npc ? alive(npc, enemy) : isAlly(npc, target);
    }

    private static boolean needs(Spell spell, EntityLivingBase target) {
        if (isHealing(spell)) return target.getHealth() < target.getMaxHealth();
        if (spell == Spells.invigorating_presence) return !target.isPotionActive(MobEffects.STRENGTH);
        if (spell == Spells.empowering_presence) return !target.isPotionActive(WizardryPotions.empowerment);
        return ((SpellBuff) spell).getPotionSet().stream().anyMatch(effect -> !target.isPotionActive(effect));
    }

    private static boolean alive(EntityNPCInterface npc, EntityLivingBase target) {
        return target != null && target.world == npc.world && target.isEntityAlive();
    }
}
