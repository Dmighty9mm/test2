package net.plebmc.client.hud;

import java.util.List;

import net.lax1dude.eaglercraft.v1_8.Keyboard;
import net.lax1dude.eaglercraft.v1_8.opengl.GlStateManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.enchantment.EnchantmentHelper;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumParticleTypes;
import net.minecraft.util.MovingObjectPosition;
import net.plebmc.client.mods.ExtraMods;
import net.plebmc.client.mods.ModRegistry;

/**
 * Game hooks for the mods in {@link ExtraMods}: Esc closes menus, scrollable
 * tooltips, the saturation outline, particles, view model, item physics,
 * centered inventory, freelook and reach display. Every hook is one call
 * from a vanilla class and does nothing while its mod is off.
 */
public final class PlebTweaks {

	private PlebTweaks() {
	}

	private static ModRegistry mods() {
		return PlebClient.mods();
	}

	// ==================== Esc closes menus ====================

	/** GuiScreen / GuiContainer / GuiChat: does Esc close this menu? */
	public static boolean escCloses() {
		try {
			return mods().escClose.isActive();
		} catch (Throwable t) {
			return false;
		}
	}

	// ==================== scrollable tooltips ====================

	private static long tooltipAt;

	/**
	 * GuiScreen.drawHoveringText, before it draws: moves the tooltip by what
	 * the player scrolled. Returns true when {@link #tooltipEnd} has a matrix to pop.
	 */
	public static boolean tooltipBegin(List<String> lines, int mouseY, int screenH) {
		try {
			ExtraMods.TooltipScroll t = mods().tooltipScroll;
			if (!t.isActive() || lines == null || lines.isEmpty()) {
				return false;
			}
			t.subject(lines.get(0) + "#" + lines.size());
			tooltipAt = System.currentTimeMillis();
			int h = 8 + (lines.size() > 1 ? 2 + (lines.size() - 1) * 10 : 0);
			int y = mouseY - 12;
			if (y + h + 6 > screenH) {
				y = screenH - h - 6; // where vanilla puts it
			}
			int dy = t.place(y, h, screenH) - y;
			int dx = t.dx();
			if (dx == 0 && dy == 0) {
				return false;
			}
			GlStateManager.pushMatrix();
			GlStateManager.translate((float) dx, (float) dy, 0f);
			return true;
		} catch (Throwable e) {
			return false;
		}
	}

	public static void tooltipEnd(boolean pushed) {
		if (pushed) {
			GlStateManager.popMatrix();
		}
	}

	/** GuiScreen.handleMouseInput: the wheel moved (0 = it didn't). */
	public static void tooltipWheel(int dwheel) {
		if (dwheel == 0) {
			return;
		}
		try {
			ExtraMods.TooltipScroll t = mods().tooltipScroll;
			// only while a tooltip is on screen (one was drawn in the last few frames)
			if (t.isActive() && System.currentTimeMillis() - tooltipAt < 200L) {
				t.wheel(dwheel > 0 ? 1 : -1, GuiScreen.isShiftKeyDown());
			}
		} catch (Throwable e) {
			// never break input
		}
	}

	// ==================== saturation ====================

	/** The hunger icon's shape (9x9), to draw its edge in yellow. */
	private static final String[] SHANK = { "..##.....", ".####....", "######...", "#######..", ".######..", "..#####..",
			"...######", "......###", "......##." };
	/** {x, y, width} runs of edge pixels. */
	private static int[][] shankEdge;

	private static boolean shank(int x, int y) {
		return x >= 0 && y >= 0 && x < 9 && y < 9 && SHANK[y].charAt(x) == '#';
	}

	private static int[][] shankEdge() {
		if (shankEdge == null) {
			java.util.List<int[]> runs = new java.util.ArrayList<>();
			for (int y = 0; y < 9; y++) {
				for (int x = 0; x < 9; x++) {
					boolean edge = shank(x, y) && !(shank(x - 1, y) && shank(x + 1, y) && shank(x, y - 1) && shank(x, y + 1));
					if (edge) {
						runs.add(new int[] { x, y, 1 });
					}
				}
			}
			shankEdge = runs.toArray(new int[0][]);
		}
		return shankEdge;
	}

	public static final int SATURATION_COLOR = 0xFFFFD83D;

