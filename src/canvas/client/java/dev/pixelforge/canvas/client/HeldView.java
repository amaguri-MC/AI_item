package dev.pixelforge.canvas.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pixelforge.common.Oekaki;
import dev.pixelforge.core.HeldPose;
import dev.pixelforge.core.HeldPreview;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** 「手に持った時」の小さなプレビュー。HeldPreview（MC 非依存）の結果を DynamicTexture に上げる。絵・持ち方・背景が変わった時だけ描き直す。 */
final class HeldView {
	private static final Identifier ID = Oekaki.id("dynamic/canvas_held");

	private DynamicTexture tex;
	private int w, h;
	private int[] out;
	private int lastHash, lastBg = -1;
	private HeldPose lastPose;

	/** bg は ARGB（0 = 透明）。 */
	void sync(int[] item, HeldPose pose, int bg, int width, int height) {
		if (tex == null || width != w || height != h) allocate(width, height);
		if (tex == null) return;
		int hash = Arrays.hashCode(item);
		if (hash == lastHash && bg == lastBg && pose.equals(lastPose)) return;
		lastHash = hash; lastBg = bg; lastPose = pose;
		HeldPreview.render(item, pose, w, h, bg, out);
		NativeImage img = tex.getPixels();
		if (img == null) return;
		for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setPixel(x, y, out[y * w + x]);
		tex.upload();
	}

	private void allocate(int width, int height) {
		close();
		w = width;
		h = height;
		out = new int[w * h];
		lastPose = null;
		NativeImage img = null;
		try {
			img = new NativeImage(w, h, true);
			DynamicTexture t = new DynamicTexture(() -> "oekaki canvas held", img);
			img = null;   // 以後は DynamicTexture が持つ
			Minecraft.getInstance().getTextureManager().register(ID, t);
			tex = t;
		} catch (RuntimeException e) {
			if (img != null) img.close();
			tex = null;
		}
	}

	void draw(GuiGraphicsExtractor g, int x, int y) {
		if (tex == null) return;
		g.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, 0F, 0F, w, h, w, h, w, h);
	}

	/** DynamicTexture を解放する（画面を閉じるとき）。 */
	void close() {
		if (tex != null) {
			try { Minecraft.getInstance().getTextureManager().release(ID); } catch (RuntimeException ignored) { }
			tex = null;
		}
	}
}
