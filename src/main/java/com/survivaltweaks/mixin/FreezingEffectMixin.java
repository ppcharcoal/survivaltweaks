package com.survivaltweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.survivaltweaks.PotionTweaks;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Makes the Freezing effect (26.4) really freeze mobs that are immune in vanilla.
 *
 * Accepting the effect is not enough: its slowdown and damage are gated by
 * canFreeze(), which says "no" for the tag immune_to_freezing (all undead, polar
 * bears, snow golems) and in the overrides of skeletons and sulfur cubes. While such a mob has
 * the Freezing EFFECT, canFreeze() answers "yes". Powder snow alone still doesn't
 * hurt them. Vanilla's counters stay: leather armor and being on fire.
 *
 * Targets are class-name strings; tools/verify_against_minecraft.py lists every
 * class with its own canFreeze. Non-required: if this fails to apply, immune mobs
 * just show the effect without taking damage.
 */
@Mixin(targets = {
        "net.minecraft.world.entity.LivingEntity",
        "net.minecraft.world.entity.monster.skeleton.Skeleton",
        "net.minecraft.world.entity.monster.cubemob.SulfurCube"
})
public abstract class FreezingEffectMixin {
    @ModifyReturnValue(method = "canFreeze", at = @At("RETURN"))
    private boolean survivaltweaks$freezingEffectFreezesAllMobs(boolean original) {
        return original || PotionTweaks.freezesAnyway((LivingEntity) (Object) this);
    }
}
