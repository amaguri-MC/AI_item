package dev.pixelforge.canvas.client;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.ArrayList;

/**
 * 描きかけの絵（MC 非依存）。クライアントのメモリに static で1つだけ持ち、画面を閉じても残る。
 * 値: -1=透明、0..15=染料色。添字 = y*32+x。
 */
final class CanvasDraft {
	static final int SIZE = 32, MAX_UNDO = 100, HINT_MAX = 32;

	/** 画面を閉じても残る唯一の描きかけ。 */
	static final CanvasDraft CURRENT = new CanvasDraft();
	/** 送信した絵（鑑定に失敗したら戻すために保持）。 */
	private static byte[] pendingPixels;
	private static String pendingHint = "";

	byte[] px = blank();
	String hint = "";
	int tool = 0;      // CanvasScreen.TOOL_*
	int color = 15;    // 選択中の色（既定は黒）
	private final Deque<byte[]> undo = new ArrayDeque<>();
	private final Deque<byte[]> redo = new ArrayDeque<>();
	private byte[] strokeStart;

	static byte[] blank() { byte[] b = new byte[SIZE * SIZE]; Arrays.fill(b, (byte) -1); return b; }

	int get(int x, int y) { return inside(x, y) ? px[y * SIZE + x] : -1; }
	static boolean inside(int x, int y) { return x >= 0 && y >= 0 && x < SIZE && y < SIZE; }
	void set(int x, int y, int c) { if (inside(x, y)) px[y * SIZE + x] = (byte) c; }

	int painted() { int n = 0; for (byte b : px) if (b >= 0) n++; return n; }
	boolean isEmpty() { return painted() == 0; }

	/** 使えない色が混ざっていれば、その色の番号を小さい順に返す。 */
	List<Integer> disallowedColors(int mask) {
		boolean[] seen = new boolean[16];
		for (byte b : px) if (b >= 0 && b < 16 && (mask & (1 << b)) == 0) seen[b] = true;
		List<Integer> out = new ArrayList<>();
		for (int i = 0; i < 16; i++) if (seen[i]) out.add(i);
		return out;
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

	void clear() { Arrays.fill(px, (byte) -1); }

	void flipHorizontal() {
		for (int y = 0; y < SIZE; y++)
			for (int x = 0; x < SIZE / 2; x++) {
				byte t = px[y * SIZE + x];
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
	byte[] takeForSubmit() {
		pendingPixels = px.clone();
		pendingHint = hint;
		byte[] out = px.clone();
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
