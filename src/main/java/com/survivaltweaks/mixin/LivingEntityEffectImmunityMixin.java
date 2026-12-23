package com.survivaltweaks.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Potion effects (drunk, splash, lingering, tipped arrows...) work on ALL mobs.
 *
 * Vanilla asks LivingEntity.canBeAffected(effect) before adding an effect and when
 * choosing targets. Since 26.4 that one method is final and decides every immunity
 * from the entity-type tags immune_to_poison / _regeneration / _wither / _weakness /
 * _freezing / _infested / _oozing (before 26.4, mob classes had their own overrides).
 * Turning its "no" into "yes" for every non-player therefore covers all mobs, also
 * ones added by later updates or other mods.
 *
 * The Freezing effect needs one more step, see FreezingEffectMixin.
 *
 * Not changed: undead are still HEALED by Instant Damage and HURT by Instant
 * Health - that is an inversion, not an immunity.
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityEffectImmunityMixin {
    @ModifyReturnValue(method = "canBeAffected", at = @At("RETURN"))
    private boolean survivaltweaks$ignoreImmunity(boolean original) {
        return original || !((Object) this instanceof Player);
    }
}
