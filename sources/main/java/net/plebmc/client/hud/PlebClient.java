package net.plebmc.client.hud;

import java.nio.charset.StandardCharsets;

import net.lax1dude.eaglercraft.v1_8.EagRuntime;
import net.lax1dude.eaglercraft.v1_8.internal.KeyboardConstants;
import net.lax1dude.eaglercraft.v1_8.log4j.LogManager;
import net.lax1dude.eaglercraft.v1_8.log4j.Logger;
import net.lax1dude.eaglercraft.v1_8.netty.ByteBuf;
import net.lax1dude.eaglercraft.v1_8.netty.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetHandlerPlayClient;
import net.minecraft.entity.Entity;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.client.C17PacketCustomPayload;
import net.plebmc.client.apollo.Apollo;
import net.plebmc.client.apollo.module.BorderModule;
import net.plebmc.client.apollo.module.NickHiderModule;
import net.plebmc.client.apollo.module.OptionsOnlyModule;
import net.plebmc.client.mods.ClickCounter;
import net.plebmc.client.mods.HudBox;
import net.plebmc.client.mods.Mod;
import net.plebmc.client.mods.ModRegistry;
import net.plebmc.client.mods.ClientPrefs;
import net.plebmc.client.mods.SettingsStore;
import net.plebmc.client.network.PluginChannels;

/**
 * Glue between the vanilla 1.8 classes and PlebMc's own features (mods,
 * HUD, Apollo). Every vanilla hook is a single call into this class or
 * {@link PlebEntities}:
 * <ul>
 * <li>Minecraft.startGame: {@link #init}</li>
 * <li>Minecraft.runTick key events: {@link #onKeyDown}</li>
 * <li>Minecraft.clickMouse / rightClickMouse: {@link #onWorldClick}</li>
 * <li>Minecraft.loadWorld(null): {@link #onLeave}</li>
 * <li>S01PacketJoinGame.processPacket: {@link #onJoin}</li>
 * <li>S3FPacketCustomPayload.processPacket: {@link #onPayload}</li>
 * <li>GuiIngame.renderGameOverlay: {@link #renderHud}</li>
 * <li>EntityRenderer: {@link #zoomAllowed}, {@link #gamma}</li>
 * <li>EntityPlayerSP: {@link #sprintHeld}, {@link #borderBlocks}</li>
 * <li>FontRenderer: {@link #filterText} (nick hider)</li>
 * </ul>
 */
public final class PlebClient {

	public static final int KEY_RSHIFT = KeyboardConstants.KEY_RSHIFT;

	private static final Logger LOG = LogManager.getLogger("PlebMc");

	private static Minecraft mc;
	private static final ModRegistry mods = new ModRegistry();
	private static final ClickCounter clicks = new ClickCounter();
	private static GameView view;

	static final SettingsStore STORE = new SettingsStore() {
		@Override
		public String get(String key) {
			byte[] b = EagRuntime.getStorage("plebmc." + key);
			return b == null ? null : new String(b, StandardCharsets.UTF_8);
		}

		@Override
		public void set(String key, String value) {
			EagRuntime.setStorage("plebmc." + key, value == null ? null : value.getBytes(StandardCharsets.UTF_8));
		}
	};

	static final HudBox.Measure MEASURE = new HudBox.Measure() {
		@Override
		public int width(String s) {
			return Draw.width(s);
		}
	};

	private PlebClient() {
	}

	/** The saved Eaglercraft profile (name, skin, cape) has been read from storage. */
	private static volatile boolean profileLoaded;

	/**
	 * Call once the saved profile is loaded (the title screen does): from here on the
	 * account's name may be written into it. Returns true the first time.
	 */
	public static boolean profileLoaded() {
		boolean first = !profileLoaded;
		profileLoaded = true;
		return first;
	}

