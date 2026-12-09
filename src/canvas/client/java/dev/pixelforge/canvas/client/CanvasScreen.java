package dev.pixelforge.canvas.client;

import dev.pixelforge.common.OekakiPayloads;
import dev.pixelforge.core.ArmorSkin;
import dev.pixelforge.core.ArmorSlot;
import dev.pixelforge.core.HeldPose;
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
	private EditBox hintBox, hexBox;
	private boolean hexGuard;
	private int dragTarget;                 // 0=なし 1=彩度/明度の四角 2=色相バー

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
	private int modeY, contentY, sq, rc, svX, svY, hueX, hexY, recY;
	private boolean modeToggle;
	// 防具モード: 展開図の面の配置
	private record Place(ArmorSlot.Face face, int sx, int sy, int z) {
		boolean has(double mx, double my) { return mx >= sx && mx < sx + face.w() * z && my >= sy && my < sy + face.h() * z; }
	}
	private List<Place> places = List.of();
	private Place lockP;                    // 操作を始めた面（防具）
	private int slotRowY, tabItemX, tabArmorX, tabPetX, tabW1, tabW2, tabW3;
	private final Armor3DView view3 = new Armor3DView();
	private final HeldView heldView = new HeldView();
	private int tabHeldX, tabHeldW, bgBtnX, bgBtnY;
	private static final int[] BG_COL = {0, 0xFFFFFFFF, 0xFF141414, 0xFF808080, 0xFF3DAA4E, 0xFF3A6FD8};
	private boolean rotating;
	private int vx, vy, V, ctlY;
	private final int[] ctlX = new int[5], ctlW = new int[5];   // 0=3D 1=展開図 2=正面に戻す 3=マネキン 4=パーツを離す/くっつける
	private int heldHs = 48;               // 手のプレビューの高さ（幅は右列いっぱい = rw）
	private boolean heldCompact;           // 調整ボタンを詰めて並べる（狭い画面）
	private int aw, ah;                    // 防具の展開図を置く領域の大きさ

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

	/** 染料モードの色は、使える染料色に限る。サバイバルでは自由な色モードを使えない。 */
	private void ensureColorAllowed() {
		if (!creative) draft.freeMode = false;
		if (draft.freeMode) return;
		int di = CanvasDraft.dyeIndexOf(draft.color);
		if (di >= 0 && allowed(di)) return;
		int near = CanvasDraft.nearestDye(draft.color);
		if (di < 0 && allowed(near)) { draft.setColor(CanvasDraft.dyeArgb(near)); return; }
		for (int i = 0; i < 16; i++) if (allowed(i)) { draft.setColor(CanvasDraft.dyeArgb(i)); return; }
	}

	private void setFreeMode(boolean free) {
		if (!creative) free = false;
		draft.freeMode = free;
		ensureColorAllowed();
		syncHex();
	}

	private void syncHex() {
		if (hexBox == null) return;
		hexGuard = true;
		hexBox.setValue(String.format("#%06X", draft.color & 0xFFFFFF));
		hexGuard = false;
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
		hexBox = new EditBox(font, 0, 0, 60, 12, Component.translatable("oekaki.canvas.hex"));
		hexBox.setBordered(false);
		hexBox.setMaxLength(7);
		hexBox.setTextColor(INK);
		hexBox.setResponder(v -> {
			if (hexGuard) return;
			String h = v.startsWith("#") ? v.substring(1) : v;
			if (h.length() != 6) return;
			try { draft.setColor(Integer.parseInt(h, 16)); } catch (NumberFormatException ignored) { }
		});
		addWidget(hexBox);
		syncHex();
	}

	@Override
	public boolean isPauseScreen() { return false; }

	@Override
	public void removed() {
		cancelStroke();
		view3.close();   // DynamicTexture を必ず解放
		heldView.close();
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
		if (draft.armorMode) availH -= 13;          // 部位の切替の行ぶん
		sw = small ? 12 : 16;
		rowH = small ? 12 : 15;
		rowH = Math.max(10, Math.min(rowH, (height - 122) / 9));   // 左列（道具・編集・等倍プレビュー）がフッターを越えないよう詰める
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
		int armorLw = draft.armorMode ? armorPreviewWidth(draft.slot()) + 4 : 0;   // 前/後のプレビューが入る幅
		lwFull = Math.max(lwFull, armorLw);
		lwShort = Math.max(lwShort, armorLw);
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
		slotRowY = topH + 3;
		if (draft.armorMode) cy = Math.max(cy, topH + 16);
		// ヘッダーの「アイテム / 防具」切替
		tabW1 = f.width(t("oekaki.canvas.mode.item"));
		tabW2 = f.width(t("oekaki.canvas.mode.armor"));
		tabItemX = 10 + (int) (f.width(t("oekaki.canvas.title")) * 1.5F) + 12;
		tabArmorX = tabItemX + tabW1 + 12;
		tabW3 = f.width(t("oekaki.canvas.mode.pet"));
		tabPetX = tabArmorX + tabW2 + 12;
		aw = S;
		ah = S;
		if (draft.armorMode) {   // 展開図は横長なので、列の間いっぱいに使う
			cy = topH + 16;
			cx = lw + gap + margin;
			aw = Math.max(S, width - cx - gap - rw - margin);
			ah = Math.max(S, height - botH - 4 - cy);
			ctlY = cy + ah - 11;
			ah -= 13;                       // 下に「3D / 展開図」などの操作の行
		}
		lx = Math.max(2, cx - gap - lw);
		rx = cx + aw + gap;
		toolY = topH + 4;
		editY = toolY + 11 + 5 * rowH + 8;
		prevY = editY + 11 + 4 * rowH + 6;          // 等倍プレビューは左列の下
		// 右列は右上のトースト（レシピ解禁など）を避けて少し下から始める
		palY = Math.max(toolY, 36);
		modeToggle = creative;
		modeY = palY;
		contentY = palY + (modeToggle ? 13 : 11);
		sq = Math.min(rw - 12, 4 * (sw + 2));
		rc = Math.max(6, (rw - 7) / 8);
		int dyeH = 4 * (sw + 2);
		int freeH = sq + 3 + 16 + 3 + 2 * (rc + 1);
		int contentH = creative ? Math.max(dyeH, freeH) : dyeH;
		svX = rx;
		svY = contentY;
		hueX = rx + sq + 4;
		hexY = svY + sq + 3;
		recY = hexY + 16 + 3;
		hintY = contentY + contentH + 6;
		btnH = small ? 16 : 20;
		btnY = hintY + 11 + 16;
		if (heldPanel()) {
			// 持ち方パネル: 完成ボタンを先に右列の下端へ固定し、ダミーの枠と調整ボタンはその上の残りに収める
			int noteH = creative ? 0 : 13;
			btnY = height - 16 - noteH - btnH;
			int top = palY + 11, bottom = btnY - 4;
			heldCompact = false;
			int bh = heldButtonsHeight();
			int room = bottom - top - 4 - bh;
			if (room < 40) {   // 足りなければ調整ボタンを詰める（行をまたいで流し込み・行間 10）
				heldCompact = true;
				bh = heldButtonsHeight();
				room = bottom - top - 4 - bh;
			}
			heldHs = Math.max(0, Math.min(rw * 3 / 2, room));   // 縦長が基本。残りが少なければ縮める（0 なら枠を出さない）
		}
		places = draft.armorMode && !draft.view3d ? armorLayout() : List.of();
		if (draft.armorMode) {
			V = Math.min(aw, ah);
			vx = cx + (aw - V) / 2;
			vy = cy;
			String[] labs = ctlLabels();
			int x = cx;
			for (int i = 0; i < 5; i++) { ctlX[i] = x; ctlW[i] = f.width(labs[i]); x += ctlW[i] + (i == 1 ? 16 : 8); }
		}
	}

	// ------------------------------------------------------------------ 防具の展開図

	/** 部位の面を、箱ごとに「上・下 / 右・前・左・後」の十字に並べて画面に置く。面ごとに同じ倍率 z で拡大。 */
	private List<Place> armorLayout() {
		List<ArmorSlot.Face> fs = draft.slot().faces();
		int n = fs.size() / 6;
		final int g = 4, lab = 10, gb = 6;
		int bestZ = 0, bestArr = 0;
		for (int arr = 0; arr < 2; arr++) {
			for (int z = 16; z >= 1; z--) {
				int totalW = 0, totalH = 0;
				for (int b = 0; b < n; b++) {
					int d = fs.get(b * 6 + 2).w(), w = fs.get(b * 6 + 3).w(), h = fs.get(b * 6 + 3).h();
					int bw = (2 * d + 2 * w) * z + 3 * g, bh = lab + d * z + lab + h * z;
					if (arr == 0) { totalW += bw + (b > 0 ? gb : 0); totalH = Math.max(totalH, bh); }
					else { totalH += bh + (b > 0 ? gb : 0); totalW = Math.max(totalW, bw); }
				}
				if ((totalW <= aw && totalH <= ah) || z == 1) {
					if (z > bestZ || (z == bestZ && arr == 1)) { bestZ = z; bestArr = arr; }
					break;
				}
			}
		}
		int z = Math.max(1, bestZ);
		int totalW = 0, totalH = 0;
		int[] bwA = new int[n], bhA = new int[n];
		for (int b = 0; b < n; b++) {
			int d = fs.get(b * 6 + 2).w(), w = fs.get(b * 6 + 3).w(), h = fs.get(b * 6 + 3).h();
			bwA[b] = (2 * d + 2 * w) * z + 3 * g;
			bhA[b] = lab + d * z + lab + h * z;
			if (bestArr == 0) { totalW += bwA[b] + (b > 0 ? gb : 0); totalH = Math.max(totalH, bhA[b]); }
			else { totalH += bhA[b] + (b > 0 ? gb : 0); totalW = Math.max(totalW, bwA[b]); }
		}
		int ox = cx + (aw - totalW) / 2, oy = cy + (ah - totalH) / 2;
		List<Place> out = new ArrayList<>();
		for (int b = 0; b < n; b++) {
			int d = fs.get(b * 6 + 2).w(), w = fs.get(b * 6 + 3).w();
			int r1 = oy + lab, r2 = oy + lab + d * z + lab;
			int xf = ox + d * z + g, xl = ox + (d + w) * z + 2 * g, xb = ox + (2 * d + w) * z + 3 * g;
			out.add(new Place(fs.get(b * 6), xf, r1, z));       // 上（前の上）
			out.add(new Place(fs.get(b * 6 + 1), xb, r1, z));   // 下（後の上）
			out.add(new Place(fs.get(b * 6 + 2), ox, r2, z));   // 右
			out.add(new Place(fs.get(b * 6 + 3), xf, r2, z));   // 前
			out.add(new Place(fs.get(b * 6 + 4), xl, r2, z));   // 左
			out.add(new Place(fs.get(b * 6 + 5), xb, r2, z));   // 後
			if (bestArr == 0) ox += bwA[b] + gb; else oy += bhA[b] + gb;
		}
		return out;
	}

	private Place placeAt(double mx, double my) {
		for (Place p : places) if (p.has(mx, my)) return p;
		return null;
	}

	private int tcx(double mx) {
		if (draft.armorMode) return lockP == null ? 0 : lockP.face().x() + (int) Math.floor((mx - lockP.sx()) / lockP.z());
		return cellX(mx);
	}

	private int tcy(double my) {
		if (draft.armorMode) return lockP == null ? 0 : lockP.face().y() + (int) Math.floor((my - lockP.sy()) / lockP.z());
		return cellY(my);
	}

	private int clampX(int v) {
		if (draft.armorMode && lockP != null) return Math.max(lockP.face().x(), Math.min(lockP.face().x() + lockP.face().w() - 1, v));
		return clampCell(v);
	}

	private int clampY(int v) {
		if (draft.armorMode && lockP != null) return Math.max(lockP.face().y(), Math.min(lockP.face().y() + lockP.face().h() - 1, v));
		return clampCell(v);
	}

	/** 下の操作の行の文字。幅に収まらなければ短い言い方にする。 */
	private String[] ctlLabels() {
		String apart = t(draft.apart ? "oekaki.canvas.view.join" : "oekaki.canvas.view.apart");
		String[] full = {t("oekaki.canvas.view.3d"), t("oekaki.canvas.view.flat"), t("oekaki.canvas.view.reset"), t("oekaki.canvas.view.body"), apart};
		int w = 16 + 24;
		for (String x : full) w += font.width(x);
		if (!draft.view3d || w <= aw) return full;
		return new String[] {full[0], full[1], t("oekaki.canvas.view.reset.short"), full[3],
			t(draft.apart ? "oekaki.canvas.view.join.short" : "oekaki.canvas.view.apart.short")};
	}

	private boolean apartOk() { return draft.slot() != ArmorSlot.HEAD; }

	private boolean is3d() { return draft.armorMode && draft.view3d; }

	private void setView3d(boolean on) {
		if (draft.view3d == on) return;
		cancelStroke();
		draft.view3d = on;
		if (on && draft.tool == TOOL_LINE) draft.tool = TOOL_PEN;   // 直線は3Dでは使えない
		click();
	}

	private void setPetMode() {
		if (draft.petMode) return;
		cancelStroke();
		draft.armorMode = false;
		draft.petMode = true;
		click();
	}

	private void setArmorMode(boolean armor) {
		if (draft.armorMode == armor && !draft.petMode) return;
		cancelStroke();
		draft.petMode = false;
		draft.armorMode = armor;
		if (armor && draft.view3d && draft.tool == TOOL_LINE) draft.tool = TOOL_PEN;
		click();
	}

	private void cancelStroke() {
		if (dragButton >= 0 || lineActive) draft.endStroke();
		dragButton = -1;
		lineActive = false;
		dragTarget = 0;
		lockP = null;
		rotating = false;
	}

	/** 前/後のプレビューに並べる面（頭=頭 / 胴=腕・体・腕 / 脚=脚 x2 / 足=足 x2）。 */
	private static List<ArmorSlot.Face> previewFaces(ArmorSlot slot, String side) {
		String[] parts = switch (slot) {
			case HEAD -> new String[] {"頭"};
			case CHEST -> new String[] {"腕", "体", "腕"};
			case LEGS -> new String[] {"脚", "脚"};
			case FEET -> new String[] {"足", "足"};
		};
		List<ArmorSlot.Face> out = new ArrayList<>();
		for (String part : parts)
			for (ArmorSlot.Face f : slot.faces()) if (f.part().equals(part) && f.side().equals(side)) { out.add(f); break; }
		return out;
	}

	private static int armorPreviewWidth(ArmorSlot slot) {
		int w = 0;
		for (ArmorSlot.Face f : previewFaces(slot, "前")) w += f.w();
		return 2 * w + 4;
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
		boolean am = draft.armorMode;
		boolean pm = draft.petMode;
		g.text(f, t("oekaki.canvas.mode.item"), tabItemX, 9, am || pm ? MUTED : INK, false);
		g.text(f, t("oekaki.canvas.mode.armor"), tabArmorX, 9, am ? INK : MUTED, false);
		g.text(f, t("oekaki.canvas.mode.pet"), tabPetX, 9, pm ? INK : MUTED, false);
		int ux = pm ? tabPetX : am ? tabArmorX : tabItemX, uw = pm ? tabW3 : am ? tabW2 : tabW1;
		g.fill(ux, 17, ux + uw, 19, PINK);
		tabHeldX = tabPetX + tabW3 + 14;
		tabHeldW = f.width(t("oekaki.canvas.held.tab"));
		if (!am && !pm) {   // 「持ち方」（アイテムのみ）
			g.text(f, t("oekaki.canvas.held.tab"), tabHeldX, 9, draft.heldOpen ? INK : MUTED, false);
			if (draft.heldOpen) g.fill(tabHeldX, 17, tabHeldX + tabHeldW, 19, PINK);
		}
		if (width >= 560) g.text(f, t("oekaki.canvas.subtitle"), tabHeldX + tabHeldW + 14, 9, MUTED, false);
		g.fill(8, 19, width - 8, 20, INK);

		drawCanvas(g, mx, my);
		drawTools(g, f, mx, my);
		if (heldPanel()) drawHeldPanel(g, f, mx, my); else drawColors(g, f, mx, my, partial);
		drawPreview(g, f);
		drawRight(g, f, mx, my, partial);
		drawFooter(g, f);
		StatusHud.draw(g, f, width);
	}

	private void drawCanvas(GuiGraphicsExtractor g, int mx, int my) {
		if (draft.armorMode) {
			drawArmorHeader(g, mx, my);
			if (draft.view3d) drawArmor3D(g, mx, my); else drawArmorCanvas(g, mx, my);
		} else drawItemCanvas(g, mx, my);
	}

	/** 部位の切替（頭 / 胴 / 脚 / 足）と、下の「3D / 展開図」「正面に戻す」「マネキン」の行。 */
	private void drawArmorHeader(GuiGraphicsExtractor g, int mx, int my) {
		Font f = font;
		int cw = aw / 4;
		for (int i = 0; i < 4; i++) {
			String lab = ArmorSlot.values()[i].label();
			int x = cx + i * cw + (cw - f.width(lab)) / 2;
			boolean sel = draft.slotIndex == i;
			g.text(f, lab, x, slotRowY, sel ? INK : MUTED, false);
			if (sel) g.fill(x, slotRowY + 10, x + f.width(lab), slotRowY + 11, PINK);
		}
		g.fill(cx, cy - 3, cx + aw, cy - 2, RULE);
		boolean v3 = draft.view3d;
		String[] labs = ctlLabels();
		for (int i = 0; i < 5; i++) {
			if (i >= 2 && !v3) break;
			boolean on = (i == 0 && v3) || (i == 1 && !v3) || (i == 3 && draft.body) || (i == 4 && draft.apart && apartOk());
			boolean en = !(i == 4 && !apartOk());           // 頭では離せない
			boolean hov = en && my >= ctlY - 1 && my < ctlY + 11 && mx >= ctlX[i] && mx < ctlX[i] + ctlW[i];
			int col = !en ? FAINT : on ? INK : hov ? PINK : MUTED;
			g.text(f, labs[i], ctlX[i], ctlY, col, false);
			if (on && i != 4) g.fill(ctlX[i], ctlY + 10, ctlX[i] + ctlW[i], ctlY + 11, PINK);
		}
		g.fill(cx, ctlY - 2, cx + aw, ctlY - 1, RULE);
	}

	/** 3D 表示: 領域いっぱいの正方形に Armor3D の結果を貼る。 */
	private void drawArmor3D(GuiGraphicsExtractor g, int mx, int my) {
		int hover = rotating ? -1 : view3.pickAt(mx, my, vx, vy, V);
		if (hover >= 0 && !draft.cur().ok(hover & 127, hover >> 7)) hover = -1;
		view3.sync(draft.slot(), V, draft.cur().px, draft.yaw, draft.pitch, draft.zoom, draft.body, draft.apart && apartOk(), hover);
		drawBg(g, vx, vy, V, V, 8);
		view3.draw(g, vx, vy, V);
		g.fill(vx - 1, vy - 1, vx + V + 1, vy, INK);
		g.fill(vx - 1, vy + V, vx + V + 1, vy + V + 1, INK);
		g.fill(vx - 1, vy, vx, vy + V, INK);
		g.fill(vx + V, vy, vx + V + 1, vy + V, INK);
	}

	private void drawArmorCanvas(GuiGraphicsExtractor g, int mx, int my) {
		Font f = font;
		Place hover = lineActive ? null : placeAt(mx, my);
		for (Place p : places) {
			ArmorSlot.Face fc = p.face();
			int z = p.z(), x0 = p.sx(), y0 = p.sy(), w = fc.w(), h = fc.h();
			// 見出し（面に収まらなければ向きだけ）
			String lab = fc.part() + "・" + fc.side();
			if (f.width(lab) > w * z + 3) lab = fc.side();
			g.text(f, lab, x0, y0 - 10, hover == p ? INK : MUTED, false);
			// 市松（透明）
			drawBg(g, x0, y0, w * z, h * z, (z >= 3 ? 1 : 2) * z);
			// 絵
			for (int ty = 0; ty < h; ty++) {
				int tx = 0;
				while (tx < w) {
					int c = draft.get(fc.x() + tx, fc.y() + ty);
					if ((c >>> 24) == 0) { tx++; continue; }
					int tx2 = tx + 1;
					while (tx2 < w && draft.get(fc.x() + tx2, fc.y() + ty) == c) tx2++;
					g.fill(x0 + tx * z, y0 + ty * z, x0 + tx2 * z, y0 + ty * z + z, c | 0xFF000000);
					tx = tx2;
				}
			}
			// 格子線
			if (z >= 4) {
				for (int i = 1; i < w; i++) g.fill(x0 + i * z, y0, x0 + i * z + 1, y0 + h * z, gridCol());
				for (int i = 1; i < h; i++) g.fill(x0, y0 + i * z, x0 + w * z, y0 + i * z + 1, gridCol());
			}
			// 面の枠
			g.fill(x0 - 1, y0 - 1, x0 + w * z + 1, y0, INK);
			g.fill(x0 - 1, y0 + h * z, x0 + w * z + 1, y0 + h * z + 1, INK);
			g.fill(x0 - 1, y0, x0, y0 + h * z, INK);
			g.fill(x0 + w * z, y0, x0 + w * z + 1, y0 + h * z, INK);
		}
		// 直線のプレビュー
		if (lineActive && lockP != null) {
			int ex = clampX(tcx(lastMouseX)), ey = clampY(tcy(lastMouseY));
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			for (int[] q : CanvasDraft.linePoints(lineX, lineY, ex, ey)) {
				int px = lockP.sx() + (q[0] - lockP.face().x()) * lockP.z(), py = lockP.sy() + (q[1] - lockP.face().y()) * lockP.z();
				g.fill(px, py, px + lockP.z(), py + lockP.z(), erase ? 0xAAFFFFFF : draft.color);
				if (erase && lockP.z() > 2) g.fill(px + 1, py + 1, px + lockP.z() - 1, py + lockP.z() - 1, 0x88FF5A96);
			}
		}
		// ホバー中のテクセル
		if (hover != null) {
			int tx = (int) Math.floor((mx - hover.sx()) / hover.z()), ty = (int) Math.floor((my - hover.sy()) / hover.z());
			int px = hover.sx() + tx * hover.z(), py = hover.sy() + ty * hover.z(), z = hover.z();
			g.fill(px, py, px + z, py + 1, PINK);
			g.fill(px, py + z - 1, px + z, py + z, PINK);
			g.fill(px, py, px + 1, py + z, PINK);
			g.fill(px + z - 1, py, px + z, py + z, PINK);
		}
	}

	private void drawItemCanvas(GuiGraphicsExtractor g, int mx, int my) {
		// 市松模様（透明）
		drawBg(g, cx, cy, S, S, cs);
		// 絵
		for (int y = 0; y < 32; y++) {
			int x = 0;
			while (x < 32) {
				int c = draft.get(x, y);
				if ((c >>> 24) == 0) { x++; continue; }
				int x2 = x + 1;
				while (x2 < 32 && draft.get(x2, y) == c) x2++;
				g.fill(cx + x * cs, cy + y * cs, cx + x2 * cs, cy + y * cs + cs, c | 0xFF000000);
				x = x2;
			}
		}
		// 直線のプレビュー
		if (lineActive) {
			int ex = clampCell(cellX(lastMouseX)), ey = clampCell(cellY(lastMouseY));
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			for (int[] p : CanvasDraft.linePoints(lineX, lineY, ex, ey)) {
				int px = cx + p[0] * cs, py = cy + p[1] * cs;
				g.fill(px, py, px + cs, py + cs, erase ? 0xAAFFFFFF : draft.color);
				if (erase) g.fill(px + 1, py + 1, px + cs - 1, py + cs - 1, 0x88FF5A96);
			}
		}
		// 格子線（細く。8マスごとに少し濃く）
		if (cs >= 4) {
			for (int i = 0; i <= 32; i++) {
				int col = i % 8 == 0 ? 0x66786490 : gridCol();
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

	// ------------------------------------------------------------------ 背景色（見た目だけ）

	private int gridCol() { return draft.bg == 2 || draft.bg == 5 ? 0x33FFFFFF : 0x22000000; }

	/** 背景（市松 or 単色）を塗る。block は市松1マスの大きさ（原点から数える）。 */
	private void drawBg(GuiGraphicsExtractor g, int x, int y, int w, int h, int block) {
		if (draft.bg != 0) { g.fill(x, y, x + w, y + h, BG_COL[draft.bg]); return; }
		g.fill(x, y, x + w, y + h, CHECK_A);
		block = Math.max(1, block);
		for (int by = 0; by * block < h; by++)
			for (int bx = (by & 1); bx * block < w; bx += 2)
				g.fill(x + bx * block, y + by * block, x + Math.min(w, bx * block + block), y + Math.min(h, by * block + block), CHECK_B);
	}

	/** プレビュー見出しの右に置く小さな背景切替ボタン（今の背景を見本にして、押すと順に切り替わる）。 */
	private void drawBgButton(GuiGraphicsExtractor g, Font f) {
		bgBtnX = lx + lw - 12;
		bgBtnY = prevY;
		g.fill(bgBtnX - 1, bgBtnY - 1, bgBtnX + 10, bgBtnY + 10, INK);
		drawBg(g, bgBtnX, bgBtnY, 9, 9, 3);
	}

	private void section(GuiGraphicsExtractor g, Font f, String label, int x, int y) {
		g.text(f, label, x, y, MUTED, false);
	}

	private void drawTools(GuiGraphicsExtractor g, Font f, int mx, int my) {
		section(g, f, t("oekaki.canvas.tools"), lx, toolY);
		for (int i = 0; i < 5; i++) {
			int y = toolY + 11 + i * rowH;
			boolean sel = draft.tool == i, hover = inRow(mx, my, y);
			boolean en = !(i == TOOL_LINE && is3d());   // 直線は3Dでは押せない
			row(g, f, y, t("oekaki.canvas.tool." + TOOL_KEYS[i]), showKeys ? TOOL_SHORTCUT[i] : "", sel && en, hover && en, en);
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

	private void drawColors(GuiGraphicsExtractor g, Font f, int mx, int my, float partial) {
		if (modeToggle) {
			String a = t("oekaki.canvas.mode.dye"), b = t("oekaki.canvas.mode.free");
			int wa = f.width(a), wb = f.width(b);
			int ax = rx, bx = rx + wa + 12;
			boolean fm = draft.freeMode;
			g.text(f, a, ax, modeY, fm ? MUTED : INK, false);
			g.text(f, b, bx, modeY, fm ? INK : MUTED, false);
			g.fill(fm ? bx : ax, modeY + 10, (fm ? bx + wb : ax + wa), modeY + 11, PINK);     // 選択中の下線
			g.fill(rx, modeY + 11, rx + rw, modeY + 12, RULE);
		} else {
			section(g, f, t("oekaki.canvas.colors"), rx, palY);
		}
		if (draft.freeMode) drawFree(g, f, mx, my, partial);
		else drawDyes(g, f, mx, my);
	}

	private void drawDyes(GuiGraphicsExtractor g, Font f, int mx, int my) {
		if (hexBox != null) { hexBox.visible = false; hexBox.active = false; }
		int cur = CanvasDraft.dyeIndexOf(draft.color);
		for (int i = 0; i < 16; i++) {
			int x = rx + (i % 4) * (sw + 2), y = contentY + (i / 4) * (sw + 2);
			int rgb = Palette.RGB[i];
			boolean ok = allowed(i);
			if (ok) {
				g.fill(x, y, x + sw, y + sw, 0xFF000000 | rgb);
			} else {
				g.fill(x, y, x + sw, y + sw, 0xFF000000 | dim(rgb));      // 使えない色は暗く＋鍵
				drawLock(g, x, y);
			}
			if (ok && cur == i) frame(g, x, y, sw, PINK);
			if (mx >= x && mx < x + sw && my >= y && my < y + sw) {
				String name = t("oekaki.canvas.color." + Palette.NAMES[i]);
				String tip = ok ? name : name + "：" + t("oekaki.canvas.locked");
				int tx = Math.max(4, Math.min(mx, width - f.width(tip) - 24));   // 画面端で切れないよう内側に寄せる
				int ty = Math.max(4, Math.min(my, height - 24));
				g.setTooltipForNextFrame(f, Component.literal(tip), tx, ty);
			}
		}
	}

	private static void frame(GuiGraphicsExtractor g, int x, int y, int size, int col) {
		g.fill(x - 2, y - 2, x + size + 2, y - 1, col);
		g.fill(x - 2, y + size + 1, x + size + 2, y + size + 2, col);
		g.fill(x - 2, y - 2, x - 1, y + size + 2, col);
		g.fill(x + size + 1, y - 2, x + size + 2, y + size + 2, col);
	}

	/** 自由な色: 彩度/明度の四角・色相バー・16進入力・大きな見本・最近使った色。 */
	private void drawFree(GuiGraphicsExtractor g, Font f, int mx, int my, float partial) {
		// 彩度(横)/明度(縦)の四角: 列ごとに縦グラデーション
		for (int i = 0; i < sq; i++) {
			float sat = i / (float) (sq - 1);
			int top = 0xFF000000 | CanvasDraft.hsvToRgb(draft.hue, sat, 1F);
			g.fillGradient(svX + i, svY, svX + i + 1, svY + sq, top, 0xFF000000);
		}
		int mxp = svX + Math.round(draft.sat * (sq - 1)), myp = svY + Math.round((1F - draft.val) * (sq - 1));
		g.fill(mxp - 2, myp - 2, mxp + 3, myp + 3, 0xFFFFFFFF);
		g.fill(mxp - 1, myp - 1, mxp + 2, myp + 2, 0xFF000000 | draft.color);
		// 色相バー（縦）
		int seg = 6;
		for (int k = 0; k < seg; k++) {
			int y0 = svY + k * sq / seg, y1 = svY + (k + 1) * sq / seg;
			g.fillGradient(hueX, y0, hueX + 8, y1, 0xFF000000 | CanvasDraft.hsvToRgb(k / (float) seg, 1F, 1F),
				0xFF000000 | CanvasDraft.hsvToRgb((k + 1) / (float) seg, 1F, 1F));
		}
		int hy = svY + Math.round(draft.hue * (sq - 1));
		g.fill(hueX - 2, hy - 1, hueX + 10, hy + 2, 0xFFFFFFFF);
		g.fill(hueX - 1, hy, hueX + 9, hy + 1, INK);
		// 大きな見本 + 16進入力欄
		g.fill(rx - 1, hexY - 1, rx + 17, hexY + 15, RULE);
		g.fill(rx, hexY, rx + 16, hexY + 14, 0xFF000000 | draft.color);
		int bx = rx + 21;
		hexBox.visible = true;
		hexBox.active = true;
		hexBox.setX(bx);
		hexBox.setY(hexY + 3);
		hexBox.setWidth(rw - 21);
		hexBox.setHeight(10);
		hexBox.extractRenderState(g, mx, my, partial);
		g.fill(bx - 2, hexY + 14, rx + rw, hexY + 15, hexBox.isFocused() ? PINK : INK);
		// 最近使った色 16 マス（8 x 2）
		for (int i = 0; i < 16; i++) {
			int x = rx + (i % 8) * (rc + 1), y = recY + (i / 8) * (rc + 1);
			int c = draft.recent[i];
			if (c == 0) { g.fill(x, y, x + rc, y + rc, 0xFFF0E4CC); continue; }
			g.fill(x, y, x + rc, y + rc, c);
			if (c == draft.color) frame(g, x, y, rc, PINK);
		}
	}

	/** 防具の小さなプレビュー: 正面と背面の平面合成（1テクセル = GUI の 1px）。 */
	private void drawArmorPreview(GuiGraphicsExtractor g, Font f) {
		section(g, f, t("oekaki.canvas.preview.armor"), lx, prevY);
		drawBgButton(g, f);
		int x = lx + 1, y = prevY + 11;
		for (String side : new String[] {"前", "後"}) {
			List<ArmorSlot.Face> faces = previewFaces(draft.slot(), side);
			int total = 0, hh = 0;
			for (ArmorSlot.Face fc : faces) { total += fc.w(); hh = Math.max(hh, fc.h()); }
			g.fill(x - 1, y - 1, x + total + 1, y + hh + 1, RULE);
			drawBg(g, x, y, total, hh, 4);
			int fx = x;
			for (ArmorSlot.Face fc : faces) {
				for (int ty = 0; ty < fc.h(); ty++) {
					int tx = 0;
					while (tx < fc.w()) {
						int c = draft.get(fc.x() + tx, fc.y() + ty);
						if ((c >>> 24) == 0) { tx++; continue; }
						int tx2 = tx + 1;
						while (tx2 < fc.w() && draft.get(fc.x() + tx2, fc.y() + ty) == c) tx2++;
						g.fill(fx + tx, y + ty, fx + tx2, y + ty + 1, c | 0xFF000000);
						tx = tx2;
					}
				}
				fx += fc.w();
			}
			x += total + 4;
		}
	}

	private void drawPreview(GuiGraphicsExtractor g, Font f) {
		if (draft.armorMode) { drawArmorPreview(g, f); return; }
		// 等倍プレビュー（絵の1マス = GUI の1px なので 32x32）。実際の色で描く
		String label = t("oekaki.canvas.preview");
		if (f.width(label) > lw) label = t("oekaki.canvas.preview.short");
		section(g, f, label, lx, prevY);
		drawBgButton(g, f);
		int px = lx + 1, py = prevY + 11;
		g.fill(px - 1, py - 1, px + 33, py + 33, RULE);
		drawBg(g, px, py, 32, 32, 4);
		boolean pet = draft.petMode;
		if (pet) {   // ペットは上下にふわふわさせて見せる（箱の中に収めるため、箱からはみ出す分は切る）
			g.enableScissor(px, py, px + 32, py + 32);
			py += 2 + (int) Math.round(Math.sin(System.currentTimeMillis() / 280.0) * 2);
		}
		for (int y = 0; y < 32; y++) {
			int x = 0;
			while (x < 32) {
				int c = draft.get(x, y);
				if ((c >>> 24) == 0) { x++; continue; }
				int x2 = x + 1;
				while (x2 < 32 && draft.get(x2, y) == c) x2++;
				g.fill(px + x, py + y, px + x2, py + y + 1, c | 0xFF000000);
				x = x2;
			}
		}
		if (pet) g.disableScissor();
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
		boolean held = heldPanel();
		hintBox.visible = !held;
		hintBox.active = !held;
		if (held) hexBox.visible = false;
		if (!held) drawHint(g, f, mx, my, partial);
		drawSubmit(g, f, mx, my);
	}

	// ------------------------------------------------------------------ 手に持った時（持ち方）

	private boolean heldPanel() { return !draft.armorMode && !draft.petMode && draft.heldOpen; }

	private record HBtn(String label, int action, int x, int y, int w) {}

	/** 調整ボタンを右列の幅で折り返しながら並べる。action -1 = 文字だけ。 */
	private List<HBtn> heldButtons(int startY) {
		Font f = font;
		String[][] rows = {
			{"rotl", "0", "rotr", "1", "flip", "2"},
			{"scale", "-1", "−", "3", "＋", "4", "%v", "-1"},
			{"pos", "-1", "left", "5", "right", "6", "up", "7", "down", "8", "back", "10", "front", "11"},
			{"tilt", "-1", "tiltl", "13", "tiltr", "14", "twist", "-1", "twistl", "15", "twistr", "16"},
			{"reset", "9", "apply", "12"},
		};
		List<HBtn> out = new ArrayList<>();
		int y = startY, lh = heldCompact ? 10 : 12;
		int x = rx;
		for (String[] row : rows) {
			if (!heldCompact) x = rx;
			for (int i = 0; i < row.length; i += 2) {
				String key = row[i];
				String label = key.equals("−") || key.equals("＋") ? key
					: key.equals("%v") ? String.format("%.1f", draft.pose.scale()) : t("oekaki.canvas.held." + key);
				int w = f.width(label);
				if (x > rx && x + w > rx + rw) { x = rx; y += lh; }
				out.add(new HBtn(label, Integer.parseInt(row[i + 1]), x, y, w));
				x += w + (heldCompact ? 6 : 8);
			}
			if (!heldCompact) y += lh;
		}
		return out;
	}

	/** 調整ボタン全体の高さ。 */
	private int heldButtonsHeight() {
		int last = 0;
		for (HBtn hb : heldButtons(0)) last = Math.max(last, hb.y());
		return last + (heldCompact ? 10 : 12);
	}

	private void drawHeldPanel(GuiGraphicsExtractor g, Font f, int mx, int my) {
		hexBox.visible = false;
		hexBox.active = false;
		section(g, f, t("oekaki.canvas.held.title"), rx, palY);
		int hs = heldHs;
		int px = rx, py = palY + 11;
		if (hs >= 8) {
			g.fill(px - 1, py - 1, px + rw + 1, py + hs + 1, RULE);
			drawBg(g, px, py, rw, hs, 8);
			heldView.draw(g, px, py, rw, hs, draft.item.px, draft.pose);
		} else heldView.hide();   // ダミーのプレイヤーが右手に持つ三人称の姿（ドラッグ=回転、ホイール=拡大）
		for (HBtn b : heldButtons(py + (hs >= 8 ? hs + 4 : 0))) {
			boolean click = b.action() >= 0;
			boolean hov = click && mx >= b.x() - 1 && mx < b.x() + b.w() + 1 && my >= b.y() - 1 && my < b.y() + 10;
			g.text(f, b.label(), b.x(), b.y(), !click ? MUTED : hov ? PINK : INK, false);
			if (click) g.fill(b.x(), b.y() + 9, b.x() + b.w(), b.y() + 10, hov ? PINK : RULE);
		}
	}

	/** gametest 用: 持ち方パネルのボタンを押したのと同じ処理（0=左回し 1=右回し 2=反転 3/4=大きさ 5..8=左右上下 9=リセット）。 */
	static void heldActionForTest(int a) {
		if (net.minecraft.client.Minecraft.getInstance().gui.screen() instanceof CanvasScreen cs) cs.heldAction(a);
	}

	private void heldAction(int a) {
		HeldPose p = draft.pose;
		click();
		switch (a) {
			// 0 / 1: rot は正面からは前後に倒れる回転（rot 負 = 上側が体の正面＝手前へ）→ 0 = 前に倒す、1 = 後ろに倒す
			case 0 -> { int r = p.rot() - 15; if (r < -180) r += 360; draft.pose = new HeldPose(r, p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist()); }
			case 1 -> { int r = p.rot() + 15; if (r > 180) r -= 360; draft.pose = new HeldPose(r, p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist()); }
			case 2 -> draft.pose = new HeldPose(p.rot(), !p.flip(), p.scale(), p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 3 -> draft.pose = new HeldPose(p.rot(), p.flip(), Math.round((p.scale() - 0.1f) * 10) / 10f, p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			case 4 -> draft.pose = new HeldPose(p.rot(), p.flip(), Math.round((p.scale() + 0.1f) * 10) / 10f, p.dx(), p.dy(), p.dz(), p.tilt(), p.twist());
			// 位置: ボタンの向き＝既定のプレビュー（斜め前）の画面上の向き。HeldPose の dx/dy（絵の右・上）へ変換する
			case 5 -> draft.pose = HeldDummyView.moveOnScreen(p, -1, 0);   // 左
			case 6 -> draft.pose = HeldDummyView.moveOnScreen(p, 1, 0);    // 右
			case 7 -> draft.pose = HeldDummyView.moveOnScreen(p, 0, -1);   // 上
			case 8 -> draft.pose = HeldDummyView.moveOnScreen(p, 0, 1);    // 下
			case 9 -> draft.pose = HeldPose.DEFAULT;
			case 10 -> draft.pose = HeldDummyView.moveOnScreen(p, 0, 0, 1);    // 奥（プレイヤーの背中側）
			case 11 -> draft.pose = HeldDummyView.moveOnScreen(p, 0, 0, -1);   // 手前（見ている人の方）
			case 13 -> draft.pose = HeldDummyView.turn(p, -15, 0);   // 傾き 左（正面から見て反時計回り）
			case 14 -> draft.pose = HeldDummyView.turn(p, 15, 0);    // 傾き 右（正面から見て時計回り）
			case 15 -> draft.pose = HeldDummyView.turn(p, 0, -15);   // ひねり 左
			case 16 -> draft.pose = HeldDummyView.turn(p, 0, 15);    // ひねり 右
			default -> sendPose(true);   // いま手に持っているアイテムに反映（結果はサーバーの JudgeStatus で表示される）
		}
	}

	private void sendPose(boolean applyToHeld) {
		HeldPose p = draft.pose;
		ClientPlayNetworking.send(new OekakiPayloads.SetHeldPose(p, applyToHeld));
	}

	private void drawHint(GuiGraphicsExtractor g, Font f, int mx, int my, float partial) {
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
	}

	private void drawSubmit(GuiGraphicsExtractor g, Font f, int mx, int my) {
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
		g.text(f, show ? msg : t(is3d() ? "oekaki.canvas.help3d" : "oekaki.canvas.help"), 10, height - 11, show ? 0xFFD02840 : INK, false);
	}

	// ------------------------------------------------------------------ 入力

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
		layout();
		double mx = e.x(), my = e.y();
		int b = e.button();
		lastMouseX = (int) mx;
		lastMouseY = (int) my;
		if (b == 0 && draft.armorMode && my >= ctlY - 1 && my < ctlY + 11) {   // 「3D / 展開図」「正面に戻す」「マネキン」
			for (int i = 0; i < (draft.view3d ? 5 : 2); i++) {
				if (mx < ctlX[i] - 2 || mx >= ctlX[i] + ctlW[i] + 2) continue;
				switch (i) {
					case 0 -> setView3d(true);
					case 1 -> setView3d(false);
					case 2 -> { click(); draft.yaw = 0; draft.pitch = 0; draft.zoom = 1; }
					case 3 -> { click(); draft.body = !draft.body; }
					default -> { if (apartOk()) { click(); draft.apart = !draft.apart; } }
				}
				return true;
			}
		}
		if (b == 0 || b == 1) {
			// キャンバス（防具は3D表示か面の上）
			if (draft.armorMode && draft.view3d) {
				if (mx >= vx && mx < vx + V && my >= vy && my < vy + V) {
					unfocusHint();
					if (b == 1) { rotating = true; return true; }      // 右ドラッグ=回転
					onPress3d(view3.pickAt(mx, my, vx, vy, V));        // 左=塗る
					return true;
				}
			} else if (draft.armorMode) {
				Place pl = placeAt(mx, my);
				if (pl != null) {
					unfocusHint();
					lockP = pl;
					onCanvasPress(tcx(mx), tcy(my), b);
					return true;
				}
			} else {
				int x = cellX(mx), y = cellY(my);
				if (CanvasDraft.inside(x, y)) {
					unfocusHint();
					onCanvasPress(x, y, b);
					return true;
				}
			}
		}
		if (b == 0 && mx >= bgBtnX - 1 && mx < bgBtnX + 10 && my >= bgBtnY - 1 && my < bgBtnY + 10) {   // 背景色の切替
			click();
			draft.bg = (draft.bg + 1) % BG_COL.length;
			return true;
		}
		if (b == 0 && heldPanel() && mx >= rx && mx < rx + rw && my >= btnY && my < btnY + btnH) {   // 完成ボタンは持ち方パネルより先に判定
			if (!draft.isEmpty()) submit();
			return true;
		}
		if (heldPanel() && heldView.mouseClicked(mx, my, b)) return true;   // 枠内ドラッグで回す
		if (b == 0 && heldPanel()) {
			int hs = heldHs;
			for (HBtn hb : heldButtons(palY + 11 + (hs >= 8 ? hs + 4 : 0)))
				if (hb.action() >= 0 && mx >= hb.x() - 1 && mx < hb.x() + hb.w() + 1 && my >= hb.y() - 1 && my < hb.y() + 10) { heldAction(hb.action()); return true; }
		}
		if (b == 0 && my < 19) {   // ヘッダーの「アイテム / 防具」
			if (mx >= tabItemX - 3 && mx < tabItemX + tabW1 + 3) { setArmorMode(false); return true; }
			if (mx >= tabArmorX - 3 && mx < tabArmorX + tabW2 + 3) { setArmorMode(true); return true; }
			if (mx >= tabPetX - 3 && mx < tabPetX + tabW3 + 3) { setPetMode(); return true; }
			if (!draft.armorMode && !draft.petMode && mx >= tabHeldX - 3 && mx < tabHeldX + tabHeldW + 3) { click(); draft.heldOpen = !draft.heldOpen; return true; }
		}
		if (b == 0 && draft.armorMode && my >= slotRowY - 1 && my < slotRowY + 12 && mx >= cx && mx < cx + aw) {
			int i = Math.min(3, (int) ((mx - cx) / (aw / 4)));
			if (i != draft.slotIndex) { cancelStroke(); draft.slotIndex = i; click(); }
			return true;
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
			if (heldPanel()) return super.mouseClicked(e, dbl);
			if (modeToggle && my >= modeY - 1 && my < modeY + 12 && mx >= rx && mx < rx + rw) {
				int boundary = rx + font.width(t("oekaki.canvas.mode.dye")) + 6;
				click();
				setFreeMode(mx >= boundary);
				return true;
			}
			if (draft.freeMode) {
				if (mx >= svX && mx < svX + sq && my >= svY && my < svY + sq) { unfocusHint(); dragTarget = 1; pickSv(mx, my); return true; }
				if (mx >= hueX - 2 && mx < hueX + 10 && my >= svY && my < svY + sq) { unfocusHint(); dragTarget = 2; pickHue(my); return true; }
				for (int i = 0; i < 16; i++) {
					int x = rx + (i % 8) * (rc + 1), y = recY + (i / 8) * (rc + 1);
					if (mx >= x && mx < x + rc && my >= y && my < y + rc && draft.recent[i] != 0) {
						click();
						draft.setColor(draft.recent[i]);
						syncHex();
						toPenIfNeeded();
						return true;
					}
				}
			} else {
				for (int i = 0; i < 16; i++) {
					int x = rx + (i % 4) * (sw + 2), y = contentY + (i / 4) * (sw + 2);
					if (mx >= x && mx < x + sw && my >= y && my < y + sw) {
						if (allowed(i)) { draft.setColor(CanvasDraft.dyeArgb(i)); syncHex(); click(); toPenIfNeeded(); }
						else say(t("oekaki.canvas.color." + Palette.NAMES[i]) + "：" + t("oekaki.canvas.locked"));   // 使えない色は選べない
						return true;
					}
				}
			}
			if (mx >= rx && mx < rx + rw && my >= btnY && my < btnY + btnH) {
				if (!draft.isEmpty()) submit();
				return true;
			}
		}
		return super.mouseClicked(e, dbl);   // 名前ヒント欄など
	}

	private void unfocusHint() {
		if (hintBox != null) hintBox.setFocused(false);
		if (hexBox != null) hexBox.setFocused(false);
		clearFocus();
	}

	private void toPenIfNeeded() { if (draft.tool == TOOL_ERASER || draft.tool == TOOL_PICKER) draft.tool = TOOL_PEN; }

	private void pickSv(double mx, double my) {
		float sat = (float) Math.max(0, Math.min(1, (mx - svX) / (sq - 1)));
		float val = (float) Math.max(0, Math.min(1, 1 - (my - svY) / (sq - 1)));
		draft.setHsv(draft.hue, sat, val);
		syncHex();
		toPenIfNeeded();
	}

	private void pickHue(double my) {
		float h = (float) Math.max(0, Math.min(0.999, (my - svY) / (sq - 1)));
		draft.setHsv(h, draft.sat, draft.val);
		syncHex();
		toPenIfNeeded();
	}

	private void selectTool(int i) {
		if (i == TOOL_LINE && is3d()) { say(t("oekaki.canvas.tip.line3d")); return; }
		click();
		draft.tool = i;
	}

	private boolean valid3d(int texel) { return texel >= 0 && draft.cur().ok(texel & 127, texel >> 7); }

	/** 3D での左クリック。pick したテクセルに対して道具を使う。 */
	private void onPress3d(int texel) {
		int tool = draft.tool;
		if (!valid3d(texel)) { if (tool == TOOL_PEN || tool == TOOL_ERASER) { draft.beginStroke(); dragButton = 0; } return; }
		int tx = texel & 127, ty = texel >> 7;
		switch (tool) {
			case TOOL_PICKER -> pickValue(draft.get(tx, ty));
			case TOOL_FILL -> {
				if (draft.freeMode) draft.remember(draft.color);
				draft.apply(() -> draft.fill(tx, ty, draft.color));   // 同じ面の中だけ
			}
			case TOOL_LINE -> say(t("oekaki.canvas.tip.line3d"));
			default -> {
				draft.beginStroke();
				dragButton = 0;
				if (tool == TOOL_PEN && draft.freeMode) draft.remember(draft.color);
				draft.set(tx, ty, tool == TOOL_ERASER ? 0 : draft.color);
			}
		}
	}

	/** スポイトで拾った色を選ぶ（染料モードでは近い染料色に丸め、使えない色なら選べない）。 */
	private void pickValue(int c) {
		if ((c >>> 24) == 0) return;
		if (draft.freeMode) {
			draft.setColor(c);
		} else {
			int di = CanvasDraft.nearestDye(c);
			if (!allowed(di)) { say(t("oekaki.canvas.color." + Palette.NAMES[di]) + "：" + t("oekaki.canvas.locked")); return; }
			draft.setColor(CanvasDraft.dyeArgb(di));
		}
		syncHex();
		draft.tool = TOOL_PEN;
		click();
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
				lockP = null;
				if (button == 1) return;
				int c = draft.get(x, y);
				if ((c >>> 24) == 0) return;
				if (draft.freeMode) {
					draft.setColor(c);          // 絵の実際の色を拾う
				} else {
					int di = CanvasDraft.nearestDye(c);   // 染料モードでは染料色に丸める
					if (!allowed(di)) { say(t("oekaki.canvas.color." + Palette.NAMES[di]) + "：" + t("oekaki.canvas.locked")); return; }
					draft.setColor(CanvasDraft.dyeArgb(di));
				}
				syncHex();
				draft.tool = TOOL_PEN;
				click();
			}
			case TOOL_FILL -> {
				dragButton = -1;
				int v = button == 1 ? 0 : draft.color;
				if (v != 0 && draft.freeMode) draft.remember(v);
				final ArmorSlot.Face fc = lockP == null ? null : lockP.face();
				draft.apply(() -> { draft.cur().clip = fc; draft.fill(x, y, v); });   // 面をまたがない
				lockP = null;
			}
			case TOOL_LINE -> {
				draft.beginStroke();
				draft.cur().clip = draft.armorMode && lockP != null ? lockP.face() : null;
				if (!erase && draft.freeMode) draft.remember(draft.color);
				lineX = x;
				lineY = y;
				lineActive = true;
			}
			default -> {   // ペン・消しゴム
				draft.beginStroke();
				draft.cur().clip = draft.armorMode && lockP != null ? lockP.face() : null;
				if (!erase && draft.freeMode) draft.remember(draft.color);
				draft.set(x, y, erase ? 0 : draft.color);
			}
		}
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		layout();
		lastMouseX = (int) e.x();
		lastMouseY = (int) e.y();
		if (heldView.mouseDragged(dx)) return true;
		if (rotating) {
			draft.yaw += dx * 0.8;
			draft.pitch = Math.max(-80, Math.min(80, draft.pitch + dy * 0.8));   // 上下は ±80 度で止める（縦の向きは直感に合わせて反転）
			return true;
		}
		if (is3d() && dragButton >= 0 && (draft.tool == TOOL_PEN || draft.tool == TOOL_ERASER)) {
			// 速く動かしても途切れないよう、前回の位置との間を 1px ごとに pick して塗る
			int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
			boolean erase = draft.tool == TOOL_ERASER;
			for (int i = 1; i <= steps; i++) {
				double ix = e.x() - dx + dx * i / steps, iy = e.y() - dy + dy * i / steps;
				int texel = view3.pickAt(ix, iy, vx, vy, V);
				if (valid3d(texel)) draft.set(texel & 127, texel >> 7, erase ? 0 : draft.color);
			}
			return true;
		}
		if (dragTarget == 1) { pickSv(e.x(), e.y()); return true; }
		if (dragTarget == 2) { pickHue(e.y()); return true; }
		if (dragButton >= 0 && !lineActive && (draft.tool == TOOL_PEN || draft.tool == TOOL_ERASER)) {
			int x = tcx(e.x()), y = tcy(e.y());
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			draft.line(lastX, lastY, x, y, erase ? 0 : draft.color);   // 速く動かしても途切れない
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
		if (heldView.mouseReleased()) return true;
		if (dragTarget != 0) { dragTarget = 0; return true; }
		if (rotating) { rotating = false; return true; }
		if (lineActive) {
			int x = clampX(tcx(e.x())), y = clampY(tcy(e.y()));
			boolean erase = dragButton == 1 || draft.tool == TOOL_ERASER;
			draft.line(lineX, lineY, x, y, erase ? 0 : draft.color);
			draft.endStroke();
			lineActive = false;
			dragButton = -1;
			lockP = null;
			return true;
		}
		if (dragButton >= 0) {
			draft.endStroke();
			dragButton = -1;
			lockP = null;
			return true;
		}
		return super.mouseReleased(e);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (heldPanel() && heldView.mouseScrolled(mx, my, sy)) return true;   // 持ち方の枠: ホイール=拡大縮小
		if (is3d() && mx >= vx && mx < vx + V && my >= vy && my < vy + V) {
			draft.zoom = Math.max(0.6, Math.min(3.0, draft.zoom * Math.pow(1.1, sy)));   // ホイール=拡大（0.6〜3）
			return true;
		}
		return super.mouseScrolled(mx, my, sx, sy);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if ((hintBox != null && hintBox.isFocused()) || (hexBox != null && hexBox.isFocused())) return super.keyPressed(e);   // 文字入力中は道具のキーを奪わない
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
		List<Integer> bad = creative && !draft.allDyes() ? List.of() : draft.disallowedColors(allowedMask);
		if (!bad.isEmpty()) {
			List<String> names = new ArrayList<>();
			for (int c : bad) names.add(t("oekaki.canvas.color." + Palette.NAMES[c]));
			say(Component.translatable("oekaki.canvas.error.locked", String.join("・", names)).getString());
			return;
		}
		if (draft.armorMode) { submitArmor(); return; }
		if (draft.petMode) { submitPet(); return; }
		click();
		draft.hint = draft.hint.length() > CanvasDraft.HINT_MAX ? draft.hint.substring(0, CanvasDraft.HINT_MAX) : draft.hint;
		String hint = draft.hint.strip();
		// 染料16色だけで描かれていれば従来の SubmitDrawing、それ以外の色があれば SubmitDrawingRgb（クリエイティブのみ）
		boolean rgb = creative && !draft.allDyes();
		byte[] dye = rgb ? null : draft.toDyeBytes();
		int[] argb = rgb ? draft.toOpaqueArgb() : null;
		sendPose(false);   // 持ち方を先に送る（既定のままでも送る）。描きかけを消す前に
		draft.takeForSubmit();   // 描きかけは消える（鑑定に失敗したら戻る）
		if (rgb) ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawingRgb(argb, hint));
		else ClientPlayNetworking.send(new OekakiPayloads.SubmitDrawing(dye, hint));
		StatusHud.set(StatusHud.JUDGING, t("oekaki.canvas.judging"));
		Minecraft.getInstance().gui.setScreen(null);
	}

	/** ペットを SubmitPet（ARGB 1024）で送る。サバイバルは染料色だけ（染料でない色は近い染料に丸める。使えない色が混ざれば上で止まる）。 */
	private void submitPet() {
		int[] argb;
		if (creative) {
			argb = draft.toOpaqueArgb();
		} else {
			byte[] idx = draft.toDyeBytes();
			argb = new int[idx.length];
			for (int i = 0; i < idx.length; i++) argb[i] = idx[i] < 0 ? 0 : CanvasDraft.dyeArgb(idx[i]);
		}
		click();
		draft.hint = draft.hint.length() > CanvasDraft.HINT_MAX ? draft.hint.substring(0, CanvasDraft.HINT_MAX) : draft.hint;
		String hint = draft.hint.strip();
		draft.takeForSubmit();   // 描きかけは消える（鑑定に失敗したら戻る）
		ClientPlayNetworking.send(new OekakiPayloads.SubmitPet(argb, hint));
		StatusHud.set(StatusHud.JUDGING, t("oekaki.canvas.judging"));
		Minecraft.getInstance().gui.setScreen(null);
	}

	/** 防具を SubmitArmor で送る。サバイバルは近い染料色に丸めたうえで、使えない色が混ざっていれば止める。 */
	private void submitArmor() {
		ArmorSlot slot = draft.slot();
		int[] argb;
		if (creative) {
			argb = draft.toOpaqueArgb();
		} else {
			List<Integer> bad = draft.disallowedColors(allowedMask);
			if (!bad.isEmpty()) {
				List<String> names = new ArrayList<>();
				for (int c : bad) names.add(t("oekaki.canvas.color." + Palette.NAMES[c]));
				say(Component.translatable("oekaki.canvas.error.locked", String.join("・", names)).getString());
				return;
			}
			byte[] idx = draft.toDyeBytes();
			argb = new int[idx.length];
			for (int i = 0; i < idx.length; i++) argb[i] = idx[i] < 0 ? 0 : CanvasDraft.dyeArgb(idx[i]);
		}
		click();
		draft.hint = draft.hint.length() > CanvasDraft.HINT_MAX ? draft.hint.substring(0, CanvasDraft.HINT_MAX) : draft.hint;
		String hint = draft.hint.strip();
		ArmorSkin skin = ArmorSkin.of(slot, argb);   // 部位の外は透明に、色は最大255
		draft.takeForSubmit();
		ClientPlayNetworking.send(new OekakiPayloads.SubmitArmor(slot.ordinal(), skin.palette(), skin.indices(), hint));
		StatusHud.set(StatusHud.JUDGING, t("oekaki.canvas.judging"));
		Minecraft.getInstance().gui.setScreen(null);
	}
}
