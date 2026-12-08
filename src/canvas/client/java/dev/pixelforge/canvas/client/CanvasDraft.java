package dev.pixelforge.canvas.client;

import dev.pixelforge.core.ArmorSlot;
import dev.pixelforge.core.HeldPose;
import dev.pixelforge.core.Palette;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * 描きかけ（MC 非依存）。クライアントのメモリに static で持ち、画面を閉じても残る。
 * 絵は「層」ごとに持つ: アイテム（32x32）と、防具の部位ごと（128x64、部位の面の外は描けない）。
 * 値: ARGB（0=透明、不透明は 0xFFRRGGBB）。添字 = y*幅+x。道具・色・ヒントは全層で共通。
 */
final class CanvasDraft {
	static final int SIZE = 32, MAX_UNDO = 100, HINT_MAX = 32;

	/** 画面を閉じても残る唯一の描きかけ。 */
	static final CanvasDraft CURRENT = new CanvasDraft();
	private static String pendingHint = "";
	private static HeldPose pendingPose;

	/** 1枚の絵（アイテム or 防具の1部位）。元に戻す/やり直しも層ごと。 */
	static final class Layer {
		final ArmorSlot slot;            // null = アイテム
		final int w, h;
		int[] px;
		/** 操作中に描ける範囲を1つの面に絞る（防具）。null なら部位の面ならどこでも。 */
		ArmorSlot.Face clip;
		int[] pending;
		private final Deque<int[]> undo = new ArrayDeque<>();
		private final Deque<int[]> redo = new ArrayDeque<>();
		private int[] strokeStart;

		Layer(ArmorSlot slot) {
			this.slot = slot;
			this.w = slot == null ? SIZE : ArmorSlot.W;
			this.h = slot == null ? SIZE : ArmorSlot.H;
			this.px = new int[w * h];
		}

		boolean inside(int x, int y) { return x >= 0 && y >= 0 && x < w && y < h; }

		/** (x,y) が描けるか（範囲内・部位の面の中・操作中の面の中）。 */
		boolean ok(int x, int y) {
			if (!inside(x, y)) return false;
			if (slot != null && !slot.paintable(x, y)) return false;
			return clip == null || clip.contains(x, y);
		}

		int get(int x, int y) { return inside(x, y) ? px[y * w + x] : 0; }
		void set(int x, int y, int c) { if (ok(x, y)) px[y * w + x] = c; }

		int painted() { int n = 0; for (int v : px) if ((v >>> 24) != 0) n++; return n; }
		boolean isEmpty() { return painted() == 0; }

		boolean allDyes() {
			for (int v : px) if ((v >>> 24) != 0 && dyeIndexOf(v) < 0) return false;
			return true;
		}

		void beginStroke() { strokeStart = px.clone(); }

		void endStroke() {
			clip = null;
			if (strokeStart == null) return;
			if (!Arrays.equals(strokeStart, px)) {
				undo.addLast(strokeStart);
				while (undo.size() > MAX_UNDO) undo.removeFirst();
				redo.clear();
			}
			strokeStart = null;
		}

		void apply(Runnable edit) { beginStroke(); edit.run(); endStroke(); }
		boolean canUndo() { return !undo.isEmpty(); }
		boolean canRedo() { return !redo.isEmpty(); }
		void undo() { if (!undo.isEmpty()) { redo.addLast(px); px = undo.removeLast(); } }
		void redo() { if (!redo.isEmpty()) { undo.addLast(px); px = redo.removeLast(); } }

		void clear() { Arrays.fill(px, 0); }

		/** 左右反転。防具は面ごとに（面の中で）反転する。 */
		void flipHorizontal() {
			if (slot == null) { flipRect(0, 0, w, h); return; }
			for (ArmorSlot.Face f : slot.faces()) flipRect(f.x(), f.y(), f.w(), f.h());
		}

		private void flipRect(int x0, int y0, int rw, int rh) {
			for (int y = y0; y < y0 + rh; y++)
				for (int x = 0; x < rw / 2; x++) {
					int a = y * w + x0 + x, b = y * w + x0 + rw - 1 - x;
					int t = px[a]; px[a] = px[b]; px[b] = t;
				}
		}

		/** 4近傍の塗りつぶし。防具は始点の面の中だけ（面をまたがない）。 */
		void fill(int x, int y, int c) {
			if (!ok(x, y)) return;
			ArmorSlot.Face face = null;
			if (slot != null) for (ArmorSlot.Face f : slot.faces()) if (f.contains(x, y)) { face = f; break; }
			int target = get(x, y);
			if (target == c) return;
			Deque<int[]> st = new ArrayDeque<>();
			st.push(new int[] {x, y});
			while (!st.isEmpty()) {
				int[] p = st.pop();
				if (!inside(p[0], p[1]) || get(p[0], p[1]) != target) continue;
				if (face != null && !face.contains(p[0], p[1])) continue;
				px[p[1] * w + p[0]] = c;
				st.push(new int[] {p[0] + 1, p[1]});
				st.push(new int[] {p[0] - 1, p[1]});
				st.push(new int[] {p[0], p[1] + 1});
				st.push(new int[] {p[0], p[1] - 1});
			}
		}

		void line(int x0, int y0, int x1, int y1, int c) {
			for (int[] p : linePoints(x0, y0, x1, y1)) set(p[0], p[1], c);
		}

		/** 送信して消す（失敗に備えて控えを持つ）。 */
		int[] take() {
			pending = px.clone();
			int[] out = px.clone();
			px = new int[w * h];
			undo.clear();
			redo.clear();
			strokeStart = null;
			clip = null;
			return out;
		}

