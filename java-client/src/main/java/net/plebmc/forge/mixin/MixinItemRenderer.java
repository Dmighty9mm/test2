package net.plebmc.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.ItemRenderer;
import net.minecraft.client.entity.AbstractClientPlayer;
import net.minecraft.item.ItemStack;
import net.plebmc.client.hud.PlebTweaks;
import net.plebmc.client.hud.PlebVisuals;

/** Overlays mod: the on-fire overlay pushed down (Low) or hidden. View Model: the hand's place, size, side and swing. */
@Mixin(ItemRenderer.class)
public abstract class MixinItemRenderer {

	@Unique
	private boolean plebmc$firePushed;

	@Inject(method = "renderFireInFirstPerson", at = @At("HEAD"), cancellable = true)
	private void plebmc$fireStart(float partialTicks, CallbackInfo ci) {
		float drop = PlebVisuals.fireDrop();
		plebmc$firePushed = false;
		if (drop < 0f) {
			ci.cancel();
		} else if (drop > 0f) {
			GlStateManager.pushMatrix();
			GlStateManager.translate(0.0F, -drop, 0.0F);
			plebmc$firePushed = true;
		}
	}

	@Inject(method = "renderFireInFirstPerson", at = @At("RETURN"))
	private void plebmc$fireEnd(float partialTicks, CallbackInfo ci) {
		if (plebmc$firePushed) {
			GlStateManager.popMatrix();
			plebmc$firePushed = false;
		}
	}

	@Shadow
	private ItemStack itemToRender;
	@Unique
	private boolean plebmc$mirrored;

	@Redirect(method = "renderItemInFirstPerson", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/entity/AbstractClientPlayer;getSwingProgress(F)F"))
	private float plebmc$swing(AbstractClientPlayer player, float partialTicks) {
		return PlebTweaks.swing(player.getSwingProgress(partialTicks));
	}

	@Inject(method = "renderItemInFirstPerson", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;pushMatrix()V", shift = At.Shift.AFTER))
	private void plebmc$viewModel(float partialTicks, CallbackInfo ci) {
		plebmc$mirrored = PlebTweaks.viewModelBegin(this.itemToRender);
	}

	@Inject(method = "renderItemInFirstPerson", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;popMatrix()V"))
	private void plebmc$viewModelEnd(float partialTicks, CallbackInfo ci) {
		PlebTweaks.viewModelEnd(plebmc$mirrored);
		plebmc$mirrored = false;
	}
}