	public static void init(Minecraft minecraft) {
		if (mc != null) {
			return;
		}
		mc = minecraft;
		view = new GameView(minecraft, clicks);
		PluginChannels.Log log = new PluginChannels.Log() {
			@Override
			public void info(String msg) {
				LOG.info(msg);
			}

			@Override
			public void warn(String msg) {
				LOG.warn(msg);
			}
		};
		PluginChannels.setLog(log);
		Apollo.setLog(log);
		try {
			Apollo.init();
			// tells the PlebColors server plugin this client draws RGB text codes
			PluginChannels.register("plebmc:rgb", new PluginChannels.Handler() {
				@Override
				public void onMessage(String channel, byte[] data) {
					rgbServer = true; // PlebColors answered: this server sends true colors
				}
			});
			// saved PlebMc account sign-ins (tokens, never passwords) live in the browser's storage
			net.plebmc.client.cosmetics.PlebAccount.storage(STORE);
			// the PlebMc account this client plays as (the start screen signs in or makes one)
			net.plebmc.client.cosmetics.ClientSession.setup((url, json, done) -> net.lax1dude.eaglercraft.v1_8.internal.PlatformPlebHttp
					.post(url, json, (status, body) -> done.done(status, body)), STORE, name -> {
						// Not before the saved profile has been read: this runs at start-up, ahead of
						// EaglerProfile.read(), and saving then would write the default skin and cape
						// over the player's own. profileLoaded() sets the name once the profile is in.
						if (profileLoaded && !name.equals(net.lax1dude.eaglercraft.v1_8.profile.EaglerProfile.getName())) {
							net.lax1dude.eaglercraft.v1_8.profile.EaglerProfile.setName(name);
							net.lax1dude.eaglercraft.v1_8.profile.EaglerProfile.save();
						}
					});
			// tells outdated clients to update (the owner sets the latest version on the panel)
			net.plebmc.client.cosmetics.UpdateCheck.check(PlebClient.platformName());
			net.plebmc.client.cosmetics.Cosmetics.init(new PluginChannels.Log() {
				@Override
				public void info(String msg) {
					LOG.info(msg);
				}

				@Override
				public void warn(String msg) {
					LOG.warn(msg);
				}
			});
			net.plebmc.client.cosmetics.Cosmetics.setToasts(new net.plebmc.client.cosmetics.Cosmetics.Toasts() {
				@Override
				public void show(String title, String message) {
					net.plebmc.client.apollo.module.NotificationModule nm = Apollo
							.module(net.plebmc.client.apollo.module.NotificationModule.class);
					if (nm != null && ClientPrefs.get().toasts) {
						nm.showLocal(title, message, ClientPrefs.get().toastMs());
					}
				}
			});
			mods.load(STORE);
			net.plebmc.client.mods.FpsLarp.INSTANCE.load(STORE);
			ClientPrefs.get().load(STORE);
			net.plebmc.client.mods.OwnWaypoints.load(STORE);
			net.plebmc.client.mods.Passwords.load(STORE);
			net.plebmc.client.cosmetics.Cosmetics.loadSeen(STORE.get(QUESTS_SEEN_KEY));
			net.plebmc.client.cosmetics.Cosmetics.loadLook(STORE.get(LOOK_KEY));
			savedLook = net.plebmc.client.cosmetics.Cosmetics.lookVersion();
			// the shop's catalog and textures, saved in the browser's file system (IndexedDB)
			net.plebmc.client.cosmetics.Cosmetics.setCache(new net.plebmc.client.cosmetics.Cosmetics.Cache() {
				@Override
				public byte[] get(String key) {
					net.lax1dude.eaglercraft.v1_8.internal.vfs2.VFile2 f = new net.lax1dude.eaglercraft.v1_8.internal.vfs2.VFile2(
							"plebmc_shop", key.replace('/', '_'));
					return f.exists() ? f.getAllBytes() : null;
				}

				@Override
				public void put(String key, byte[] value) {
					new net.lax1dude.eaglercraft.v1_8.internal.vfs2.VFile2("plebmc_shop", key.replace('/', '_'))
							.setAllBytes(value);
				}
			});
		} catch (Throwable t) {
			LOG.warn("mod/Apollo init failed: " + t);
		}
		PluginChannels.addSessionListener(new PluginChannels.SessionListener() {
			@Override
			public void onJoin() {
			}

			@Override
			public void onReset() {
				mods.toggleSprint.reset();
				clicks.clear();
			}
		});
	}

	/** What Right Shift opens (Settings > Behavior). */
	static net.minecraft.client.gui.GuiScreen shiftScreen() {
		switch (ClientPrefs.get().shiftOpens) {
		case 1:
			return new ModsScreen(null);
		case 2:
			return LoginGateScreen.orSignIn(null, () -> new QuestsScreen(null));
		case 3:
			return LoginGateScreen.orSignIn(null, () -> new ShopScreen(null));
		default:
			return new LauncherScreen(null);
		}
	}

	public static ModRegistry mods() {
		return mods;
	}

	/** The frame count the debug lines show (Fps Larp can change it; the game never runs differently). */
	public static String larpDebug(String line) {
		try {
			return net.plebmc.client.mods.FpsLarp.INSTANCE.debugLine(line, Minecraft.getDebugFPS(),
					System.currentTimeMillis());
		} catch (Throwable t) {
			return line;
		}
	}

