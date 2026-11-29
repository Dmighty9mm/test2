package net.plebmc.client.hud;

import net.lax1dude.eaglercraft.v1_8.Display;
import net.lax1dude.eaglercraft.v1_8.minecraft.GuiScreenVideoSettingsWarning;
import net.lax1dude.eaglercraft.v1_8.opengl.EaglercraftGPU;
import net.lax1dude.eaglercraft.v1_8.opengl.ext.dynamiclights.DynamicLightsStateManager;
import net.lax1dude.eaglercraft.v1_8.recording.ScreenRecordingController;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiVideoSettings;
import net.minecraft.client.gui.ScaledResolution;

/** The bits of {@link VideoOptionsScreen} that differ between game versions (this is the browser client's). */
final class VideoCompat {

	private VideoCompat() {
	}

	/** False for an option this device can't use (greyed out, like Minecraft's own list does). */
	static boolean available(String option) {
		try {
			switch (option) {
			case "EAGLER_DYNAMIC_LIGHTS":
				return DynamicLightsStateManager.isSupported();
			case "MIPMAP_LEVELS":
				return EaglercraftGPU.checkOpenGLESVersion() >= 300;
			case "FULLSCREEN":
				return Display.supportsFullscreen();
			case "EAGLER_VSYNC":
				return !ScreenRecordingController.isVSyncLocked();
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
		case "FXAA":
			return gs.fxaa;
		case "OF_BETTER_GRASS":
			return gs.betterGrassOF;
		case "OF_CONNECTED_TEXTURES":
			return gs.connectedTexturesOF;
		default:
			return -1;
		}
	}

	/** The browser client can draw at a lower resolution. */
	static boolean hasRenderScale() {
		return true;
	}

	/** The Performance page's rows for the client's own renderer options. */
	static void engineOptions(VideoOptionsScreen s) {
		final net.plebmc.client.mods.ClientPrefs pr = net.plebmc.client.mods.ClientPrefs.get();
		s.engineCycle("Adaptive Resolution",
				"Lowers the resolution by itself while your frame rate is under this target (never below 50%), and raises it again when there is room. The HUD and menus stay the same size.",
				3, net.plebmc.client.mods.ClientPrefs.ADAPTIVE_RES, () -> pr.adaptiveRes, v -> pr.adaptiveRes = v);
		s.engineTick("Use Fog Occlusion",
				"Chunks that are completely hidden by the fog at the edge of your render distance are not drawn. Fewer chunks means less work for your graphics card. Does nothing with Fog turned off.",
				2, () -> pr.fogCulling, v -> pr.fogCulling = v);
	}

	static void resetEngineOptions(net.plebmc.client.mods.ClientPrefs pr, net.plebmc.client.mods.ClientPrefs d) {
		pr.fogCulling = d.fogCulling;
		pr.adaptiveRes = d.adaptiveRes;
	}

	/** After Apply. */
	static void applied(Minecraft mc) {
		if (mc.renderGlobal != null) {
			mc.renderGlobal.setDisplayListEntitiesDirty();
		}
	}

	/** After the GUI scale changed: lay the screen (and the HUD) out at the new size. */
	static void guiScaleChanged(Minecraft mc, GuiScreen s) {
		ScaledResolution sr = mc.scaledResolution = new ScaledResolution(mc);
		int w = sr.getScaledWidth(), h = sr.getScaledHeight();
		s.setWorldAndResolution(mc, w, h);
		mc.voiceOverlay.setResolution(w, h);
		mc.notifRenderer.setResolution(mc, w, h, sr.getScaleFactor());
	}

	/** Where closing the screen goes: the parent, or the game's warning about bad video settings first. */
	static GuiScreen closeTo(Minecraft mc, GuiScreen parent) {
		int issues = mc.gameSettings.checkBadVideoSettings();
		return issues != 0 ? new GuiScreenVideoSettingsWarning(parent, issues) : parent;
	}

	static GuiScreen vanilla(Minecraft mc, GuiScreen parent) {
		return new GuiVideoSettings(parent, mc.gameSettings);
	}

	static boolean isVanilla(GuiScreen s) {
		return s instanceof GuiVideoSettings;
	}
}
