package net.plebmc.client.hud;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.OpenGlHelper;

/** The bits of {@link VideoOptionsScreen} that differ between game versions (this is the Forge client's). */
final class VideoCompat {

	private VideoCompat() {
	}

	/** False for an option this computer can't use (greyed out, like Minecraft's own list does). */
	static boolean available(String option) {
		try {
			switch (option) {
			case "USE_VBO":
				return OpenGlHelper.vboSupported;
			case "FBO_ENABLE":
				return OpenGlHelper.isFramebufferEnabled() || OpenGlHelper.framebufferSupported;
			default:
				return true;
			}
		} catch (Throwable t) {
			return true;
		}
	}

	/** Which value a stepping option is on, counted from 0; -1 for an option this screen can't read. */
	static int index(net.minecraft.client.settings.GameSettings gs, String option) {
		switch (option) {
		case "GUI_SCALE":
			return gs.guiScale;
		case "PARTICLES":
			return gs.particleSetting;
		case "RENDER_CLOUDS":
			return gs.clouds;
		case "AMBIENT_OCCLUSION":
			return gs.ambientOcclusion;
		case "GRAPHICS":
			return gs.fancyGraphics ? 1 : 0;
		default:
			return -1;
		}
	}

	/** Java Edition draws at the window's size. */
	static boolean hasRenderScale() {
		return false;
	}

	/** The renderer options are the browser client's; Java Edition has none here. */
	static void engineOptions(VideoOptionsScreen s) {
	}

	static void resetEngineOptions(net.plebmc.client.mods.ClientPrefs pr, net.plebmc.client.mods.ClientPrefs d) {
	}

	/** After Apply. */
	static void applied(Minecraft mc) {
	}

	/** After the GUI scale changed: lay the screen out at the new size. */
	static void guiScaleChanged(Minecraft mc, GuiScreen s) {
		ScaledResolution sr = new ScaledResolution(mc);
		s.setWorldAndResolution(mc, sr.getScaledWidth(), sr.getScaledHeight());
	}

	/** Where closing the screen goes. */
	static GuiScreen closeTo(Minecraft mc, GuiScreen parent) {
		return parent;
	}

	static GuiScreen vanilla(Minecraft mc, GuiScreen parent) {
		return new GuiVideoSettings(parent, mc.gameSettings);
	}

	static boolean isVanilla(GuiScreen s) {
		return s instanceof GuiVideoSettings;
	}
}