	/**
	 * GuiIngame, after it drew hunger icon {@code index} (0 = the rightmost) at
	 * x, y: a yellow edge on it for the saturation that icon stands for.
	 */
	public static void saturationIcon(int x, int y, int index) {
		try {
			ExtraMods.Saturation s = mods().saturation;
			if (!s.outline()) {
				return;
			}
			float fill = ExtraMods.Saturation.iconFill(PlebClient.view().saturation(), index);
			if (fill <= 0f) {
				return;
			}
			int from = 9 - Math.round(fill * 9f);
			for (int[] r : shankEdge()) {
				if (r[0] >= from) {
					Draw.fill(x + r[0], y + r[1], r[2], 1, SATURATION_COLOR);
				}
			}
			GlStateManager.color(1f, 1f, 1f, 1f);
			GlStateManager.enableBlend();
			// the next icons come from the same sheet
			Minecraft.getMinecraft().getTextureManager().bindTexture(net.minecraft.client.gui.Gui.icons);
		} catch (Throwable t) {
			// drawing must never break the HUD
		}
	}

	// ==================== particles ====================

	private static final java.util.Random RNG = new java.util.Random();

	/** RenderGlobal.spawnParticle: how many particles to make in place of this one. */
	public static int particleCount(int particleId) {
		try {
			ExtraMods.Particles p = mods().particles;
			return p.isActive() ? p.count(particleId, RNG.nextFloat()) : 1;
		} catch (Throwable t) {
			return 1;
		}
	}

	/** EffectRenderer.addEffect: true while "All particles" is set to None. */
	public static boolean noParticles() {
		try {
			ExtraMods.Particles p = mods().particles;
			return p.isActive() && p.multiplier(-1) <= 0f;
		} catch (Throwable t) {
			return false;
		}
	}

	private static int attackedId = Integer.MIN_VALUE;
	private static long attackedAt;

	/**
	 * EffectRenderer.emitParticleAtEntity: with "Only my hits" on, hit particles
	 * (critical, sharpness) are skipped unless you hit that entity just now.
	 */
	public static boolean skipHitParticles(Entity target, EnumParticleTypes type) {
		try {
			if (type != EnumParticleTypes.CRIT && type != EnumParticleTypes.CRIT_MAGIC) {
				return false;
			}
			ExtraMods.Particles p = mods().particles;
			if (!p.onlyOwn() || target == null) {
				return false;
			}
			return target.getEntityId() != attackedId || System.currentTimeMillis() - attackedAt > 600L;
		} catch (Throwable t) {
			return false;
		}
	}

	// ==================== attacks: reach display, always sharpness ====================

	/** Minecraft.clickMouse, as you hit an entity. */
	public static void onAttack(Entity target) {
		try {
			Minecraft mc = Minecraft.getMinecraft();
			if (target == null || mc.thePlayer == null) {
				return;
			}
			long now = System.currentTimeMillis();
			attackedId = target.getEntityId();
			attackedAt = now;
			net.plebmc.client.mods.CombatMods.TRACKER.attack(target.getEntityId(),
					target instanceof EntityLivingBase ? ((EntityLivingBase) target).hurtTime : 0, now);
			MovingObjectPosition hit = mc.objectMouseOver;
			Entity cam = mc.getRenderViewEntity();
			if (hit != null && hit.hitVec != null && cam != null) {
				mods().reach.record(cam.getPositionEyes(1f).distanceTo(hit.hitVec), now);
			}
			if (mods().particles.alwaysSharpness() && target instanceof EntityLivingBase && target.canAttackWithItem()) {
				ItemStack held = mc.thePlayer.getHeldItem();
				float bonus = EnchantmentHelper.func_152377_a(held, ((EntityLivingBase) target).getCreatureAttribute());
				if (bonus <= 0f) { // with a real enchantment the game shows them itself
					mc.effectRenderer.emitParticleAtEntity(target, EnumParticleTypes.CRIT_MAGIC);
				}
			}
		} catch (Throwable t) {
			// an attack must never fail on this
		}
	}

	// ==================== hit color, hit sound, combo, kill sound ====================

