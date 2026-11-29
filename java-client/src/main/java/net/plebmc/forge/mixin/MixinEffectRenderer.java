package net.plebmc.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.particle.EffectRenderer;
import net.minecraft.client.particle.EntityFX;
import net.minecraft.entity.Entity;
import net.minecraft.util.EnumParticleTypes;
import net.plebmc.client.hud.PlebPerf;
import net.plebmc.client.hud.PlebTweaks;

/**
 * The particle cap from the Video Settings screen (vanilla keeps 4000 of each
 * kind), and the Particles mod: no particles at all, or only your own hits'.
 */
@Mixin(EffectRenderer.class)
public abstract class MixinEffectRenderer {

	@ModifyConstant(method = "addEffect", constant = @Constant(intValue = 4000))
	private int plebmc$particleCap(int vanilla) {
		return PlebPerf.particleCap();
	}

	@Inject(method = "addEffect", at = @At("HEAD"), cancellable = true)
	private void plebmc$noParticles(EntityFX effect, CallbackInfo ci) {
		if (PlebTweaks.noParticles()) {
			ci.cancel();
		}
	}

	@Inject(method = "emitParticleAtEntity", at = @At("HEAD"), cancellable = true)
	private void plebmc$ownHits(Entity entity, EnumParticleTypes type, CallbackInfo ci) {
		if (PlebTweaks.skipHitParticles(entity, type)) {
			ci.cancel();
		}
	}
}
