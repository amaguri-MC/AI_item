package dev.pixelforge.canvas.client;

import dev.pixelforge.common.OekakiPayloads;
import dev.pixelforge.core.Palette;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * お絵かき画面。32x32 の格子を中央に大きく、左に道具、右にパレット・等倍プレビュー・名前ヒント・完成ボタン。
 * 文字と細い罫線が中心（カードを並べない）。描きかけは {@link CanvasDraft#CURRENT} に残る。
 */
final class CanvasScreen extends Screen {
	static final int TOOL_PEN = 0, TOOL_ERASER = 1, TOOL_FILL = 2, TOOL_PICKER = 3, TOOL_LINE = 4;
	private static final String[] TOOL_KEYS = {"pen", "eraser", "fill", "picker", "line"};
	private static final String[] TOOL_SHORTCUT = {"P", "E", "F", "I", "L"};
	private static final int[] TOOL_KEYCODE = {80, 69, 70, 73, 76};   // GLFW のキー番号 = 英大文字の ASCII
	private static final int KEY_Z = 90, KEY_Y = 89;

	// 明るくポップな配色
	private static final int BG = 0xFFFFF8E1, BG_DOT = 0xFFFFECBE, INK = 0xFF3C2846, MUTED = 0xFF8C6EA0, FAINT = 0xFFC8B4C8;
	private static final int PINK = 0xFFFF5A96, PINK_DARK = 0xFFBE3C64, BLUE = 0xFF288CFF, YELLOW = 0xFFFFE278, RULE = 0xFFDCC8AA;
	private static final int CHECK_A = 0xFFFFFFFF, CHECK_B = 0xFFEEEEEE;

	private int allowedMask;
	private boolean creative;
	private final CanvasDraft draft = CanvasDraft.CURRENT;
	private EditBox hintBox;

	// 操作中の状態
	private int dragButton = -1;            // 0=左 1=右 -1=なし
	private int lastX, lastY;               // 直前のセル（ペンの補間・直線の終点）
	private int lineX, lineY;               // 直線の始点
	private boolean lineActive;

	private String msg = "";
	private long msgUntil;

	// レイアウト（フレームごとに計算）
	private int cs, cx, cy, S;
	private int lx, lw, rx, rw, sw, rowH;
	private int toolY, editY, palY, prevY, hintY, btnY, btnH;

	CanvasScreen(int allowedMask, boolean creative) {
		super(Component.translatable("oekaki.canvas.title"));
		this.allowedMask = allowedMask;
		this.creative = creative;
		ensureColorAllowed();
	}

	void update(int allowedMask, boolean creative) {
		this.allowedMask = allowedMask;
		this.creative = creative;
		ensureColorAllowed();
	}

	private boolean allowed(int c) { return c >= 0 && c < 16 && (allowedMask & (1 << c)) != 0; }

	private void ensureColorAllowed() {
		if (allowed(draft.color)) return;
		for (int i = 0; i < 16; i++) if (allowed(i)) { draft.color = i; return; }
	}

	private static String t(String key) { return Component.translatable(key).getString(); }

	// ------------------------------------------------------------------ 初期化

	@Override
	protected void init() {
		hintBox = new EditBox(font, 0, 0, 100, 12, Component.translatable("oekaki.canvas.hint"));
		hintBox.setBordered(false);
		hintBox.setMaxLength(CanvasDraft.HINT_MAX);
		hintBox.setValue(draft.hint);
		hintBox.setTextColor(INK);
		hintBox.setHint(Component.translatable("oekaki.canvas.hint.empty"));
		hintBox.setResponder(v -> draft.hint = v);
		addWidget(hintBox);
	}

	@Override
	public boolean isPauseScreen() { return false; }

	@Override
	public void removed() {
		if (dragButton >= 0) { draft.endStroke(); dragButton = -1; lineActive = false; }
	}

	private void click() {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
	}

	private void say(String s) { msg = s; msgUntil = System.currentTimeMillis() + 4000; }

	// ------------------------------------------------------------------ レイアウト

	private boolean showKeys;

	private void layout() {
		Font f = font;
		boolean small = height < 250;
		int topH = 20, botH = 16;
		int availH = height - topH - botH - 4;
		sw = small ? 12 : 16;
		rowH = small ? 12 : 15;
		// 左列: 文字幅から計算。狭ければショートカット表記を省く
		int maxLabel = 0, maxKey = 0;
		for (String k : TOOL_KEYS) maxLabel = Math.max(maxLabel, f.width(t("oekaki.canvas.tool." + k)));
		for (String k : new String[] {"undo", "redo", "clear", "flip"}) maxLabel = Math.max(maxLabel, f.width(t("oekaki.canvas." + k)));
		maxKey = f.width("Ctrl+Z");
		int lwShort = maxLabel + 14, lwFull = maxLabel + maxKey + 20;
		// 右列: 見出し・注記の文字幅から計算
		int need = sw * 4 + 6 + 2;
		for (String k : new String[] {"colors", "preview", "hint", "submit", "submit.empty"})
			need = Math.max(need, f.width(t("oekaki.canvas." + k)) + (k.startsWith("submit") ? 16 : 0));
		if (!creative) need = Math.max(need, f.width(t("oekaki.canvas.paper")));
		need = Math.max(need, f.width(t("oekaki.canvas.hint")) + f.width("32/32") + 6);
		rw = need + 2;
		int margin = 6, gap = 8;
		showKeys = true;
		lw = lwFull;
		int maxByW = (width - lw - rw - gap * 2 - margin * 2) / 32;
		if (maxByW < Math.min(availH / 32, 10)) {   // 狭いのでショートカット表記を省く
			showKeys = false;
			lw = lwShort;
			maxByW = (width - lw - rw - gap * 2 - margin * 2) / 32;
		}
		cs = Math.max(2, Math.min(Math.min(availH / 32, maxByW), 16));
		S = cs * 32;
		int free = width - lw - rw - gap * 2 - S;
		cx = lw + gap + Math.max(margin, free / 2);
		if (cx + S + gap + rw > width) cx = Math.max(lw + gap, width - rw - gap - S);
		cy = topH + Math.max(0, (availH - S) / 2) + 2;
		lx = Math.max(2, cx - gap - lw);
		rx = cx + S + gap;
		toolY = Math.max(topH + 4, cy);
		editY = toolY + 11 + 5 * rowH + 8;
		// 右列は右上のトースト（レシピ解禁など）を避けて少し下から始める
		palY = Math.max(toolY, 36);
		prevY = palY + 11 + 4 * (sw + 2) + 4;
		hintY = prevY + 11 + 34;
		btnH = small ? 16 : 20;
		btnY = hintY + 11 + 16;
	}

	// ------------------------------------------------------------------ 描画

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
		layout();
		Font f = font;
		g.fill(0, 0, width, height, BG);
		for (int y = 6; y < height; y += 24) for (int x = (y / 24 % 2) * 12 + 6; x < width; x += 24) g.fill(x, y, x + 2, y + 2, BG_DOT);

		// 上部: タイトルと罫線
		g.pose().pushMatrix();
		g.pose().translate(10, 4);
		g.pose().scale(1.5F, 1.5F);
		g.text(f, t("oekaki.canvas.title"), 0, 0, PINK, false);
		g.pose().popMatrix();
		g.text(f, t("oekaki.canvas.subtitle"), 10 + (int) (f.width(t("oekaki.canvas.title")) * 1.5F) + 8, 9, INK, false);
		g.fill(8, 19, width - 8, 20, INK);

		drawCanvas(g, mx, my);
		drawTools(g, f, mx, my);
		drawPalette(g, f, mx, my);
		drawRight(g, f, mx, my, partial);
		drawFooter(g, f);
		StatusHud.draw(g, f, width);
	}

	private void drawCanvas(GuiGraphicsExtractor g, int mx, int my) {
		// 市松模様（透明）
		g.fill(cx, cy, cx + S, cy + S, CHECK_A);
		for (int y = 0; y < 32; y++)
			for (int x = (y & 1); x < 32; x += 2) g.fill(cx + x * cs, cy + y * cs, cx + x * cs + cs, cy + y * cs + cs, CHECK_B);
		// 絵
		for (int y = 0; y < 32; y++) {
			int x = 0;
			while (x < 32) {
				int c = draft.get(x, y);
				if (c < 0) { x++; continue; }
				int x2 = x + 1;
				while (x2 < 32 && draft.get(x2, y) == c) x2++;
				g.fill(cx + x * cs, cy + y * cs, cx + x2 * cs, cy + y * cs + cs, 0xFF000000 | Palette.RGB[c]);
				x = x2;
			}
		}
		// 直線のプレビュー
		if (lineActive) {
			int ex = clampCell(cellX(lastMouseX)), ey = clampCell(cellY(lastMouseY));
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			for (int[] p : CanvasDraft.linePoints(lineX, lineY, ex, ey)) {
				int px = cx + p[0] * cs, py = cy + p[1] * cs;
				g.fill(px, py, px + cs, py + cs, erase ? 0xAAFFFFFF : 0xFF000000 | Palette.RGB[draft.color]);
				if (erase) g.fill(px + 1, py + 1, px + cs - 1, py + cs - 1, 0x88FF5A96);
			}
		}
		// 格子線（細く。8マスごとに少し濃く）
		if (cs >= 4) {
			for (int i = 0; i <= 32; i++) {
				int col = i % 8 == 0 ? 0x66786490 : 0x22000000;
				g.fill(cx + i * cs, cy, cx + i * cs + 1, cy + S, col);
				g.fill(cx, cy + i * cs, cx + S, cy + i * cs + 1, col);
			}
		}
		// 外枠
		g.fill(cx - 2, cy - 2, cx + S + 2, cy, INK);
		g.fill(cx - 2, cy + S, cx + S + 2, cy + S + 2, INK);
		g.fill(cx - 2, cy, cx, cy + S, INK);
		g.fill(cx + S, cy, cx + S + 2, cy + S, INK);
		// ホバー中のセル
		int hx = cellX(mx), hy = cellY(my);
		if (CanvasDraft.inside(hx, hy) && !lineActive) {
			int px = cx + hx * cs, py = cy + hy * cs;
			int col = 0xFFFF5A96;
			g.fill(px, py, px + cs, py + 1, col);
			g.fill(px, py + cs - 1, px + cs, py + cs, col);
			g.fill(px, py, px + 1, py + cs, col);
			g.fill(px + cs - 1, py, px + cs, py + cs, col);
		}
	}

	private int lastMouseX, lastMouseY;

	private int cellX(double mx) { return (int) Math.floor((mx - cx) / cs); }
	private int cellY(double my) { return (int) Math.floor((my - cy) / cs); }
	private static int clampCell(int v) { return Math.max(0, Math.min(31, v)); }

	private void section(GuiGraphicsExtractor g, Font f, String label, int x, int y) {
		g.text(f, label, x, y, MUTED, false);
	}

	private void drawTools(GuiGraphicsExtractor g, Font f, int mx, int my) {
		section(g, f, t("oekaki.canvas.tools"), lx, toolY);
		for (int i = 0; i < 5; i++) {
			int y = toolY + 11 + i * rowH;
			boolean sel = draft.tool == i, hover = inRow(mx, my, y);
			row(g, f, y, t("oekaki.canvas.tool." + TOOL_KEYS[i]), showKeys ? TOOL_SHORTCUT[i] : "", sel, hover, true);
		}
		section(g, f, t("oekaki.canvas.edit"), lx, editY);
		String[] names = {"undo", "redo", "clear", "flip"};
		String[] keys = {"Ctrl+Z", "Ctrl+Y", "", ""};
		for (int i = 0; i < 4; i++) {
			int y = editY + 11 + i * rowH;
			boolean on = switch (i) { case 0 -> draft.canUndo(); case 1 -> draft.canRedo(); default -> true; };
			row(g, f, y, t("oekaki.canvas." + names[i]), showKeys ? keys[i] : "", false, on && inRow(mx, my, y), on);
		}
	}

	private boolean inRow(int mx, int my, int y) { return mx >= lx && mx < lx + lw && my >= y && my < y + rowH; }

	private void row(GuiGraphicsExtractor g, Font f, int y, String label, String key, boolean sel, boolean hover, boolean enabled) {
		if (sel) g.fill(lx, y, lx + lw, y + rowH - 1, YELLOW);
		else if (hover) g.fill(lx, y, lx + lw, y + rowH - 1, 0xFFFFF0C8);
		g.fill(lx, y, lx + (sel ? 3 : 2), y + rowH - 1, sel ? PINK : RULE);
		g.fill(lx, y + rowH - 1, lx + lw, y + rowH, RULE);
		int ty = y + (rowH - f.lineHeight) / 2;
		g.text(f, label, lx + 7, ty, enabled ? INK : FAINT, false);
		if (!key.isEmpty()) g.text(f, key, lx + lw - 3 - f.width(key), ty, enabled ? MUTED : FAINT, false);
	}

	private void drawPalette(GuiGraphicsExtractor g, Font f, int mx, int my) {
		section(g, f, t("oekaki.canvas.colors"), rx, palY);
		for (int i = 0; i < 16; i++) {
			int x = rx + (i % 4) * (sw + 2), y = palY + 11 + (i / 4) * (sw + 2);
			int rgb = Palette.RGB[i];
			boolean ok = allowed(i);
			if (ok) {
				g.fill(x, y, x + sw, y + sw, 0xFF000000 | rgb);
			} else {
				g.fill(x, y, x + sw, y + sw, 0xFF000000 | dim(rgb));      // 使えない色は暗く＋鍵
				drawLock(g, x, y);
			}
			if (ok && draft.color == i) {
				g.fill(x - 2, y - 2, x + sw + 2, y - 1, PINK);
				g.fill(x - 2, y + sw + 1, x + sw + 2, y + sw + 2, PINK);
				g.fill(x - 2, y - 2, x - 1, y + sw + 2, PINK);
				g.fill(x + sw + 1, y - 2, x + sw + 2, y + sw + 2, PINK);
			}
			if (mx >= x && mx < x + sw && my >= y && my < y + sw) {
				String name = t("oekaki.canvas.color." + Palette.NAMES[i]);
				String tip = ok ? name : name + "：" + t("oekaki.canvas.locked");
				int tx = Math.max(4, Math.min(mx, width - f.width(tip) - 24));   // 画面端で切れないよう内側に寄せる
				int ty = Math.max(4, Math.min(my, height - 24));
				g.setTooltipForNextFrame(f, Component.literal(tip), tx, ty);
			}
		}
	}

	private static int dim(int rgb) {
		// 本来の色を少し暗くくすませる（何色か分かるように）。グレーへ30%寄せて 60% の明るさ
		int r = ((rgb >> 16) & 0xFF), gg = ((rgb >> 8) & 0xFF), b = (rgb & 0xFF);
		int gray = (r + gg + b) / 3;
		r = (r * 7 + gray * 3) / 10 * 6 / 10;
		gg = (gg * 7 + gray * 3) / 10 * 6 / 10;
		b = (b * 7 + gray * 3) / 10 * 6 / 10;
		return (r << 16) | (gg << 8) | b;
	}

	private void drawLock(GuiGraphicsExtractor g, int x, int y) {
		int u = Math.max(1, sw / 8);
		int bw = 5 * u, bh = 3 * u + (u > 1 ? 1 : 0);
		int bx = x + (sw - bw) / 2, by = y + sw / 2 - u / 2;
		int col = 0xFFD8D8D8;
		g.fill(bx, by, bx + bw, by + bh, col);                         // 本体
		g.fill(bx + u, by - 2 * u, bx + 2 * u, by, col);               // つる
		g.fill(bx + bw - 2 * u, by - 2 * u, bx + bw - u, by, col);
		g.fill(bx + u, by - 2 * u, bx + bw - u, by - 2 * u + Math.max(1, u), col);
		g.fill(bx + bw / 2, by + u, bx + bw / 2 + Math.max(1, u / 2 + 1), by + bh - 1, 0xFF505050);   // 鍵穴
	}

	private void drawRight(GuiGraphicsExtractor g, Font f, int mx, int my, float partial) {
		// 等倍プレビュー（絵の1マス = GUI の1pxなので 32x32）
		section(g, f, t("oekaki.canvas.preview"), rx, prevY);
		int px = rx, py = prevY + 11;
		g.fill(px - 1, py - 1, px + 33, py + 33, RULE);
		g.fill(px, py, px + 32, py + 32, CHECK_B);
		for (int y = 0; y < 32; y++) {
			int x = 0;
			while (x < 32) {
				int c = draft.get(x, y);
				if (c < 0) { x++; continue; }
				int x2 = x + 1;
				while (x2 < 32 && draft.get(x2, y) == c) x2++;
				g.fill(px + x, py + y, px + x2, py + y + 1, 0xFF000000 | Palette.RGB[c]);
				x = x2;
			}
		}

		// 名前ヒント（細い下線だけ）
		section(g, f, t("oekaki.canvas.hint"), rx, hintY);
		int ey = hintY + 11;
		hintBox.setX(rx + 2);
		hintBox.setY(ey + 2);
		hintBox.setWidth(rw - 4);
		hintBox.setHeight(10);
		hintBox.extractRenderState(g, mx, my, partial);
		g.fill(rx, ey + 13, rx + rw, ey + 14, hintBox.isFocused() ? PINK : INK);
		String cnt = draft.hint.length() + "/" + CanvasDraft.HINT_MAX;
		g.text(f, cnt, rx + rw - f.width(cnt), hintY, FAINT, false);

		// 完成！ボタン
		boolean can = !draft.isEmpty();
		boolean hover = can && mx >= rx && mx < rx + rw && my >= btnY && my < btnY + btnH;
		int body = can ? (hover ? 0xFFFF78AA : PINK) : 0xFFD8C8D0;
		int dark = can ? PINK_DARK : 0xFFB8A8B0;
		int lift = hover ? 1 : 0;
		g.fill(rx, btnY + 3, rx + rw, btnY + btnH, dark);
		g.fill(rx, btnY - lift, rx + rw, btnY + btnH - 3 - lift, body);
		String label = t(can ? "oekaki.canvas.submit" : "oekaki.canvas.submit.empty");
		g.text(f, label, rx + (rw - f.width(label)) / 2, btnY + (btnH - 3 - f.lineHeight) / 2 - lift + 1, can ? 0xFFFFFFFF : 0xFF8A7A84, false);
		if (!creative) g.text(f, t("oekaki.canvas.paper"), rx, btnY + btnH + 4, MUTED, false);
	}

	private void drawFooter(GuiGraphicsExtractor g, Font f) {
		g.fill(8, height - 15, width - 8, height - 14, INK);
		boolean show = System.currentTimeMillis() < msgUntil && !msg.isEmpty();
		g.text(f, show ? msg : t("oekaki.canvas.help"), 10, height - 11, show ? 0xFFD02840 : INK, false);
	}

	// ------------------------------------------------------------------ 入力

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
		layout();
		double mx = e.x(), my = e.y();
		int b = e.button();
		lastMouseX = (int) mx;
		lastMouseY = (int) my;
		if (b == 0 || b == 1) {
			// キャンバス
			int x = cellX(mx), y = cellY(my);
			if (CanvasDraft.inside(x, y)) {
				unfocusHint();
				onCanvasPress(x, y, b);
				return true;
			}
		}
		if (b == 0) {
			for (int i = 0; i < 5; i++)
				if (inRow((int) mx, (int) my, toolY + 11 + i * rowH)) { selectTool(i); return true; }
			for (int i = 0; i < 4; i++) {
				if (!inRow((int) mx, (int) my, editY + 11 + i * rowH)) continue;
				click();
				switch (i) {
					case 0 -> draft.undo();
					case 1 -> draft.redo();
					case 2 -> draft.apply(draft::clear);
					default -> draft.apply(draft::flipHorizontal);
				}
				return true;
			}
			for (int i = 0; i < 16; i++) {
				int x = rx + (i % 4) * (sw + 2), y = palY + 11 + (i / 4) * (sw + 2);
				if (mx >= x && mx < x + sw && my >= y && my < y + sw) {
					if (allowed(i)) { draft.color = i; click(); if (draft.tool == TOOL_ERASER || draft.tool == TOOL_PICKER) draft.tool = TOOL_PEN; }
					else say(t("oekaki.canvas.color." + Palette.NAMES[i]) + "：" + t("oekaki.canvas.locked"));   // 使えない色は選べない
					return true;
				}
			}
			if (mx >= rx && mx < rx + rw && my >= btnY && my < btnY + btnH) {
				if (!draft.isEmpty()) submit();
				return true;
			}
		}
		return super.mouseClicked(e, dbl);   // 名前ヒント欄など
	}

	private void unfocusHint() { if (hintBox != null) hintBox.setFocused(false); clearFocus(); }

	private void selectTool(int i) {
		click();
		draft.tool = i;
	}

	private void onCanvasPress(int x, int y, int button) {
		dragButton = button;
		lastX = x;
		lastY = y;
		int tool = draft.tool;
		boolean erase = button == 1 || tool == TOOL_ERASER;
		switch (tool) {
			case TOOL_PICKER -> {
				dragButton = -1;
				if (button == 1) return;
				int c = draft.get(x, y);
				if (c < 0) return;
				if (!allowed(c)) { say(t("oekaki.canvas.color." + Palette.NAMES[c]) + "：" + t("oekaki.canvas.locked")); return; }
				draft.color = c;
				draft.tool = TOOL_PEN;
				click();
			}
			case TOOL_FILL -> {
				dragButton = -1;
				int v = button == 1 ? -1 : draft.color;
				draft.apply(() -> draft.fill(x, y, v));
			}
			case TOOL_LINE -> {
				draft.beginStroke();
				lineX = x;
				lineY = y;
				lineActive = true;
			}
			default -> {   // ペン・消しゴム
				draft.beginStroke();
				draft.set(x, y, erase ? -1 : draft.color);
			}
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		layout();
		lastMouseX = (int) e.x();
		lastMouseY = (int) e.y();
		if (dragButton >= 0 && !lineActive && (draft.tool == TOOL_PEN || draft.tool == TOOL_ERASER)) {
			int x = cellX(e.x()), y = cellY(e.y());
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			draft.line(lastX, lastY, x, y, erase ? -1 : draft.color);   // 速く動かしても途切れない
			lastX = x;
			lastY = y;
			return true;
		}
		if (lineActive) return true;
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		layout();
		if (lineActive) {
			int x = clampCell(cellX(e.x())), y = clampCell(cellY(e.y()));
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			draft.line(lineX, lineY, x, y, erase ? -1 : draft.color);
			draft.endStroke();
			lineActive = false;
			dragButton = -1;
			return true;
		}
		if (dragButton >= 0) {
			draft.endStroke();
			dragButton = -1;
			return true;
		}
		return super.mouseReleased(e);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (hintBox != null && hintBox.isFocused()) return super.keyPressed(e);   // 文字入力中は道具のキーを奪わない
		int k = e.key();
		if (e.hasControlDown() && (k == KEY_Z || k == KEY_Y)) {
			if (k == KEY_Y || e.hasShiftDown()) draft.redo(); else draft.undo();
			return true;
		}
		if (!e.hasControlDown() && !e.hasAltDown()) {
			for (int i = 0; i < 5; i++) if (k == TOOL_KEYCODE[i]) { selectTool(i); return true; }
		}
		return super.keyPressed(e);
	}

	// ------------------------------------------------------------------ 送信

	private void submit() {
		if (draft.isEmpty()) { say(t("oekaki.canvas.error.empty")); return; }
		// 送信前にもう一度、使えない色が混ざっていないか確かめる
		List<Integer> bad = draft.disallowedColors(allowedMask);
		if (!bad.isEmpty()) {
			List<String> names = new ArrayList<>();
			for (int c : bad) names.add(t("oekaki.canvas.color." + Palette.NAMES[c]));
			say(Component.translatable("oekaki.canvas.error.locked", String.join("・", names)).getString());
			return;
		}
		click();
		draft.hint = draft.hint.length() > CanvasDraft.HINT_MAX ? draft.hint.substring(0, CanvasDraft.HINT_MAX) : draft.hint;
		String hint = draft.hint.strip();
		byte[] pixels = draft.takeForSubmit();   // 描きかけは消える（鑑定に失敗したら戻る）
		ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(pixels, hint));
		StatusHud.set(StatusHud.JUDGING, t("oekaki.canvas.judging"));
		Minecraft.getInstance().gui.setScreen(null);
	}
}
