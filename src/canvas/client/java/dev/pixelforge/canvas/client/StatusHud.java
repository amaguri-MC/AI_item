package dev.pixelforge.canvas.client;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** 鑑定の状況を画面上部中央に短く出す HUD（画面が閉じていても出る）。完成/失敗は数秒で消える。 */
final class StatusHud implements HudElement {
	static final int JUDGING = 0, DONE = 1, FAILED = 2;
	private static final long SHOW_MS = 4000, FADE_MS = 500, JUDGING_MAX_MS = 90_000;

	private static int state = -1;
	private static String text = "";
	private static long since;

	static void set(int newState, String newText) {
		state = newState;
		text = newText == null ? "" : newText;
		since = System.currentTimeMillis();
	}

	static void clear() { state = -1; text = ""; }

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, DeltaTracker delta) {
		draw(g, Minecraft.getInstance().font, g.guiWidth());
	}

	/** HUD からも、キャンバス画面（不透明な背景で HUD が隠れるため）からも呼ぶ。 */
	static void draw(GuiGraphicsExtractor g, Font font, int screenW) {
		if (state < 0) return;
		long age = System.currentTimeMillis() - since;
		boolean judging = state == JUDGING;
		long life = judging ? JUDGING_MAX_MS : SHOW_MS;
		if (age > life) { clear(); return; }
		float alpha = judging || age < life - FADE_MS ? 1F : Math.max(0F, (life - age) / (float) FADE_MS);
		int a = Math.round(255 * alpha);
		if (a < 8) return;

		int accent = judging ? 0x288CFF : state == DONE ? 0x1FAE5E : 0xE03A3A;
		String body = text.isEmpty() ? (judging ? Component.translatable("oekaki.canvas.judging").getString() : "") : text;
		String dots = "";
		if (judging) {
			body = body.replaceAll("[.。…・\\s]+$", "");
			dots = ".".repeat((int) ((System.currentTimeMillis() / 350) % 4));
		}
		int dotsW = judging ? font.width("...") : 0;          // 点が増えても位置が動かない
		int tw = font.width(body) + dotsW;
		int pad = 8, h = 15;
		int x0 = (screenW - tw) / 2 - pad, x1 = x0 + tw + pad * 2, y0 = 4;
		g.fill(x0, y0, x1, y0 + h, argb(0xE0, 0xFFF8E1));
		g.fill(x0, y0, x1, y0 + 1, argb(a, accent));            // 細い罫線（上下）
		g.fill(x0, y0 + h - 1, x1, y0 + h, argb(a, accent));
		g.fill(x0, y0, x0 + 3, y0 + h, argb(a, accent));        // 左の印
		int ty = y0 + (h - font.lineHeight) / 2 + 1;
		g.text(font, body, x0 + pad, ty, argb(a, darker(accent)), false);
		if (judging) g.text(font, dots, x0 + pad + font.width(body), ty, argb(a, darker(accent)), false);
	}

	private static int argb(int a, int rgb) { return (Math.min(255, a) << 24) | (rgb & 0xFFFFFF); }

	private static int darker(int rgb) {
		int r = ((rgb >> 16) & 0xFF) * 3 / 4, gg = ((rgb >> 8) & 0xFF) * 3 / 4, b = (rgb & 0xFF) * 3 / 4;
		return (r << 16) | (gg << 8) | b;
	}
}
