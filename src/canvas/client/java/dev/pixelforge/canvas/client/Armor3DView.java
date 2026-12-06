package dev.pixelforge.canvas.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pixelforge.common.Oekaki;
import dev.pixelforge.core.Armor3D;
import dev.pixelforge.core.ArmorSlot;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/**
 * 防具の3D表示。Armor3D（ソフトウェア描画）の結果を DynamicTexture に上げて GUI に貼る。
 * 視点・絵・マネキンが変わった時だけ描き直す（カーソルの強調だけなら合成し直すだけ）。画面を閉じるときは {@link #close} で解放する。
 */
final class Armor3DView {
	private static final Identifier ID = Oekaki.id("dynamic/canvas_armor3d");
	private static final int HOVER_EDGE = 0xFFFF5A96;

	private Armor3D engine;
	private ArmorSlot slot;
	private int n;
	private DynamicTexture tex;
	private int[] out, pick, shown;
	private int lastHash, lastHover = -2;
	private double lastYaw, lastPitch, lastZoom;
	private boolean lastBody, lastApart, dirty = true;

	/** 状態が変わっていれば描き直してテクスチャを更新する。hover = カーソル下のテクセル番号（無ければ -1）。 */
	void sync(ArmorSlot s, int size, int[] texels, double yaw, double pitch, double zoom, boolean body, boolean apart, int hover) {
		int want = Math.max(32, Math.min(384, size));
		if (engine == null || s != slot || apart != lastApart) { engine = new Armor3D(s, apart); slot = s; lastApart = apart; dirty = true; }   // 切替で作り直す
		if (tex == null || want != n) { allocate(want); dirty = true; }
		if (tex == null) return;
		int h = Arrays.hashCode(texels);
		if (h != lastHash || yaw != lastYaw || pitch != lastPitch || zoom != lastZoom || body != lastBody) dirty = true;
		boolean recompose = dirty || hover != lastHover;
		if (dirty) {
			engine.setView(yaw, pitch, zoom);
			engine.render(texels, n, n, out, pick, body);
			lastHash = h; lastYaw = yaw; lastPitch = pitch; lastZoom = zoom; lastBody = body;
			dirty = false;
		}
		if (!recompose) return;
		lastHover = hover;
		System.arraycopy(out, 0, shown, 0, out.length);
		if (hover >= 0) highlight(hover);
		NativeImage img = tex.getPixels();
		if (img == null) return;
		for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) img.setPixel(x, y, shown[y * n + x]);
		tex.upload();
	}

	/** カーソル下のテクセルを枠で強調（縁をピンク、中を少し明るく）。 */
	private void highlight(int texel) {
		for (int y = 0; y < n; y++) {
			for (int x = 0; x < n; x++) {
				int i = y * n + x;
				if (pick[i] != texel) continue;
				boolean edge = x == 0 || y == 0 || x == n - 1 || y == n - 1
					|| pick[i - 1] != texel || pick[i + 1] != texel || pick[i - n] != texel || pick[i + n] != texel;
				if (edge) { shown[i] = HOVER_EDGE; continue; }
				int c = out[i];
				int r = Math.min(255, ((c >> 16) & 255) + 60), g = Math.min(255, ((c >> 8) & 255) + 60), b = Math.min(255, (c & 255) + 60);
				shown[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
			}
		}
	}

	private void allocate(int size) {
		close();
		n = size;
		out = new int[n * n];
		pick = new int[n * n];
		shown = new int[n * n];
		Arrays.fill(pick, -1);
		NativeImage img = null;
		try {
			img = new NativeImage(n, n, true);
			DynamicTexture t = new DynamicTexture(() -> "oekaki canvas armor3d", img);
			img = null;   // 以後は DynamicTexture が持つ
			Minecraft.getInstance().getTextureManager().register(ID, t);
			tex = t;
		} catch (RuntimeException e) {
			if (img != null) img.close();
			tex = null;
		}
		lastHover = -2;
	}

	void invalidate() { dirty = true; }

	void draw(GuiGraphicsExtractor g, int x, int y, int size) {
		if (tex == null) return;
		g.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, 0F, 0F, size, size, n, n, n, n);
	}

	/** 画面上の位置（領域の左上 x,y と大きさ size）にあるテクセル番号 y*128+x、無ければ -1。 */
	int pickAt(double mx, double my, int x, int y, int size) {
		if (pick == null || n == 0 || mx < x || my < y || mx >= x + size || my >= y + size) return -1;
		int px = (int) ((mx - x) * n / size), py = (int) ((my - y) * n / size);
		if (px < 0 || py < 0 || px >= n || py >= n) return -1;
		return pick[py * n + px];
	}

	/** DynamicTexture を解放する（画面を閉じるとき・作り直すとき）。 */
	void close() {
		if (tex != null) {
			try { Minecraft.getInstance().getTextureManager().release(ID); } catch (RuntimeException ignored) { }
			tex = null;
		}
	}
}