	static GameView view() {
		return view;
	}

	static final String QUESTS_SEEN_KEY = "questsSeen";
	static final String LOOK_KEY = "lastLook";
	private static int savedLook;

	/** Saves the last balance and outfit (for the title screen) when they changed. */
	static void saveLookIfChanged() {
		try {
			int v = net.plebmc.client.cosmetics.Cosmetics.lookVersion();
			if (v != savedLook) {
				savedLook = v;
				STORE.set(LOOK_KEY, net.plebmc.client.cosmetics.Cosmetics.lookJson());
			}
		} catch (Throwable t) {
			LOG.warn("could not save the last look: " + t);
		}
	}

	/** Remembers which quests the player has seen (for the NEW tags). */
	static void saveQuestsSeen() {
		try {
			STORE.set(QUESTS_SEEN_KEY, net.plebmc.client.cosmetics.Cosmetics.seenJson());
		} catch (Throwable t) {
			LOG.warn("could not save seen quests: " + t);
		}
	}

	/** Copies every setting (not the login) to the clipboard; false if that failed. */
	public static boolean exportSettings() {
		try {
			saveSettings();
			net.minecraft.client.gui.GuiScreen.setClipboardString(net.plebmc.client.mods.SettingsTransfer.export(STORE));
			return true;
		} catch (Throwable t) {
			LOG.warn("could not export settings: " + t);
			return false;
		}
	}

	/** Loads an export from the clipboard: the number of parts loaded, or -1 if it isn't one. */
	public static int importSettings() {
		try {
			int n = net.plebmc.client.mods.SettingsTransfer.importInto(STORE,
					net.minecraft.client.gui.GuiScreen.getClipboardString());
			if (n > 0) {
				mods.load(STORE);
				net.plebmc.client.mods.FpsLarp.INSTANCE.load(STORE);
				ClientPrefs.get().load(STORE);
			net.plebmc.client.mods.OwnWaypoints.load(STORE);
				saveSettings();
			}
			return n;
		} catch (Throwable t) {
			LOG.warn("could not import settings: " + t);
			return -1;
		}
	}

	/** Every game tick (also on menus): finishes account-panel requests on builds that poll them. */
	public static void tick() {
		net.lax1dude.eaglercraft.v1_8.internal.PlatformPlebHttp.poll();
		gameTick();
	}

	/** EntityRenderer, once a frame: packets the Ping Equalizer held back go out when their time is up. */
	public static void frame() {
		try {
			if (mc == null) {
				return;
			}
			PlebTweaks.frame(); // the freelook key
			if (mc.theWorld == null) {
				return;
			}
			NetHandlerPlayClient nh = mc.getNetHandler();
			if (nh != null && nh.getNetworkManager() instanceof net.lax1dude.eaglercraft.v1_8.socket.WebSocketNetworkManager) {
				((net.lax1dude.eaglercraft.v1_8.socket.WebSocketNetworkManager) nh.getNetworkManager()).flushDelayed();
			}
		} catch (Throwable t) {
			// never break a frame
		}
	}

	/** Counts game ticks while in a world (the Speed mod measures per tick). */
	static long gameTicks;

	/** The parts of a game tick that are the same on every build. */
	static void gameTick() {
		if (mc == null) {
			return;
		}
		try {
			if (mc.theWorld == null || mc.thePlayer == null) {
				gameTicks = 0;
				net.plebmc.client.mods.CombatMods.TRACKER.reset();
				mods.pingEqualizer.reset();
				return;
			}
			gameTicks++;
			PlebTweaks.combatTick();
			// the zoom key is read once a tick, so the cinematic camera follows it here
			// (it used to wait for the HUD's next redraw, and never came with the HUD hidden)
			syncZoomCamera();
			mods.pingEqualizer.update(mc.isSingleplayer() ? -1 : view.pingMs(), System.currentTimeMillis());
		} catch (Throwable t) {
			// a tick must never break on this
		}
	}

	/**
	 * Ping Equalizer: how long (ms) the connection holds each packet back, in
	 * each direction. 0 when the mod is off, blocked by the server, or outside
	 * a multiplayer world.
	 */
	public static int netDelay() {
		try {
			if (mc == null || mc.theWorld == null || mc.thePlayer == null || mc.isSingleplayer()) {
				return 0;
			}
			return mods.pingEqualizer.delayEachWay();
		} catch (Throwable t) {
			return 0;
		}
	}

