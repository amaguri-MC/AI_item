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
}
