package net.plebmc.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.block.model.ItemCameraTransforms;
import net.minecraft.client.renderer.entity.RenderEntityItem;
import net.minecraft.client.resources.model.IBakedModel;
import net.minecraft.entity.item.EntityItem;
import net.plebmc.client.hud.PlebTweaks;

/** Item Physics: dropped items lie flat (or tumble) instead of the bob and spin. */
@Mixin(RenderEntityItem.class)
public abstract class MixinRenderEntityItem {

	@Unique
	private EntityItem plebmc$item;
	@Unique
	private double plebmc$x, plebmc$y, plebmc$z;
	@Unique
	private float plebmc$pt;
	@Unique
	private IBakedModel plebmc$model;
	@Unique
	private boolean plebmc$placed;

	@Inject(method = "func_177077_a", at = @At("HEAD"))
	private void plebmc$remember(EntityItem item, double x, double y, double z, float partialTicks, IBakedModel model,
			CallbackInfoReturnable<Integer> cir) {
		plebmc$item = item;
		plebmc$x = x;
		plebmc$y = y;
		plebmc$z = z;
		plebmc$pt = partialTicks;
		plebmc$model = model;
		plebmc$placed = false;
	}

	@Redirect(method = "func_177077_a", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;translate(FFF)V", ordinal = 0))
	private void plebmc$place(float x, float y, float z) {
		boolean placed = false;
		try {
			IBakedModel m = plebmc$model;
			if (m != null) {
				float scale = m.getItemCameraTransforms().getTransform(ItemCameraTransforms.TransformType.GROUND).scale.y;
				placed = PlebTweaks.itemPhysics(plebmc$item, plebmc$x, plebmc$y, plebmc$z, plebmc$pt, m.isGui3d(), scale);
			}
		} catch (Throwable t) {
			placed = false;
		}
		plebmc$placed = placed;
		if (!placed) {
			GlStateManager.translate(x, y, z);
		}
	}

	@Redirect(method = "func_177077_a", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GlStateManager;rotate(FFFF)V", ordinal = 0))
	private void plebmc$spin(float angle, float x, float y, float z) {
		if (!plebmc$placed) {
			GlStateManager.rotate(angle, x, y, z);
		}
	}
}