	public static void saveSettings() {
		try {
			mods.save(STORE);
			net.plebmc.client.mods.FpsLarp.INSTANCE.save(STORE);
			ClientPrefs.get().save(STORE);
			net.plebmc.client.mods.OwnWaypoints.save(STORE);
			net.plebmc.client.mods.Passwords.save(STORE);
		} catch (Throwable t) {
			LOG.warn("could not save mod settings: " + t);
		}
	}

	// ==================== connection ====================

	/** S01PacketJoinGame handled: the connection is in play, announce channels. */
	public static void onJoin() {
		if (mc == null) {
			return;
		}
		brandPlayer = mc.thePlayer; // the brand that follows a join is for this player
		localPing = null;
		mods.reach.reset();
		mods.pingEqualizer.reset();
		PluginChannels.reset();
		PluginChannels.attach(new PluginChannels.Sender() {
			@Override
			public boolean send(String channel, byte[] data) {
				NetHandlerPlayClient nh = mc.getNetHandler();
				if (nh == null) {
					return false;
				}
				ByteBuf buf = Unpooled.buffer(data.length, data.length);
				buf.writeBytes(data);
				nh.addToSendQueue(new C17PacketCustomPayload(channel, new PacketBuffer(buf)));
				return true;
			}
		});
		PluginChannels.onJoin();
	}

	/** Any S3FPacketCustomPayload (runs before vanilla handles the channel). */
	public static void onPayload(String channel, PacketBuffer data) {
		if (mc == null || channel == null || data == null) {
			return;
		}
		try {
			if ("MC|Brand".equals(channel)) {
				onBrand();
			}
			int start = data.readerIndex();
			byte[] bytes = new byte[data.readableBytes()];
			data.getBytes(start, bytes);
			PluginChannels.dispatch(channel, bytes);
		} catch (Throwable t) {
			LOG.warn("plugin message on " + channel + " failed: " + t);
		}
	}

	/** The player the last server brand came for (a proxy gives you a new one on every server). */
	private static Object brandPlayer;

	/**
	 * Every server says its brand once when you arrive on it. A proxy (BungeeCord,
	 * Velocity) moves you between its servers without a new join: the client only
	 * sees a respawn, which makes a new player, and then the new server's brand.
	 * So a brand for a different player than the last brand's means "moved to
	 * another server", and everything the old server set up (waypoints, nametags,
	 * teams, glow, timers, blocked mods...) is dropped, the way a fresh join does.
	 * It used to stay until you relogged (PlebRPG waypoints and class tags in the hub).
	 */
	static void onBrand() {
		EntityPlayerSP p = mc.thePlayer;
		if (p == null) {
			return;
		}
		if (brandPlayer != null && brandPlayer != p) {
			serverSwitched();
		}
		brandPlayer = p;
	}

	static void serverSwitched() {
		LOG.info("moved to another server: clearing what the last one set up");
		localPing = null;
		try {
			Apollo.serverSwitched();
		} catch (Throwable t) {
			LOG.warn("server switch reset failed: " + t);
		}
	}

	/** Disconnect or world unload: drop all per-connection state. */
	public static void onLeave() {
		rgbServer = false;
		brandPlayer = null;
		localPing = null;
		ItemNbtWatch.reset();
		if (mc != null && PluginChannels.isJoined()) {
			PluginChannels.reset();
		}
	}

	// ==================== input ====================

	/** A key press in game with no screen open; true = consumed here. */
	/** The server's PlebColors plugin said it sends hex colors and gradients to this client. */
	static boolean rgbServer;

	public static boolean onKeyDown(int key) {
		if (mc == null || mc.currentScreen != null || mc.theWorld == null) {
			return false;
		}
		EasterEggs.gameKey(key);
		if (key == KEY_RSHIFT) {
			mc.displayGuiScreen(shiftScreen());
			return true;
		}
		if (key == mc.gameSettings.keyBindSprint.getKeyCode()) {
			mods.toggleSprint.onSprintKey();
		}
		if (key == 0) {
			return false; // an unset hotkey matches nothing
		}
		if (key == mods.squadPing.keyCode() && mc.gameSettings.keyBindSneak.isKeyDown()) {
			squadPing();
		} else if (mods.waypoints.isActive() && key == mods.waypoints.keyCode()
				&& !mc.gameSettings.keyBindSneak.isKeyDown()) {
			mc.displayGuiScreen(new WaypointsScreen(null));
			return true;
		}
		return false;
	}

	private static long lastPing;

