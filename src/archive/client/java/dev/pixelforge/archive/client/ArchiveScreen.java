package dev.pixelforge.archive.client;

import dev.pixelforge.common.OekakiComponents;
import dev.pixelforge.common.OekakiPayloads.ArchiveAction;
import dev.pixelforge.common.OekakiPayloads.ArchiveEntry;
import dev.pixelforge.common.OekakiPayloads.ArchivePage;
import dev.pixelforge.core.Rank;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;

/**
 * 保管庫の画面。6x4 のマスに描いたアイテムそのものを並べる。お絵かき画面と同じく
 * クリーム色の紙・ピンクの差し色・細い罫線・文字中心（カードを並べない）。
 */
final class ArchiveScreen extends Screen {
	private static final int COLS = 6, ROWS = 4;
	private static final int BG = 0xFFFFF8E1, BG_DOT = 0xFFFFECBE, INK = 0xFF3C2846, MUTED = 0xFF8C6EA0, FAINT = 0xFFC8B4C8;
	private static final int PINK = 0xFFFF5A96, PINK_DARK = 0xFFBE3C64, BLUE = 0xFF288CFF, RULE = 0xFFDCC8AA, HOVER = 0xFFFFE4EE;
	private static final int KEY_LEFT = 263, KEY_RIGHT = 262;

	private ArchivePage page;
	private int pendingDelete = -1;       // 確認待ちの作品の id
	private int menuId = -1, menuX, menuY, menuW;   // 右クリックメニュー（開いている作品の id）
	private String msg = "";
	private long msgUntil;

	// レイアウト（フレームごとに計算）
	private int cell, gx, gy, footY;
	private int prevX, nextX, arrowW;

	ArchiveScreen(ArchivePage page) {
		super(Component.translatable("oekaki.archive.title", page.ownerName()));
		this.page = page;
	}

	void update(ArchivePage p) {
		if (!p.owner().equals(page.owner()) || p.page() != page.page()) pendingDelete = -1;
		this.page = p;
		if (menuEntry() == null) menuId = -1;
		boolean still = false;
		for (ArchiveEntry e : p.entries()) if (e.id() == pendingDelete) still = true;
		if (!still) pendingDelete = -1;
	}

	@Override
	public boolean isPauseScreen() { return false; }

	private static String t(String key, Object... a) { return Component.translatable(key, a).getString(); }

	private void click() {
		Minecraft.getInstance().getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
	}

	private void say(String s) { msg = s; msgUntil = System.currentTimeMillis() + 3000; }

	private void layout() {
		int top = 26, foot = 24;
		int availH = Math.max(32, height - top - foot - 4);
		int availW = Math.max(48, width - 20);
		cell = Math.max(14, Math.min(44, Math.min(availH / ROWS, availW / COLS)));
		gx = (width - cell * COLS) / 2;
		gy = top + Math.max(0, (availH - cell * ROWS) / 2);
		footY = Math.min(height - 16, gy + cell * ROWS + 6);
		Font f = font;
		arrowW = f.width("◀");
		String mid = t("oekaki.archive.page", page.page() + 1, page.pages());
		int total = arrowW + 8 + f.width(mid) + 8 + arrowW;
		prevX = (width - total) / 2;
		nextX = prevX + total - arrowW;
	}

