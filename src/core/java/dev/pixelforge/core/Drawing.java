package dev.pixelforge.core;

import java.util.Arrays;

/** 32x32 の絵。値 -1=透明、0..15=染料色番号。範囲外の値は透明に丸める。 */
public final class Drawing {
    public static final int SIZE = 32;
    private final byte[] px = new byte[SIZE * SIZE];

    public Drawing() { Arrays.fill(px, (byte) -1); }

    public static Drawing of(byte[] data) {
        Drawing d = new Drawing();
        if (data != null) for (int i = 0; i < Math.min(data.length, d.px.length); i++) d.px[i] = norm(data[i]);
        return d;
    }

    private static byte norm(int v) { return (v < 0 || v > 15) ? -1 : (byte) v; }

    public int get(int x, int y) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return -1;
        return px[y * SIZE + x];
    }

    public void set(int x, int y, int color) {
        if (x < 0 || y < 0 || x >= SIZE || y >= SIZE) return;
        px[y * SIZE + x] = norm(color);
    }

    public byte[] toBytes() { return px.clone(); }

    public int paintedCount() { int n = 0; for (byte b : px) if (b >= 0) n++; return n; }

    @Override public boolean equals(Object o) { return o instanceof Drawing d && Arrays.equals(px, d.px); }
    @Override public int hashCode() { return Arrays.hashCode(px); }

    /** 自由な色の絵（ARGB 1024 個、アルファ 128 未満は透明）を、一番近い染料色の絵に変換する（ローカル判定・互換用）。 */
    public static Drawing fromArgb(int[] argb) {
        Drawing d = new Drawing();
        if (argb == null) return d;
        for (int i = 0; i < Math.min(argb.length, SIZE * SIZE); i++)
            if ((argb[i] >>> 24) >= 128) d.set(i % SIZE, i / SIZE, Palette.nearest(argb[i] & 0xFFFFFF));
        return d;
    }

    /** 染料の絵を ARGB に（透明は 0）。 */
    public int[] toArgb() {
        int[] out = new int[SIZE * SIZE];
        for (int i = 0; i < out.length; i++) { int c = px[i]; out[i] = c < 0 ? 0 : 0xFF000000 | Palette.RGB[c]; }
        return out;
    }
}