	/**
	 * Sneak + the ping key (F unless changed): PlebNite (and other modern servers) mark the block you look
	 * at for your squad when you press the swap-hands key while sneaking.
	 * 1.8 has no off hand, so this sends that action itself: the player
	 * digging packet with action 6 (SWAP_ITEM_WITH_OFFHAND in 1.9+), which the
	 * server's version translator passes through. Only sent to servers that
	 * speak Apollo (never to a plain 1.8 server, which doesn't know action 6).
	 */
	static boolean squadPing() {
		if (!mods.squadPing.isActive() || mc.isSingleplayer() || !Apollo.isServerApollo()) {
			return false;
		}
		long now = System.currentTimeMillis();
		if (now - lastPing < 300L) {
			return false;
		}
		lastPing = now;
		NetHandlerPlayClient nh = mc.getNetHandler();
		if (nh == null || nh.getNetworkManager() == null) {
			return false;
		}
		// action 6, block position 0/0/0 (packed long), face 0 (down): what a 1.9+ client sends
		byte[] body = { 6, 0, 0, 0, 0, 0, 0, 0, 0, 0 };
		try {
			boolean sent = nh.getNetworkManager().sendRawPacket(0x07, body);
			if (sent) {
				markPing(now);
			}
			return sent;
		} catch (Throwable t) {
			LOG.warn("squad ping failed: " + t);
			return false;
		}
	}

	/** The block you just pinged {x, y, z} and when its highlight ends (ms), or null. */
	static long[] localPing;
	static final long PING_MS = 8000L;

	/** Lights up the block you pinged at once, like one of your own waypoints (the server's marker follows). */
	private static void markPing(long now) {
		try {
			Entity cam = mc.getRenderViewEntity();
			net.minecraft.util.MovingObjectPosition hit = cam == null ? null : cam.rayTrace(160.0, framePartialTicks);
			if (hit != null && hit.typeOfHit == net.minecraft.util.MovingObjectPosition.MovingObjectType.BLOCK
					&& hit.getBlockPos() != null) {
				net.minecraft.util.BlockPos b = hit.getBlockPos();
				localPing = new long[] { b.getX(), b.getY(), b.getZ(), now + PING_MS };
			}
		} catch (Throwable t) {
			localPing = null;
		}
	}

	/** In-world attack (0) or use (1) click. */
	public static void onWorldClick(int button) {
		clicks.click(button, System.currentTimeMillis());
	}

	/** EntityRenderer: may the built-in zoom key (C) zoom right now? */
	/**
	 * Minecraft.displayGuiScreen: swaps Minecraft's video settings for the
	 * PlebClient one (unless the player turned that off or asked for the old one).
	 */
	public static net.minecraft.client.gui.GuiScreen swapScreen(net.minecraft.client.gui.GuiScreen s) {
		if (mc == null || !VideoCompat.isVanilla(s)) {
			return s;
		}
		if (VideoOptionsScreen.openVanilla) {
			VideoOptionsScreen.openVanilla = false;
			return s;
		}
		if (!ClientPrefs.get().videoMenu) {
			return s;
		}
		try {
			return new VideoOptionsScreen(mc.currentScreen);
		} catch (Throwable t) {
			LOG.warn("video settings failed: " + t);
			return s;
		}
	}

	public static boolean zoomAllowed(boolean keyDown) {
		return keyDown && mods.zoom.isActive();
	}

	/** Zoom key pressed: the FOV to start at (the Zoom level setting). */
	public static float zoomStart(float eaglerDefault) {
		try {
			return mods.zoom.startFov();
		} catch (Throwable t) {
			return eaglerDefault;
		}
	}

	/** Mouse wheel while zooming. */
	public static float zoomScroll(float current, int wheel) {
		return mods.zoom.scrolled(current, wheel);
	}

	private static boolean smoothByZoom;
	private static boolean smoothBefore;

	/** Smooth camera while zoomed (and puts the player's own setting back after). */
	private static void syncZoomCamera() {
		boolean want = mc.isZoomKey && mods.zoom.isActive() && mods.zoom.smoothCamera() && mc.currentScreen == null;
		if (want != smoothByZoom) {
			if (want) {
				smoothBefore = mc.gameSettings.smoothCamera;
				mc.gameSettings.smoothCamera = true;
			} else {
				mc.gameSettings.smoothCamera = smoothBefore;
			}
			smoothByZoom = want;
		}
	}

	/** EntityRenderer.updateLightmap: the gamma to use. */
	public static float gamma(float base) {
		float min = mods.fullbright.minLight();
		return min > 0f ? Math.max(base, min * 16f) : base;
	}