	private static final net.plebmc.client.mods.CombatMods.Tracker.Probe PROBE = new net.plebmc.client.mods.CombatMods.Tracker.Probe() {
		@Override
		public int hurtTime(int id) {
			Entity e = Minecraft.getMinecraft().theWorld.getEntityByID(id);
			return e instanceof EntityLivingBase ? ((EntityLivingBase) e).hurtTime : -1;
		}

		@Override
		public boolean dead(int id) {
			Entity e = Minecraft.getMinecraft().theWorld.getEntityByID(id);
			return e instanceof EntityLivingBase
					&& (((EntityLivingBase) e).getHealth() <= 0f || ((EntityLivingBase) e).deathTime > 0);
		}
	};

	/** Every game tick in a world: which of your hits landed or killed, and their sounds. */
	public static void combatTick() {
		try {
			Minecraft mc = Minecraft.getMinecraft();
			net.plebmc.client.mods.CombatMods.Tracker tr = net.plebmc.client.mods.CombatMods.TRACKER;
			if (mc.theWorld == null || mc.thePlayer == null) {
				tr.reset();
				return;
			}
			int ev = tr.tick(PROBE, mc.thePlayer.hurtTime, System.currentTimeMillis());
			if ((ev & net.plebmc.client.mods.CombatMods.Tracker.KILL) != 0) {
				play(mods().killSound, tr.killId());
			} else if ((ev & net.plebmc.client.mods.CombatMods.Tracker.HIT) != 0) {
				play(mods().hitSound, tr.hitId()); // a killing blow plays only the kill sound
			}
		} catch (Throwable t) {
			// a tick must never break on this
		}
	}

	private static void play(net.plebmc.client.mods.CombatMods.SoundMod m, int entityId) {
		Minecraft mc = Minecraft.getMinecraft();
		Entity e = mc.theWorld.getEntityByID(entityId);
		if (!m.isActive() || !m.playsFor(e instanceof net.minecraft.entity.player.EntityPlayer)) {
			return;
		}
		Entity me = mc.thePlayer;
		mc.theWorld.playSound(me.posX, me.posY + me.getEyeHeight(), me.posZ, m.soundId(), m.volume(), m.pitch(), false);
	}

	/**
	 * RendererLivingEntity.setBrightness, for a hurt (or dying) entity: the
	 * Hit Color mod's {r, g, b, strength}, or null for the game's red.
	 */
	public static float[] hitColor(EntityLivingBase e) {
		try {
			return mods().hitColor.flash(e instanceof net.minecraft.entity.player.EntityPlayer, System.currentTimeMillis());
		} catch (Throwable t) {
			return null;
		}
	}

	// ==================== view model ====================

	/**
	 * ItemRenderer.renderItemInFirstPerson, inside its matrix: moves, resizes
	 * and mirrors the hand. Returns true when the hand is mirrored (pass it to
	 * {@link #viewModelEnd}).
	 */
	public static boolean viewModelBegin(ItemStack held) {
		try {
			ExtraMods.ViewModel v = mods().viewModel;
			if (!v.isActive()) {
				return false;
			}
			// a map would read backwards in a mirror
			boolean left = v.leftHand() && !(held != null && held.getItem() == Items.filled_map);
			if (left) {
				GlStateManager.scale(-1f, 1f, 1f);
				GlStateManager.cullFace(1028); // GL_FRONT: mirroring turns every face around
			}
			if (!v.neutral()) {
				float[] o = v.offset();
				GlStateManager.translate(o[0], o[1], -o[2]);
				float s = v.scale();
				if (s != 1f) {
					// resize around where the hand is, not around the camera
					GlStateManager.translate(0.56f, -0.52f, -0.72f);
					GlStateManager.scale(s, s, s);
					GlStateManager.translate(-0.56f, 0.52f, 0.72f);
				}
			}
			return left;
		} catch (Throwable t) {
			return false;
		}
	}

	public static void viewModelEnd(boolean mirrored) {
		if (mirrored) {
			GlStateManager.cullFace(1029); // GL_BACK
		}
	}

	/** ItemRenderer: the swing animation's strength. */
	public static float swing(float progress) {
		try {
			return progress * mods().viewModel.swing();
		} catch (Throwable t) {
			return progress;
		}
	}

	// ==================== item physics ====================

