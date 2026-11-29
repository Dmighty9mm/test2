package net.plebmc.forge.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.InventoryEffectRenderer;
import net.minecraft.inventory.Container;
import net.plebmc.client.hud.PlebTweaks;

/** Centered Inventory: potion effects don't push the inventory to the right. */
@Mixin(InventoryEffectRenderer.class)
public abstract class MixinInventoryEffectRenderer extends GuiContainer {

	@Shadow
	private boolean hasActivePotionEffects;

	private MixinInventoryEffectRenderer(Container c) {
		super(c);
	}

	@Inject(method = "updateActivePotionEffects", at = @At("RETURN"))
	private void plebmc$center(CallbackInfo ci) {
		if (hasActivePotionEffects && PlebTweaks.centerInventory()) {
			this.guiLeft = (this.width - this.xSize) / 2;
		}
	}
}
