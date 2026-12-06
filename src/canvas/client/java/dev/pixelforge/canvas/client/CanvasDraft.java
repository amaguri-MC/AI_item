package dev.pixelforge.canvas.client;

import dev.pixelforge.core.Palette;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ArrayList;

/**
 * 描きかけの絵（MC 非依存）。クライアントのメモリに static で1つだけ持ち、画面を閉じても残る。
 * 値: ARGB（0=透明、不透明は 0xFFRRGGBB）。添字 = y*32+x。染料色で描いた分も実際の色として持つ。
 */
final class CanvasDraft {
	static final int SIZE = 32, MAX_UNDO = 100, HINT_MAX = 32;

	/** 画面を閉じても残る唯一の描きかけ。 */
	static final CanvasDraft CURRENT = new CanvasDraft();
	/** 送信した絵（鑑定に失敗したら戻すために保持）。 */
	private static int[] pendingPixels;
	private static String pendingHint = "";

	int[] px = blank();
	String hint = "";
	int tool = 0;                 // CanvasScreen.TOOL_*
	int color = dyeArgb(15);      // 選択中の色（ARGB・不透明。既定は黒）
	boolean freeMode = false;     // クリエイティブの「自由な色」モード
	float hue = 0F, sat = 0F, val = 0F;   // 自由な色の HSV（色と同期）
	final int[] recent = new int[16];     // 最近使った色（新しい順。0=空き）
	private final Deque<int[]> undo = new ArrayDeque<>();
	private final Deque<int[]> redo = new ArrayDeque<>();
	private int[] strokeStart;

	static int[] blank() { return new int[SIZE * SIZE]; }

	static int dyeArgb(int i) { return 0xFF000000 | Palette.RGB[i]; }

	/** 染料色と完全一致ならその番号、違えば -1。 */
	static int dyeIndexOf(int argb) {
		if ((argb >>> 24) == 0) return -1;
		for (int i = 0; i < 16; i++) if ((argb & 0xFFFFFF) == Palette.RGB[i]) return i;
		return -1;
	}

	/** 近い染料色の番号。 */
	static int nearestDye(int argb) { return Palette.nearest(argb & 0xFFFFFF); }

	int get(int x, int y) { return inside(x, y) ? px[y * SIZE + x] : 0; }
	static boolean inside(int x, int y) { return x >= 0 && y >= 0 && x < SIZE && y < SIZE; }
	void set(int x, int y, int c) { if (inside(x, y)) px[y * SIZE + x] = c; }

	int painted() { int n = 0; for (int v : px) if ((v >>> 24) != 0) n++; return n; }
	boolean isEmpty() { return painted() == 0; }

	/** 全部の絵が染料16色ちょうどか。 */
	boolean allDyes() {
		for (int v : px) if ((v >>> 24) != 0 && dyeIndexOf(v) < 0) return false;
		return true;
	}

	/** 染料の番号配列（-1=透明、染料でない色は近い染料に丸める）。 */
	byte[] toDyeBytes() {
		byte[] b = new byte[SIZE * SIZE];
		for (int i = 0; i < b.length; i++) b[i] = (byte) ((px[i] >>> 24) == 0 ? -1 : nearestDye(px[i]));
		return b;
	}

	/** 送信用の ARGB（アルファは 0 か 255 に丸める）。 */
	int[] toOpaqueArgb() {
		int[] o = new int[SIZE * SIZE];
		for (int i = 0; i < o.length; i++) o[i] = (px[i] >>> 24) >= 128 ? (px[i] | 0xFF000000) : 0;
		return o;
	}

	/** 丸めたあとに使えない染料色が混ざっていれば、その色の番号を小さい順に返す。 */
	List<Integer> disallowedColors(int mask) {
		boolean[] seen = new boolean[16];
		for (byte b : toDyeBytes()) if (b >= 0 && b < 16 && (mask & (1 << b)) == 0) seen[b] = true;
		List<Integer> out = new ArrayList<>();
		for (int i = 0; i < 16; i++) if (seen[i]) out.add(i);
		return out;
	}

	// ---------------------------------------------------------------- 自由な色

	void setColor(int argb) {
		color = 0xFF000000 | argb;
		float[] hsv = rgbToHsv(color);
		// 灰色など色相が決まらないときは今の色相を保つ
		if (hsv[1] > 0F && hsv[2] > 0F) hue = hsv[0];
		sat = hsv[1];
		val = hsv[2];
	}

	void setHsv(float h, float s, float v) {
		hue = h; sat = s; val = v;
		color = 0xFF000000 | hsvToRgb(h, s, v);
	}

	/** 描いた色を「最近使った色」の先頭へ。 */
	void remember(int argb) {
		argb |= 0xFF000000;
		int at = recent.length - 1;
		for (int i = 0; i < recent.length; i++) if (recent[i] == argb) { at = i; break; }
		for (int i = at; i > 0; i--) recent[i] = recent[i - 1];
		recent[0] = argb;
	}