	/**
	 * Minecraft.clickMouse on a miss: apply the vanilla 10-tick miss penalty
	 * unless the server's Apollo combat module turned it off.
	 */
	public static boolean missPenalty() {
		Object m = Apollo.module("combat");
		return !(m instanceof OptionsOnlyModule && ((OptionsOnlyModule) m).option("disable-miss-penalty", false));
	}

	public static boolean sprintHeld() {
		return mods.toggleSprint.sprintHeld();
	}

	/** EntityPlayerSP.moveEntity: would this horizontal move cross an Apollo border that forbids it? */
	public static boolean borderBlocks(double fromX, double fromZ, double toX, double toZ) {
		BorderModule b = Apollo.module(BorderModule.class);
		return b != null && b.isEnabled() && b.blocksMove("", fromX, fromZ, toX, toZ);
	}

	/** FontRenderer: Apollo nick hider swaps the player's own name in drawn text. */
	/** Own Nametag mod: your name over your own head (the caller checks the camera is in third person). */
	public static boolean showOwnName() {
		try {
			return mods != null && mods.ownNametag.isActive();
		} catch (Throwable t) {
			return false;
		}
	}

	/**
	 * Render: the tilt of a nametag toward the camera. The front-facing third
	 * person view looks back at the player, so there the tilt is the other way
	 * (vanilla 1.8 forgets this and names lean away from the camera).
	 */
	public static float nameTilt(float playerViewX) {
		return mc != null && mc.gameSettings.thirdPersonView == 2 ? -playerViewX : playerViewX;
	}

	public static String filterText(String text) {
		if (text == null || mc == null || mc.thePlayer == null) {
			return text;
		}
		NickHiderModule nh = Apollo.module(NickHiderModule.class);
		if (nh == null || !nh.isEnabled() || nh.nick().isEmpty()) {
			return text;
		}
		return nh.apply(text, mc.thePlayer.getName());
	}

	// ==================== HUD ====================

	/** GuiIngame.renderGameOverlay end: Apollo overlays then HUD mods. */
	/** The partial tick of the frame being drawn (HUD mods read the camera with it). */
	static float framePartialTicks = 1f;

	/**
	 * EntityRenderer, every frame after the world and under the game's HUD: the
	 * markers that follow the world.
	 */
	public static void renderWorldMarkers(int guiW, int guiH, float partialTicks) {
		if (mc == null || mc.theWorld == null) {
			return;
		}
		try {
			Entity cam = mc.getRenderViewEntity();
			if (cam == null) {
				return;
			}
			double ex = cam.prevPosX + (cam.posX - cam.prevPosX) * partialTicks;
			double ey = cam.prevPosY + (cam.posY - cam.prevPosY) * partialTicks + cam.getEyeHeight();
			double ez = cam.prevPosZ + (cam.posZ - cam.prevPosZ) * partialTicks;
			float yaw = cam.prevRotationYaw + (cam.rotationYaw - cam.prevRotationYaw) * partialTicks;
			float pitch = cam.prevRotationPitch + (cam.rotationPitch - cam.prevRotationPitch) * partialTicks;
			ApolloOverlay.INSTANCE.renderWorld(guiW, guiH, mc.gameSettings.thirdPersonView == 0, ex, ey, ez, yaw, pitch,
					mc.gameSettings.fovSetting, mc.displayWidth, mc.displayHeight, partialTicks);
		} catch (Throwable t) {
			// drawing must never break the frame
		}
	}

	public static void renderHud(ScaledResolution res, float partialTicks) {
		if (mc == null) {
			return;
		}
		framePartialTicks = partialTicks;
		try {
			PlebVisuals.deathCheck();
		} catch (Throwable t) {
			LOG.warn("death check failed: " + t);
		}
		try {
			FpsBoost.sync(mc, mods.fpsBoost.isActive());
		} catch (Throwable t) {
			LOG.warn("FPS boost failed: " + t);
		}
		ItemNbtWatch.tick(mc);
		try {
			Apollo.tick();
		} catch (Throwable t) {
			LOG.warn("Apollo tick failed: " + t);
		}
		if (!GlCompat.hudIsBuffered()) {
			drawHud(res.getScaledWidth(), res.getScaledHeight(), partialTicks);
		}
	}

