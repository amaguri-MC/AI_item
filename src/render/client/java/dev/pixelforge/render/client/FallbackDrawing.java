package dev.pixelforge.render.client;

import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.Palette;

/** 絵が無い/壊れているときに代わりに出す「？」の紙（MC非依存）。tools/render/gen_textures.py と同じ絵。 */
public final class FallbackDrawing {
	private FallbackDrawing() {}

	private static final String[] GLYPH = {
		".###.",
		"#...#",
		"....#",
		"...#.",
		"..#..",
		"..#..",
		".....",
		"..#..",
	};

	private static final byte[] PIXELS = build();

	/** 1024 バイト（毎回コピー）。 */
	public static byte[] pixels() { return PIXELS.clone(); }

	/** 表示に使えない絵なら true（null・長さ違い・何も塗っていない）。 */
	public static boolean isUnusable(byte[] data) {
		if (data == null || data.length != Drawing.SIZE * Drawing.SIZE) return true;
		for (byte b : data) if (b >= 0 && b <= 15) return false;
		return true;
	}

	/** ARGB 版が表示に使えないなら true（null・長さ違い・全部透明）。 */
	public static boolean isUnusableArgb(int[] argb) {
		if (argb == null || argb.length != Drawing.SIZE * Drawing.SIZE) return true;
		for (int c : argb) if ((c >>> 24) >= 128) return false;
		return true;
	}

	private static byte[] build() {
		Drawing d = new Drawing();
		// 紙: x 7..24, y 4..27。縁は薄い灰色（黒一色の縁取りにしない）
		for (int y = 4; y <= 27; y++) for (int x = 7; x <= 24; x++) {
			boolean edge = x == 7 || x == 24 || y == 4 || y == 27;
			d.set(x, y, edge ? Palette.LIGHT_GRAY : Palette.WHITE);
		}
		// 右上の折り返し（対角より上は透明、対角と下辺は薄い灰色）
		for (int dy = 0; dy < 4; dy++) for (int dx = 0; dx < 4; dx++) {
			int c = dx > dy ? -1 : (dx == dy || dy == 3) ? Palette.LIGHT_GRAY : Palette.WHITE;
			d.set(21 + dx, 4 + dy, c);
		}
		// 「？」（5x8 を 2 倍、x 11..20, y 8..23）
		for (int gy = 0; gy < GLYPH.length; gy++) for (int gx = 0; gx < 5; gx++) {
			if (GLYPH[gy].charAt(gx) != '#') continue;
			for (int dy = 0; dy < 2; dy++) for (int dx = 0; dx < 2; dx++)
				d.set(11 + gx * 2 + dx, 8 + gy * 2 + dy, Palette.BLUE);
		}
		return d.toBytes();
	}
}