	/**
	 * RenderEntityItem: places a dropped item (flat on the ground, tumbling in
	 * the air). False = the mod is off and vanilla places it.
	 */
	public static boolean itemPhysics(EntityItem item, double x, double y, double z, float partialTicks, boolean block,
			float groundScale) {
		try {
			ExtraMods.ItemPhysics ip = mods().itemPhysics;
			if (!ip.isActive() || item == null) {
				return false;
			}
			boolean ground = item.onGround;
			float yaw = item.hoverStart * 57.295776f; // each item keeps its own facing
			float pitch = ip.pitch(ground, item.getAge() + partialTicks, item.getEntityId());
			if (block) {
				GlStateManager.translate((float) x, (float) y + 0.25f * groundScale + (ground ? 0f : 0.1f), (float) z);
				GlStateManager.rotate(yaw, 0f, 1f, 0f);
				if (!ground) {
					GlStateManager.rotate(pitch, 1f, 0f, 0f);
				}
			} else if (ground) {
				GlStateManager.translate((float) x, (float) y + 0.02f, (float) z);
				GlStateManager.rotate(yaw, 0f, 1f, 0f);
				GlStateManager.rotate(90f, 1f, 0f, 0f);
			} else {
				GlStateManager.translate((float) x, (float) y + 0.25f * groundScale, (float) z);
				GlStateManager.rotate(yaw, 0f, 1f, 0f);
				GlStateManager.rotate(pitch, 1f, 0f, 0f);
			}
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	// ==================== centered inventory ====================

	/** InventoryEffectRenderer: keep the inventory in the middle when potion effects are listed. */
	public static boolean centerInventory() {
		try {
			return mods().centeredInventory.isActive();
		} catch (Throwable t) {
			return false;
		}
	}

	// ==================== freelook ====================

	private static boolean freeKeyWasDown;
	private static int viewBefore = -1;

	/** Once a frame: follows the freelook key and switches the camera. */
	public static void frame() {
		Minecraft mc = Minecraft.getMinecraft();
		ExtraMods.Freelook f = mods().freelook;
		boolean can = mc.theWorld != null && mc.thePlayer != null && mc.currentScreen == null;
		boolean was = f.looking();
		boolean now = false;
		if (can) {
			boolean down = f.keyCode() > 0 && Keyboard.isKeyDown(f.keyCode());
			now = f.update(down, down && !freeKeyWasDown, mc.thePlayer.rotationYaw, mc.thePlayer.rotationPitch);
			freeKeyWasDown = down;
		} else {
			f.stop();
			freeKeyWasDown = false;
		}
		if (now && !was) {
			viewBefore = mc.gameSettings.thirdPersonView;
			mc.gameSettings.thirdPersonView = 1;
		} else if (!now && was) {
			mc.gameSettings.thirdPersonView = viewBefore < 0 ? 0 : viewBefore;
			viewBefore = -1;
		}
	}

	/** EntityRenderer: mouse movement. True = freelook took it, the player doesn't turn. */
	public static boolean freelookTurn(float yaw, float pitch) {
		try {
			ExtraMods.Freelook f = mods().freelook;
			if (!f.looking()) {
				return false;
			}
			f.turn(yaw * 0.15f, pitch * 0.15f); // the same scale Entity.setAngles uses
			return true;
		} catch (Throwable t) {
			return false;
		}
	}

	/**
	 * EntityRenderer.orientCamera, first thing: while freelooking, the camera
	 * is set up as if the player faced where the freelook camera points.
	 * Returns what {@link #freelookEnd} needs to put the player back.
	 */
	public static float[] freelookBegin(Entity e) {
		try {
			ExtraMods.Freelook f = mods().freelook;
			if (e == null || !f.looking() || e != Minecraft.getMinecraft().thePlayer) {
				return null;
			}
			float[] saved = { e.rotationYaw, e.rotationPitch, e.prevRotationYaw, e.prevRotationPitch };
			e.rotationYaw = e.prevRotationYaw = f.yaw();
			e.rotationPitch = e.prevRotationPitch = f.pitch();
			return saved;
		} catch (Throwable t) {
			return null;
		}
	}

	public static void freelookEnd(Entity e, float[] saved) {
		if (saved != null && e != null) {
			e.rotationYaw = saved[0];
			e.rotationPitch = saved[1];
			e.prevRotationYaw = saved[2];
			e.prevRotationPitch = saved[3];
		}
	}
}