	/**
	 * EntityRenderer, every frame, right after the game's own HUD has been laid
	 * over the world. The web client only redraws that HUD a few times a second
	 * (it keeps it in a buffer), which made every mod lag behind: the compass
	 * turned in steps, Speed and Keystrokes were late. PlebClient's HUD is drawn
	 * here instead, straight to the screen, so it is new on every frame.
	 */
	public static void renderHudFrame(int guiW, int guiH, float partialTicks) {
		if (mc == null || mc.theWorld == null || mc.thePlayer == null || !GlCompat.hudIsBuffered()) {
			return;
		}
		framePartialTicks = partialTicks;
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableBlend();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.tryBlendFuncSeparate(770, 771, 1, 0);
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableAlpha();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.color(1f, 1f, 1f, 1f);
		drawHud(guiW, guiH, partialTicks);
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.color(1f, 1f, 1f, 1f);
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.disableLighting();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableAlpha();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.disableBlend();
	}

	/** The Apollo overlays, the HUD mods and the secret mods, for the frame being drawn. */
	private static void drawHud(int guiW, int guiH, float partialTicks) {
		try {
			long now = Apollo.now();
			Entity cam = mc.getRenderViewEntity();
			boolean have = cam != null && mc.gameSettings.thirdPersonView == 0;
			double ex = 0, ey = 0, ez = 0;
			float yaw = 0, pitch = 0;
			if (cam != null) {
				ex = cam.prevPosX + (cam.posX - cam.prevPosX) * partialTicks;
				ey = cam.prevPosY + (cam.posY - cam.prevPosY) * partialTicks + cam.getEyeHeight();
				ez = cam.prevPosZ + (cam.posZ - cam.prevPosZ) * partialTicks;
				yaw = cam.prevRotationYaw + (cam.rotationYaw - cam.prevRotationYaw) * partialTicks;
				pitch = cam.prevRotationPitch + (cam.rotationPitch - cam.prevRotationPitch) * partialTicks;
			}
			float fov = mc.entityRenderer.currentProjMatrixFOV > 1f ? mc.entityRenderer.currentProjMatrixFOV
					: mc.gameSettings.fovSetting;
			ApolloOverlay.INSTANCE.render(guiW, guiH, now, have, ex, ey, ez, yaw, pitch, fov, mc.displayWidth,
					mc.displayHeight, partialTicks);
			if (!(mc.currentScreen instanceof HudEditorScreen)
					&& !mc.gameSettings.showDebugInfo && !ClientPrefs.get().hideHudOn(screenKind(mc.currentScreen))) {
				lowHealth(guiW, guiH);
				for (Mod m : mods.all()) {
					if (m.hasHud() && m.isActive()) {
						drawMod(m, m.layout(view, MEASURE), guiW, guiH, false);
					}
				}
			}
		} catch (Throwable t) {
			LOG.warn("HUD render failed: " + t);
		}
		try {
			SecretMods.hud(guiW, guiH);
			VoteAlert.render(guiW, guiH);
			if (!(mc.currentScreen instanceof PlebScreen)) {
				EasterEggs.overlay(guiW, guiH);
			}
		} catch (Throwable t) {
			LOG.warn("vote alert failed: " + t);
		}
	}

	/** What kind of screen is open, for the Hide HUD options (Settings > HUD). */
	static int screenKind(net.minecraft.client.gui.GuiScreen s) {
		if (s == null) {
			return ClientPrefs.SCREEN_NONE;
		}
		if (s instanceof net.minecraft.client.gui.GuiChat) {
			return ClientPrefs.SCREEN_CHAT;
		}
		if (s instanceof net.minecraft.client.gui.inventory.GuiContainer) {
			return ClientPrefs.SCREEN_INVENTORY;
		}
		return ClientPrefs.SCREEN_MENU;
	}

	/** Draws one HUD box at its saved position; returns {x, y, w, h}. */
	static int[] drawMod(Mod m, HudBox box, int guiW, int guiH, boolean outline) {
		return drawMod(m, box, guiW, guiH, outline ? 0xFFFFFF55 : 0);
	}

