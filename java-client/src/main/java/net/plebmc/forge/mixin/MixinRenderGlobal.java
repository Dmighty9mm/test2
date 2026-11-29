package net.plebmc.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import net.minecraft.client.particle.EntityFX;
import net.minecraft.client.renderer.RenderGlobal;
import net.plebmc.client.hud.PlebTweaks;

/** Particles mod: makes more, fewer or none of each particle the game asks for. */
@Mixin(RenderGlobal.class)
public abstract class MixinRenderGlobal {

	@Shadow
	private EntityFX spawnEntityFX(int id, boolean ignoreRange, double x, double y, double z, double xo, double yo, double zo,
			int... params) {
		return null;
	}

	@Redirect(method = "spawnParticle(IZDDDDDD[I)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/RenderGlobal;spawnEntityFX(IZDDDDDD[I)Lnet/minecraft/client/particle/EntityFX;"))
	private EntityFX plebmc$particleCount(RenderGlobal self, int id, boolean ignoreRange, double x, double y, double z, double xo,
			double yo, double zo, int[] params) {
		EntityFX last = null;
		for (int n = PlebTweaks.particleCount(id); n > 0; --n) {
			last = this.spawnEntityFX(id, ignoreRange, x, y, z, xo, yo, zo, params);
		}
		return last;
	}
}
