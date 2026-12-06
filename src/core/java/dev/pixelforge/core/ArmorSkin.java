package dev.pixelforge.core;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 防具の絵（128x64 の ARGB、アルファ 0 = 透明、それ以外は不透明に丸める）。部位の外の画素は常に透明。
 * 通信・保存は「色の表（最大 256 色）＋画素ごとの番号（0 = 透明、1.. = 表の番号+1）」で小さくする。
 */
public final class ArmorSkin {
    public static final int W = ArmorSlot.W, H = ArmorSlot.H, MAX_COLORS = 255;

    private final ArmorSlot slot;
    private final int[] argb;

    private ArmorSkin(ArmorSlot slot, int[] argb) { this.slot = slot; this.argb = argb; }

    /** ARGB から作る。部位の外は透明に、アルファは 0/255 に丸める。色が 255 を超えたら近い色にまとめる（最初の 255 色に寄せる）。 */
    public static ArmorSkin of(ArmorSlot slot, int[] src) {
        int[] a = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            int c = src != null && i < src.length ? src[i] : 0;
            a[i] = slot.paintable(x, y) && (c >>> 24) >= 128 ? 0xFF000000 | (c & 0xFFFFFF) : 0;
        }
        // 色数の上限
        Map<Integer, Integer> pal = new LinkedHashMap<>();
        for (int i = 0; i < a.length; i++) {
            if (a[i] == 0) continue;
            if (!pal.containsKey(a[i])) {
                if (pal.size() < MAX_COLORS) pal.put(a[i], pal.size());
                else a[i] = nearestIn(pal.keySet().stream().mapToInt(Integer::intValue).toArray(), a[i]);
            }
        }
        return new ArmorSkin(slot, a);
    }

    private static int nearestIn(int[] cols, int c) {
        int best = cols[0]; long bd = Long.MAX_VALUE;
        for (int k : cols) {
            int dr = ((k >> 16) & 255) - ((c >> 16) & 255), dg = ((k >> 8) & 255) - ((c >> 8) & 255), db = (k & 255) - (c & 255);
            long d = 3L * dr * dr + 4L * dg * dg + 2L * db * db;
            if (d < bd) { bd = d; best = k; }
        }
        return best;
    }

    public ArmorSlot slot() { return slot; }
    public int[] argb() { return argb.clone(); }
    public int get(int x, int y) { return argb[y * W + x]; }

    public int paintedCount() { int n = 0; for (int c : argb) if (c != 0) n++; return n; }

    /** 色の表（不透明色、出てきた順）。 */
    public int[] palette() {
        Map<Integer, Integer> pal = new LinkedHashMap<>();
        for (int c : argb) if (c != 0) pal.putIfAbsent(c, pal.size());
        return pal.keySet().stream().mapToInt(Integer::intValue).toArray();
    }

    /** 画素ごとの番号（0 = 透明、k+1 = palette()[k]）。 */
    public byte[] indices() {
        int[] pal = palette();
        Map<Integer, Integer> idx = new LinkedHashMap<>();
        for (int k = 0; k < pal.length; k++) idx.put(pal[k], k + 1);
        byte[] b = new byte[W * H];
        for (int i = 0; i < b.length; i++) b[i] = (byte) (argb[i] == 0 ? 0 : idx.get(argb[i]));
        return b;
    }

    /** 色の表と番号から戻す。 */
    public static ArmorSkin decode(ArmorSlot slot, int[] palette, byte[] indices) {
        int[] a = new int[W * H];
        for (int i = 0; i < Math.min(a.length, indices.length); i++) {
            int k = (indices[i] & 255) - 1;
            a[i] = k >= 0 && k < palette.length ? palette[k] : 0;
        }
        return of(slot, a);
    }

    /** 32x32 のアイコン（正面の面を縦横比を保って中央に拡大、最近傍）。持ち物・手の見た目に使う。 */
    public int[] icon() {
        ArmorSlot.Face f = slot.iconFace();
        int s = Drawing.SIZE;
        int[] out = new int[s * s];
        double k = Math.min((double) s / f.w(), (double) s / f.h());
        int dw = (int) Math.round(f.w() * k), dh = (int) Math.round(f.h() * k);
        int ox = (s - dw) / 2, oy = (s - dh) / 2;
        for (int y = 0; y < dh; y++) for (int x = 0; x < dw; x++) {
            int sx = f.x() + Math.min(f.w() - 1, (int) (x / k)), sy = f.y() + Math.min(f.h() - 1, (int) (y / k));
            out[(oy + y) * s + ox + x] = argb[sy * W + sx];
        }
        return out;
    }

    /** 判定用に、この部位の面だけを並べた絵（ARGB, 幅 W 高さ H のまま）を一番近い染料色で数える用途などに。 */
    public boolean onlyColors(java.util.function.IntPredicate allowedRgb) {
        for (int c : argb) if (c != 0 && !allowedRgb.test(c & 0xFFFFFF)) return false;
        return true;
    }

    @Override public boolean equals(Object o) { return o instanceof ArmorSkin s && s.slot == slot && Arrays.equals(s.argb, argb); }
    private int hash; // 中身は変わらないので一度だけ計算（描画で毎フレーム使われる）
    @Override public int hashCode() {
        int h = hash;
        if (h == 0) { h = slot.ordinal() * 31 + Arrays.hashCode(argb); if (h == 0) h = 1; hash = h; }
        return h;
    }
}