	/**
	 * Draws one HUD box at its saved position with the mod's size, text
	 * color and background; returns its on-screen {x, y, w, h}.
	 */
	static int[] drawMod(Mod m, HudBox box, int guiW, int guiH, int outline) {
		if (box == null || box.width <= 0) {
			return null;
		}
		float sc = m.hudScale();
		int w = Math.max(1, Math.round(box.width * sc));
		int h = Math.max(1, Math.round(box.height * sc));
		int[] p = ModRegistry.place(m, w, h, guiW, guiH);
		int textColor = m.hudTextColor();
		int bg = m.hudBackground();
		boolean shadow = ClientPrefs.get().hudShadow;
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.pushMatrix();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.translate(p[0], p[1], 0f);
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.scale(sc, sc, 1f);
		for (HudBox.Rect r : box.rects) {
			int c = r.argb;
			if (bg >= 0 && (c == HudBox.BG || c == HudBox.BG_LIGHT)) {
				c = bg;
			}
			Draw.fill(r.x, r.y, r.w, r.h, c);
		}
		if (!box.items.isEmpty()) {
			drawItems(box.items);
			// text over the icons (item models draw in front of z 0)
			net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.translate(0f, 0f, 200f);
		}
		long now = System.currentTimeMillis();
		for (HudBox.Text t : box.texts) {
			int c = textColor != 0 && t.argb == HudBox.TEXT ? textColor : t.argb;
			float tx = t.centered ? t.x - Draw.width(t.text) / 2f : t.x;
			if (c == Mod.CHROMA) {
				drawChroma(t.text, tx, t.y, p[0] + tx * sc, now, shadow);
			} else {
				Draw.text(t.text, tx, t.y, c, shadow);
			}
		}
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.popMatrix();
		if (outline != 0) {
			Draw.fill(p[0] - 1, p[1] - 1, w + 2, 1, outline);
			Draw.fill(p[0] - 1, p[1] + h, w + 2, 1, outline);
			Draw.fill(p[0] - 1, p[1], 1, h, outline);
			Draw.fill(p[0] + w, p[1], 1, h, outline);
		}
		return new int[] { p[0], p[1], w, h };
	}

	/** Rainbow text, one character at a time; screenX keeps the wave lined up across boxes. */
	static void drawChroma(String text, float x, float y, float screenX, long now, boolean shadow) {
		String fmt = "";
		for (int i = 0; i < text.length(); i++) {
			char ch = text.charAt(i);
			if (ch == '\u00a7' && i + 1 < text.length()) {
				char k = Character.toLowerCase(text.charAt(i + 1));
				fmt = k >= 'k' && k <= 'o' ? fmt + "\u00a7" + k : "";
				i++;
				continue;
			}
			String one = fmt + ch;
			Draw.text(one, x, y, Mod.chroma(screenX, now), shadow);
			float cw = Draw.width(one);
			x += cw;
			screenX += cw;
		}
	}

	/** Real item icons (the stack when there is one, else the named item). */
	static void drawItems(java.util.List<HudBox.Item> items) {
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableRescaleNormal();
		net.minecraft.client.renderer.RenderHelper.enableGUIStandardItemLighting();
		try {
			for (HudBox.Item it : items) {
				net.minecraft.item.ItemStack st = it.stack instanceof net.minecraft.item.ItemStack
						? (net.minecraft.item.ItemStack) it.stack
						: ItemIcons.forName(it.id);
				if (st != null) {
					mc.getRenderItem().renderItemAndEffectIntoGUI(st, it.x, it.y);
				}
			}
		} catch (Throwable t) {
			LOG.warn("item icon failed: " + t);
		}
		net.minecraft.client.renderer.RenderHelper.disableStandardItemLighting();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.disableRescaleNormal();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.disableLighting();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableBlend();
		net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager.enableAlpha();
	}

	/** Red screen edges while health is low (Low Health Warning). */
	private static void lowHealth(int w, int h) {
		float k = mods.lowHealth.intensity(view.health(), System.currentTimeMillis());
		if (k <= 0f) {
			return;
		}
		int band = Math.max(12, Math.min(w, h) / 6);
		for (int i = 0; i < band; i++) {
			float f = 1f - i / (float) band;
			int a = Math.round(170 * k * f * f);
			if (a <= 0) {
				continue;
			}
			int c = (a << 24) | 0xC01010;
			Draw.fill(i, i, w - i * 2, 1, c);
			Draw.fill(i, h - 1 - i, w - i * 2, 1, c);
			Draw.fill(i, i + 1, 1, h - i * 2 - 2, c);
			Draw.fill(w - 1 - i, i + 1, 1, h - i * 2 - 2, c);
		}
	}

	static EntityPlayerSP player() {
		return mc == null ? null : mc.thePlayer;
	}

	/** "web", "wasm" or "desktop", for the panel's version stats. */
	static String platformName() {
		try {
			String t = String.valueOf(net.lax1dude.eaglercraft.v1_8.EagRuntime.getPlatformType());
			if (t.contains("WASM")) {
				return "wasm";
			}
			if (t.contains("JAVASCRIPT")) {
				return "web";
			}
			return t.toLowerCase();
		} catch (RuntimeException e) {
			return "unknown";
		}
	}
}