		void reset() { px = new int[w * h]; undo.clear(); redo.clear(); strokeStart = null; clip = null; pending = null; }
	}

	final Layer item = new Layer(null);
	final Layer[] armor = {new Layer(ArmorSlot.HEAD), new Layer(ArmorSlot.CHEST), new Layer(ArmorSlot.LEGS), new Layer(ArmorSlot.FEET)};
	boolean armorMode = false;
	boolean petMode = false;             // ペットを描く（アイテムとは別の描きかけ）
	final Layer pet = new Layer(null);
	boolean view3d = true;               // 防具は既定で3D表示（false なら展開図）
	double yaw = 25, pitch = 10, zoom = 1;   // 3D の視点
	int bg = 0;                          // プレビューの背景色（0=市松 1=白 2=黒 3=灰 4=緑 5=青）。見た目だけ
	HeldPose pose = HeldPose.DEFAULT;    // 手に持った時の見た目（アイテムのみ）
	boolean heldOpen = false;            // 「持ち方」の欄を開いているか
	boolean apart = false;               // 腕・脚を離して表示（頭では無効）
	boolean body = true;                 // マネキン表示
	int slotIndex = 0;

	String hint = "";
	int tool = 0;                 // CanvasScreen.TOOL_*
	int color = dyeArgb(15);      // 選択中の色（ARGB・不透明。既定は黒）
	boolean freeMode = false;     // クリエイティブの「自由な色」モード
	float hue = 0F, sat = 0F, val = 0F;   // 自由な色の HSV（色と同期）
	final int[] recent = new int[16];     // 最近使った色（新しい順。0=空き）

	Layer cur() { return petMode ? pet : armorMode ? armor[slotIndex] : item; }
	ArmorSlot slot() { return ArmorSlot.values()[slotIndex]; }

	static int dyeArgb(int i) { return 0xFF000000 | Palette.RGB[i]; }

	/** 染料色と完全一致ならその番号、違えば -1。 */
	static int dyeIndexOf(int argb) {
		if ((argb >>> 24) == 0) return -1;
		for (int i = 0; i < 16; i++) if ((argb & 0xFFFFFF) == Palette.RGB[i]) return i;
		return -1;
	}

	/** 近い染料色の番号。 */
	static int nearestDye(int argb) { return Palette.nearest(argb & 0xFFFFFF); }

	static boolean inside(int x, int y) { return x >= 0 && y >= 0 && x < SIZE && y < SIZE; }

	// ---- 今の層への操作（画面から使う）
	int get(int x, int y) { return cur().get(x, y); }
	void set(int x, int y, int c) { cur().set(x, y, c); }
	int painted() { return cur().painted(); }
	boolean isEmpty() { return cur().isEmpty(); }
	boolean allDyes() { return cur().allDyes(); }
	void beginStroke() { cur().beginStroke(); }
	void endStroke() { cur().endStroke(); }
	void apply(Runnable r) { cur().apply(r); }
	boolean canUndo() { return cur().canUndo(); }
	boolean canRedo() { return cur().canRedo(); }
	void undo() { cur().undo(); }
	void redo() { cur().redo(); }
	void clear() { cur().clear(); }
	void flipHorizontal() { cur().flipHorizontal(); }
	void fill(int x, int y, int c) { cur().fill(x, y, c); }
	void line(int x0, int y0, int x1, int y1, int c) { cur().line(x0, y0, x1, y1, c); }

	/** 染料の番号配列（-1=透明、染料でない色は近い染料に丸める）。アイテム用。 */
	byte[] toDyeBytes() {
		int[] p = cur().px;
		byte[] b = new byte[p.length];
		for (int i = 0; i < b.length; i++) b[i] = (byte) ((p[i] >>> 24) == 0 ? -1 : nearestDye(p[i]));
		return b;
	}

	/** 送信用の ARGB（アルファは 0 か 255 に丸める）。 */
	int[] toOpaqueArgb() {
		int[] p = cur().px;
		int[] o = new int[p.length];
		for (int i = 0; i < o.length; i++) o[i] = (p[i] >>> 24) >= 128 ? (p[i] | 0xFF000000) : 0;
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

	// ---------------------------------------------------------------- 道具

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

	/** 今の層を送信して消す。失敗に備えて控えを持つ。 */
	int[] takeForSubmit() {
		pendingHint = hint;
		if (!armorMode && !petMode) { pendingPose = pose; pose = HeldPose.DEFAULT; }
		int[] out = cur().take();
		hint = "";
		return out;
	}

	/** 鑑定が失敗したとき、空の層には送った絵を戻す。 */
	static void restorePending() {
		for (Layer l : CURRENT.allLayers()) {
			if (l.pending != null && l.isEmpty()) {
				l.px = l.pending.clone();
				if (CURRENT.hint.isEmpty()) CURRENT.hint = pendingHint;
				if (l == CURRENT.item && pendingPose != null) CURRENT.pose = pendingPose;
			}
			l.pending = null;
		}
	}

	static void dropPending() { for (Layer l : CURRENT.allLayers()) l.pending = null; pendingHint = ""; pendingPose = null; }

	private List<Layer> allLayers() {
		List<Layer> l = new ArrayList<>();
		l.add(item);
		l.add(pet);
		l.addAll(Arrays.asList(armor));
		return l;
	}

	/** 切断時など、全部忘れる。 */
	static void resetAll() {
		for (Layer l : CURRENT.allLayers()) l.reset();
		CURRENT.hint = "";
		CURRENT.armorMode = false;
		CURRENT.petMode = false;
		CURRENT.pose = HeldPose.DEFAULT;
		pendingHint = "";
		pendingPose = null;
	}
}