	static int hsvToRgb(float h, float s, float v) {
		h = h - (float) Math.floor(h);
		float c = v * s, hh = h * 6F, x = c * (1F - Math.abs(hh % 2F - 1F)), m = v - c;
		float r, g, b;
		switch ((int) hh % 6) {
			case 0 -> { r = c; g = x; b = 0; }
			case 1 -> { r = x; g = c; b = 0; }
			case 2 -> { r = 0; g = c; b = x; }
			case 3 -> { r = 0; g = x; b = c; }
			case 4 -> { r = x; g = 0; b = c; }
			default -> { r = c; g = 0; b = x; }
		}
		return (Math.round((r + m) * 255) << 16) | (Math.round((g + m) * 255) << 8) | Math.round((b + m) * 255);
	}

	static float[] rgbToHsv(int rgb) {
		float r = ((rgb >> 16) & 255) / 255F, g = ((rgb >> 8) & 255) / 255F, b = (rgb & 255) / 255F;
		float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
		float h = 0F;
		if (d > 0F) {
			if (max == r) h = ((g - b) / d) % 6F;
			else if (max == g) h = (b - r) / d + 2F;
			else h = (r - g) / d + 4F;
			h /= 6F;
			if (h < 0F) h += 1F;
		}
		return new float[] {h, max == 0F ? 0F : d / max, max};
	}

	// ---------------------------------------------------------------- 取り消し

	/** 1回の操作（ストローク）の始まり。 */
	void beginStroke() { strokeStart = px.clone(); }

	/** 操作の終わり。変化があれば元に戻す履歴に積む。 */
	void endStroke() {
		if (strokeStart == null) return;
		if (!Arrays.equals(strokeStart, px)) {
			undo.addLast(strokeStart);
			while (undo.size() > MAX_UNDO) undo.removeFirst();
			redo.clear();
		}
		strokeStart = null;
	}

	/** 1回で終わる操作（全消し・反転・塗りつぶし）を履歴つきで行う。 */
	void apply(Runnable edit) { beginStroke(); edit.run(); endStroke(); }

	boolean canUndo() { return !undo.isEmpty(); }
	boolean canRedo() { return !redo.isEmpty(); }

	void undo() {
		if (undo.isEmpty()) return;
		redo.addLast(px);
		px = undo.removeLast();
	}

	void redo() {
		if (redo.isEmpty()) return;
		undo.addLast(px);
		px = redo.removeLast();
	}

	// ---------------------------------------------------------------- 道具

	void clear() { Arrays.fill(px, 0); }

	void flipHorizontal() {
		for (int y = 0; y < SIZE; y++)
			for (int x = 0; x < SIZE / 2; x++) {
				int t = px[y * SIZE + x];
				px[y * SIZE + x] = px[y * SIZE + SIZE - 1 - x];
				px[y * SIZE + SIZE - 1 - x] = t;
			}
	}

	/** 4近傍の塗りつぶし。 */
	void fill(int x, int y, int c) {
		if (!inside(x, y)) return;
		int target = get(x, y);
		if (target == c) return;
		Deque<int[]> st = new ArrayDeque<>();
		st.push(new int[] {x, y});
		while (!st.isEmpty()) {
			int[] p = st.pop();
			if (!inside(p[0], p[1]) || get(p[0], p[1]) != target) continue;
			set(p[0], p[1], c);
			st.push(new int[] {p[0] + 1, p[1]});
			st.push(new int[] {p[0] - 1, p[1]});
			st.push(new int[] {p[0], p[1] + 1});
			st.push(new int[] {p[0], p[1] - 1});
		}
	}

	/** ブレゼンハムの直線。画面外は無視。 */
	void line(int x0, int y0, int x1, int y1, int c) {
		for (int[] p : linePoints(x0, y0, x1, y1)) set(p[0], p[1], c);
	}

	static List<int[]> linePoints(int x0, int y0, int x1, int y1) {
		List<int[]> out = new ArrayList<>();
		int dx = Math.abs(x1 - x0), dy = -Math.abs(y1 - y0);
		int sx = x0 < x1 ? 1 : -1, sy = y0 < y1 ? 1 : -1;
		int err = dx + dy;
		while (true) {
			out.add(new int[] {x0, y0});
			if (x0 == x1 && y0 == y1) break;
			int e2 = 2 * err;
			if (e2 >= dy) { err += dy; x0 += sx; }
			if (e2 <= dx) { err += dx; y0 += sy; }
		}
		return out;
	}

	// ---------------------------------------------------------------- 送信・失敗時の復帰

	/** 送信して消す。失敗に備えて控えを持つ。 */
	int[] takeForSubmit() {
		pendingPixels = px.clone();
		pendingHint = hint;
		int[] out = px.clone();
		px = blank();
		hint = "";
		undo.clear();
		redo.clear();
		strokeStart = null;
		return out;
	}

	/** 鑑定が失敗したとき、今の絵が空なら送った絵を戻す。 */
	static void restorePending() {
		if (pendingPixels != null && CURRENT.isEmpty()) {
			CURRENT.px = pendingPixels.clone();
			CURRENT.hint = pendingHint;
		}
		pendingPixels = null;
	}

	static void dropPending() { pendingPixels = null; pendingHint = ""; }

	/** 切断時など、全部忘れる。 */
	static void resetAll() {
		CURRENT.px = blank();
		CURRENT.hint = "";
		CURRENT.undo.clear();
		CURRENT.redo.clear();
		CURRENT.strokeStart = null;
		dropPending();
	}
}
