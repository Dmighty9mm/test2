package net.minecraft.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.util.MathHelper;

/**+
 * This portion of EaglercraftX contains deobfuscated Minecraft 1.8 source code.
 * 
 * Minecraft 1.8.8 bytecode is (c) 2015 Mojang AB. "Do not distribute!"
 * Mod Coder Pack v9.18 deobfuscation configs are (c) Copyright by the MCP Team
 * 
 * EaglercraftX 1.8 patch files (c) 2022-2025 lax1dude, ayunami2000. All Rights Reserved.
 * 
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND
 * ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED
 * WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 * IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 * INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT
 * NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR
 * PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 * WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 * 
 */
public class ScaledResolution {
	private final double scaledWidthD;
	private final double scaledHeightD;
	private int scaledWidth;
	private int scaledHeight;
	private int scaleFactor;

	/**
	 * EAGLER NOTE: This constructor is deprecated! Use
	 * Minecraft.getMinecraft().scaledResolution
	 */
	public ScaledResolution(Minecraft parMinecraft) {
		this.scaledWidth = parMinecraft.displayWidth;
		this.scaledHeight = parMinecraft.displayHeight;
		// PlebClient: with a lowered render resolution the GUI keeps the size it
		// has at full resolution, instead of growing as the canvas shrinks
		double rs = renderScale();
		int full = fullScaleFactor(parMinecraft);
		this.scaleFactor = rs < 1.0 ? Math.max(1, (int) Math.round(full * rs)) : full;

		this.scaledWidthD = (double) this.scaledWidth / (double) this.scaleFactor;
		this.scaledHeightD = (double) this.scaledHeight / (double) this.scaleFactor;
		this.scaledWidth = MathHelper.ceiling_double_int(this.scaledWidthD);
		this.scaledHeight = MathHelper.ceiling_double_int(this.scaledHeightD);
	}

	private static double renderScale() {
		try {
			double rs = net.lax1dude.eaglercraft.v1_8.internal.PlatformInput.getRenderScale();
			return rs > 0.0 && rs < 1.0 ? rs : 1.0;
		} catch (Throwable t) {
			return 1.0;
		}
	}

	/**
	 * PlebClient: the GUI scale factor the window has at full render
	 * resolution, whatever the resolution setting is right now.
	 */
	public static int fullScaleFactor(Minecraft parMinecraft) {
		double rs = renderScale();
		int w = (int) Math.round(parMinecraft.displayWidth / rs);
		int h = (int) Math.round(parMinecraft.displayHeight / rs);
		int factor = 1;
		boolean flag = parMinecraft.isUnicode();
		int i = parMinecraft.gameSettings.guiScale;
		if (i == 0) {
			i = 1000;
		}

		i = Math.round(i * Math.max((float) (parMinecraft.displayDPI / rs), 0.5f));

		while (factor < i && w / (factor + 1) >= 320 && h / (factor + 1) >= 240) {
			++factor;
		}

		if (flag && factor % 2 != 0 && factor != 1) {
			--factor;
		}
		return factor;
	}

	public int getScaledWidth() {
		return this.scaledWidth;
	}

	public int getScaledHeight() {
		return this.scaledHeight;
	}

	public double getScaledWidth_double() {
		return this.scaledWidthD;
	}

	public double getScaledHeight_double() {
		return this.scaledHeightD;
	}

	public int getScaleFactor() {
		return this.scaleFactor;
	}
}