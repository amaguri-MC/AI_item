package dev.pixelforge.render.client;

import dev.pixelforge.core.Drawing;

/**
 * 32x32 の絵を、バニラの item/generated と同じ「厚み 1/16 の押し出し」にした四角形の集まり（MC非依存）。
 * 座標は 0..1 のモデル空間（x 右, y 上, z は 7.5/16..8.5/16）。UV は 0..1（v=0 が絵の上端）。
 * 表と裏は全面 1 枚ずつ（透明はカットアウトで抜く）、側面は不透明ピクセルの縁ごとに 1 枚。
 */
public final class DrawnGeometry {
	public static final int FLOATS_PER_VERTEX = 5; // x, y, z, u, v
	public static final float Z_BACK = 7.5f / 16f, Z_FRONT = 8.5f / 16f;
	/** 法線: 0=+Z 1=-Z 2=-X 3=+X 4=+Y 5=-Y */
	public static final float[][] NORMALS = {{0, 0, 1}, {0, 0, -1}, {-1, 0, 0}, {1, 0, 0}, {0, 1, 0}, {0, -1, 0}};

	private final float[] vertices;
	private final byte[] normals;

	private DrawnGeometry(float[] vertices, byte[] normals) { this.vertices = vertices; this.normals = normals; }

	public int quadCount() { return normals.length; }
	/** quad q の i 番目（0..3）の頂点の成分 c（0..4）。 */
	public float get(int q, int i, int c) { return vertices[(q * 4 + i) * FLOATS_PER_VERTEX + c]; }
	public float[] normal(int q) { return NORMALS[normals[q]]; }

	/** 染料色番号の絵（-1=透明）から。 */
	public static DrawnGeometry build(byte[] pixels) {
		Drawing d = Drawing.of(pixels);
		boolean[] op = new boolean[Drawing.SIZE * Drawing.SIZE];
		for (int i = 0; i < op.length; i++) op[i] = d.get(i % Drawing.SIZE, i / Drawing.SIZE) >= 0;
		return fromMask(op);
	}

	/** ARGB の絵から。アルファ 128 以上を不透明とみなす（Drawing.fromArgb と同じ基準）。長さ不足は透明。 */
	public static DrawnGeometry buildArgb(int[] argb) {
		boolean[] op = new boolean[Drawing.SIZE * Drawing.SIZE];
		if (argb != null) for (int i = 0; i < Math.min(op.length, argb.length); i++) op[i] = isOpaque(argb[i]);
		return fromMask(op);
	}

	public static boolean isOpaque(int argb) { return (argb >>> 24) >= 128; }

	private static DrawnGeometry fromMask(boolean[] op) {
		final int n = Drawing.SIZE;
		java.util.function.BiPredicate<Integer, Integer> clear = (x, y) -> x < 0 || y < 0 || x >= n || y >= n || !op[y * n + x];
		int sides = 0;
		for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
			if (clear.test(x, y)) continue;
			if (clear.test(x - 1, y)) sides++;
			if (clear.test(x + 1, y)) sides++;
			if (clear.test(x, y - 1)) sides++;
			if (clear.test(x, y + 1)) sides++;
		}
		int quads = 2 + sides;
		float[] v = new float[quads * 4 * FLOATS_PER_VERTEX];
		byte[] nm = new byte[quads];
		int[] cur = {0};
		float zf = Z_FRONT, zb = Z_BACK;
		// 表（+Z）と裏（-Z）。UV は位置どおり（裏から見ると左右反転、バニラと同じ）
		quad(v, nm, cur, 0, new float[][] {{0, 0, zf}, {1, 0, zf}, {1, 1, zf}, {0, 1, zf}}, -1, -1);
		quad(v, nm, cur, 1, new float[][] {{0, 0, zb}, {0, 1, zb}, {1, 1, zb}, {1, 0, zb}}, -1, -1);
		for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
			if (clear.test(x, y)) continue;
			float x0 = x / (float) n, x1 = (x + 1) / (float) n;
			float yt = 1f - y / (float) n, yb = 1f - (y + 1) / (float) n;
			float u = (x + 0.5f) / n, vv = (y + 0.5f) / n; // 側面はそのピクセルの色一色
			if (clear.test(x - 1, y))
				quad(v, nm, cur, 2, new float[][] {{x0, yb, zb}, {x0, yb, zf}, {x0, yt, zf}, {x0, yt, zb}}, u, vv);
			if (clear.test(x + 1, y))
				quad(v, nm, cur, 3, new float[][] {{x1, yb, zf}, {x1, yb, zb}, {x1, yt, zb}, {x1, yt, zf}}, u, vv);
			if (clear.test(x, y - 1))
				quad(v, nm, cur, 4, new float[][] {{x0, yt, zf}, {x1, yt, zf}, {x1, yt, zb}, {x0, yt, zb}}, u, vv);
			if (clear.test(x, y + 1))
				quad(v, nm, cur, 5, new float[][] {{x0, yb, zb}, {x1, yb, zb}, {x1, yb, zf}, {x0, yb, zf}}, u, vv);
		}
		return new DrawnGeometry(v, nm);
	}

	/** u<0 なら位置どおりの UV（u=x, v=1-y）、それ以外は固定 UV。 */
	private static void quad(float[] v, byte[] nm, int[] cur, int normal, float[][] p, float u, float vv) {
		int q = cur[0]++;
		nm[q] = (byte) normal;
		for (int i = 0; i < 4; i++) {
			int o = (q * 4 + i) * FLOATS_PER_VERTEX;
			v[o] = p[i][0]; v[o + 1] = p[i][1]; v[o + 2] = p[i][2];
			v[o + 3] = u < 0 ? p[i][0] : u;
			v[o + 4] = u < 0 ? 1f - p[i][1] : vv;
		}
	}
}