	// ------------------------------------------------------------------ 描画

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float partial) {
		layout();
		Font f = font;
		g.fill(0, 0, width, height, BG);
		for (int y = 6; y < height; y += 24) for (int x = (y / 24 % 2) * 12 + 6; x < width; x += 24) g.fill(x, y, x + 2, y + 2, BG_DOT);

		// 上部: 見出しと罫線
		g.pose().pushMatrix();
		g.pose().translate(10, 4);
		g.pose().scale(1.5F, 1.5F);
		g.text(f, t("oekaki.archive.title", page.ownerName()), 0, 0, PINK, false);
		g.pose().popMatrix();
		String cnt = t("oekaki.archive.count", page.total());
		g.text(f, cnt, width - 10 - f.width(cnt), 9, MUTED, false);
		g.fill(8, 19, width - 8, 20, INK);

		List<ArchiveEntry> es = page.entries();
		int hover = -1;
		for (int i = 0; i < es.size() && i < COLS * ROWS; i++) {
			int x = gx + (i % COLS) * cell, y = gy + (i / COLS) * cell;
			if (mx >= x && mx < x + cell && my >= y && my < y + cell) hover = i;
		}

		// 罫線（細い格子）
		for (int c = 0; c <= COLS; c++) g.fill(gx + c * cell, gy, gx + c * cell + 1, gy + ROWS * cell + 1, RULE);
		for (int r = 0; r <= ROWS; r++) g.fill(gx, gy + r * cell, gx + COLS * cell + 1, gy + r * cell + 1, RULE);

		if (es.isEmpty()) g.centeredText(f, t("oekaki.archive.empty"), width / 2, gy + cell * ROWS / 2 - 4, MUTED);

		for (int i = 0; i < es.size() && i < COLS * ROWS; i++) drawCell(g, f, es.get(i), i, i == hover, mx, my);

		// フッター: ページ送り・所持ダイヤ・メッセージ
		boolean hasPrev = page.page() > 0, hasNext = page.page() + 1 < page.pages();
		g.text(f, "◀", prevX, footY, hasPrev ? (hit(mx, my, prevX, footY, arrowW + 2, 10) ? PINK : INK) : FAINT, false);
		g.text(f, "▶", nextX, footY, hasNext ? (hit(mx, my, nextX, footY, arrowW + 2, 10) ? PINK : INK) : FAINT, false);
		g.text(f, t("oekaki.archive.page", page.page() + 1, page.pages()), prevX + arrowW + 8, footY, INK, false);
		String dia = t("oekaki.archive.diamonds", page.diamonds());
		g.text(f, dia, width - 10 - f.width(dia), footY, BLUE, false);
		boolean showMsg = System.currentTimeMillis() < msgUntil;
		g.text(f, showMsg ? msg : t("oekaki.archive.help"), 10, footY, showMsg ? PINK_DARK : MUTED, false);

		ArchiveEntry me = menuEntry();
		if (me != null) drawMenu(g, f, me, mx, my);
		else if (hover >= 0) drawTooltip(g, f, es.get(hover), mx, my);
	}

	private static boolean hit(int mx, int my, int x, int y, int w, int h) { return mx >= x && mx < x + w && my >= y - 1 && my < y + h; }

	private boolean isOwner() {
		var pl = Minecraft.getInstance().player;
		return pl != null && pl.getUUID().equals(page.owner());
	}

	private boolean canRejudge(ArchiveEntry e) {
		return isOwner() && !Boolean.FALSE.equals(e.stack().get(OekakiComponents.PROVISIONAL));
	}

	private boolean canConvert(ArchiveEntry e) {
		var spec = e.stack().get(OekakiComponents.SPEC);
		return isOwner() && spec != null && spec.kind() != dev.pixelforge.core.ItemKind.ARMOR
			&& !Boolean.TRUE.equals(e.stack().get(OekakiComponents.CONVERTED));
	}

	private String convertLabel(ArchiveEntry e) {
		var spec = e.stack().get(OekakiComponents.SPEC);
		return t(spec != null && spec.kind() == dev.pixelforge.core.ItemKind.PET ? "oekaki.archive.to_item" : "oekaki.archive.to_pet");
	}

	private ArchiveEntry menuEntry() {
		if (menuId < 0) return null;
		for (ArchiveEntry e : page.entries()) if (e.id() == menuId) return e;
		return null;
	}

	/** メニューの行（0=鑑定し直す 1=変換）。無い行は null。 */
	private List<String> menuRows(ArchiveEntry e) {
		List<String> rows = new ArrayList<>();
		rows.add(canRejudge(e) ? t("oekaki.archive.menu.rejudge") : null);
		rows.add(canConvert(e) ? convertLabel(e) : null);
		return rows;
	}

	/** 見ている人が OP か（クライアントの権限レベルで判定）。 */
	private static boolean viewerIsOp() {
		var pl = Minecraft.getInstance().player;
		return pl != null && net.minecraft.commands.Commands.LEVEL_GAMEMASTERS.check(pl.permissions());
	}

	/** OP だけに見せる点数の行。非 OP や SPEC が無い時は null。 */
	private String scoreLine(ArchiveEntry e) {
		if (!viewerIsOp()) return null;
		var spec = e.stack().get(OekakiComponents.SPEC);
		if (spec == null) return null;
		String d = e.stack().get(OekakiComponents.SCORE_DETAIL);
		int q = spec.quality();
		if (d == null) return q == dev.pixelforge.core.ItemSpec.DEFAULT_QUALITY ? t("oekaki.archive.score.none") : t("oekaki.archive.score", q);
		String[] v = d.split(",");
		try {
			int form = Integer.parseInt(v[0].trim()), col = Integer.parseInt(v[1].trim()), det = Integer.parseInt(v[2].trim());
			int tune = v.length > 3 ? Integer.parseInt(v[3].trim()) : 0;
			if (form < 0 || col < 0 || det < 0) return t("oekaki.archive.score.local", q, tune >= 0 ? "+" + tune : String.valueOf(tune));
			return t("oekaki.archive.score.full", q, form, col, det, tune >= 0 ? "+" + tune : String.valueOf(tune));
		} catch (RuntimeException ex) {
			return t("oekaki.archive.score", q);
		}
	}

	private boolean affordable(ArchiveEntry e) { return e.cost() <= page.diamonds(); }

	private void drawCell(GuiGraphicsExtractor g, Font f, ArchiveEntry e, int i, boolean hov, int mx, int my) {
		int x = gx + (i % COLS) * cell, y = gy + (i / COLS) * cell;
		boolean ok = affordable(e);
		if (hov) g.fill(x + 1, y + 1, x + cell, y + cell, HOVER);
		// 実物のアイテム（描いた絵がそのまま出る）
		float sc = Math.max(0.5F, (cell - 8) / 16.0F);
		int px = x + (int) ((cell - 16 * sc) / 2), py = y + (int) ((cell - 16 * sc) / 2) + 1;
		g.pose().pushMatrix();
		g.pose().translate(px, py);
		g.pose().scale(sc, sc);
		g.item(e.stack(), 0, 0);
		g.pose().popMatrix();
		if (!ok) g.fill(x + 1, y + 1, x + cell, y + cell, 0xA0FFF8E1);   // 押せない表示（紙色でかすませる）

		// 左上: ランク文字（ランク色。濃い札の上に置いて、白でも読める）
		Rank r = null;
		try { r = Rank.valueOf(e.rank()); } catch (RuntimeException ignored) { }
		if (r != null) {
			String s = r.name();
			int w = f.width(s);
			g.fill(x + 1, y + 1, x + 4 + w, y + 11, INK);
			g.text(f, s, x + 3, y + 2, 0xFF000000 | r.color(), false);
		}
		if (!Boolean.FALSE.equals(e.stack().get(OekakiComponents.PROVISIONAL))) {
			int bx = x + 1 + (r != null ? f.width(r.name()) + 4 : 0) + 1;
			g.text(f, t(e.stack().get(OekakiComponents.PROVISIONAL) == null ? "oekaki.archive.old" : "oekaki.archive.provisional"), bx, y + 2, MUTED, false);
		}
		// 右下: ダイヤ数
		if (e.cost() > 0) {
			String c = "×" + e.cost();
			g.text(f, c, x + cell - 3 - f.width(c), y + cell - 10, ok ? BLUE : PINK_DARK, false);
		}
		// 右上: 削除（本人と OP だけ）。もう一度押して確定
		if (page.canDelete()) {
			boolean pend = pendingDelete == e.id();
			String d = pend ? t("oekaki.archive.delete.mark") : "×";
			int dw = f.width(d);
			boolean dh = overDelete(e, i, mx, my);
			g.text(f, d, x + cell - 3 - dw, y + 2, pend ? PINK_DARK : dh ? PINK_DARK : FAINT, false);
			if (pend) g.fill(x + cell - 3 - dw, y + 11, x + cell - 3, y + 12, PINK_DARK);
		}
	}

	private int delW(ArchiveEntry e) {
		return Math.max(9, font.width(pendingDelete == e.id() ? t("oekaki.archive.delete.mark") : "×") + 4);
	}

	private boolean overDelete(ArchiveEntry e, int i, int mx, int my) {
		if (!page.canDelete()) return false;
		int x = gx + (i % COLS) * cell, y = gy + (i / COLS) * cell;
		int w = delW(e);
		return mx >= x + cell - w && mx < x + cell && my >= y && my < y + 11;
	}

	private void drawMenu(GuiGraphicsExtractor g, Font f, ArchiveEntry e, int mx, int my) {
		List<String> rows = menuRows(e);
		int n = 0, w = 0;
		for (String r : rows) if (r != null) { n++; w = Math.max(w, f.width(r)); }
		if (n == 0) { menuId = -1; return; }
		menuW = w + 12;
		int h = n * 12 + 4;
		int x = Math.min(menuX, width - menuW - 2), y = Math.min(menuY, height - h - 2);
		g.fill(x, y, x + menuW, y + h, BG);
		g.outline(x, y, menuW, h, INK);
		int ry = y + 2;
		for (String r : rows) {
			if (r == null) continue;
			boolean hov = mx >= x && mx < x + menuW && my >= ry && my < ry + 12;
			if (hov) g.fill(x + 1, ry, x + menuW - 1, ry + 12, HOVER);
			g.text(f, r, x + 6, ry + 2, hov ? PINK_DARK : INK, false);
			ry += 12;
		}
	}

	private void drawTooltip(GuiGraphicsExtractor g, Font f, ArchiveEntry e, int mx, int my) {
		List<Component> lines = new ArrayList<>();
		int idx = page.entries().indexOf(e);
		if (overDelete(e, idx, mx, my)) {
			lines.add(Component.translatable("oekaki.archive.delete"));
			lines.add(Component.translatable("oekaki.archive.delete.confirm"));
			g.setComponentTooltipForNextFrame(f, lines, mx, my);
			return;
		}
		lines.addAll(Screen.getTooltipFromItem(Minecraft.getInstance(), e.stack()));
		String date = DateTimeFormatter.ofPattern(t("oekaki.archive.date")).format(Instant.ofEpochMilli(e.createdAt()).atZone(ZoneId.systemDefault()));
		lines.add(Component.literal(t("oekaki.archive.created", date)).withColor(0xAAAAAA));
		String sc = scoreLine(e);
		if (sc != null) lines.add(Component.literal(sc).withColor(0xFFD966));
		if (canRejudge(e) || canConvert(e)) lines.add(Component.translatable("oekaki.archive.menu.hint").withColor(0xFF9ACB));
		if (e.cost() <= 0) lines.add(Component.translatable("oekaki.archive.free").withColor(0x55FF55));
		else {
			boolean ok = affordable(e);
			lines.add(Component.translatable("oekaki.archive.cost", e.cost(), page.diamonds()).withColor(ok ? 0x55FFFF : 0xFF5555));
			if (!ok) lines.add(Component.translatable("oekaki.archive.short").withColor(0xFF5555));
		}
		g.setComponentTooltipForNextFrame(f, lines, mx, my);
	}

	// ------------------------------------------------------------------ 入力

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean dbl) {
		layout();
		int mx = (int) e.x(), my = (int) e.y();
		ArchiveEntry me = menuEntry();
		if (me != null) {   // メニューが開いている: 行を押したら実行、外なら閉じる
			List<String> rows = menuRows(me);
			int n = 0;
			for (String r : rows) if (r != null) n++;
			int x = Math.min(menuX, width - menuW - 2), y = Math.min(menuY, height - (n * 12 + 4) - 2);
			int ry = y + 2;
			for (int k = 0; k < rows.size(); k++) {
				if (rows.get(k) == null) continue;
				if (mx >= x && mx < x + menuW && my >= ry && my < ry + 12) {
					click();
					menuId = -1;
					if (k == 0) { send(ArchiveAction.REJUDGE, me.id()); say(t("oekaki.archive.rejudging")); }
					else { send(ArchiveAction.CONVERT, me.id()); say(t("oekaki.archive.converting")); }
					return true;
				}
				ry += 12;
			}
			menuId = -1;
			if (e.button() != 1) return true;
		}
		if (e.button() == 1) {   // 右クリック: 小さなメニュー（持ち主本人だけ。出せる項目が無ければ出さない）
			List<ArchiveEntry> rs = page.entries();
			for (int i = 0; i < rs.size() && i < COLS * ROWS; i++) {
				int x = gx + (i % COLS) * cell, y = gy + (i / COLS) * cell;
				if (mx < x || mx >= x + cell || my < y || my >= y + cell) continue;
				ArchiveEntry en = rs.get(i);
				if (canRejudge(en) || canConvert(en)) { click(); menuId = en.id(); menuX = mx; menuY = my; }
				break;
			}
			return true;
		}
		if (e.button() != 0) return super.mouseClicked(e, dbl);
		if (page.page() > 0 && hit(mx, my, prevX, footY, arrowW + 2, 10)) { flip(-1); return true; }
		if (page.page() + 1 < page.pages() && hit(mx, my, nextX, footY, arrowW + 2, 10)) { flip(1); return true; }
		List<ArchiveEntry> es = page.entries();
		for (int i = 0; i < es.size() && i < COLS * ROWS; i++) {
			int x = gx + (i % COLS) * cell, y = gy + (i / COLS) * cell;
			if (mx < x || mx >= x + cell || my < y || my >= y + cell) continue;
			ArchiveEntry en = es.get(i);
			if (overDelete(en, i, mx, my)) {
				click();
				if (pendingDelete == en.id()) { pendingDelete = -1; send(ArchiveAction.DELETE, en.id()); }
				else pendingDelete = en.id();
				return true;
			}
			pendingDelete = -1;
			if (!affordable(en)) { say(t("oekaki.archive.short")); return true; }
			click();
			send(ArchiveAction.TAKE, en.id());
			return true;
		}
		pendingDelete = -1;
		return super.mouseClicked(e, dbl);
	}

	@Override
	public boolean mouseScrolled(double mx, double my, double sx, double sy) {
		if (sy > 0) flip(-1); else if (sy < 0) flip(1);
		return true;
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == KEY_LEFT) { flip(-1); return true; }
		if (e.key() == KEY_RIGHT) { flip(1); return true; }
		return super.keyPressed(e);
	}

	private void flip(int d) {
		int np = page.page() + d;
		if (np < 0 || np >= page.pages()) return;
		click();
		pendingDelete = -1;
		menuId = -1;
		send(ArchiveAction.OPEN, 0, np);
	}

	private void send(int action, int id) { send(action, id, page.page()); }

	private void send(int action, int id, int pg) {
		try {
			ClientPlayNetworking.send(new ArchiveAction(page.owner(), action, pg, id));
		} catch (RuntimeException ignored) {
			// 接続が無い（gametest など）時は何もしない
		}
	}
}
