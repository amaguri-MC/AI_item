package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.List;

/**
 * 防具の部位と、防具テクスチャ（バニラの 64x32 を 2 倍にした 128x64）の中で描ける面。
 * 面の並びはバニラの箱 UV（上・下・右・前・左・後）。HEAD/CHEST/FEET はバニラの防具1枚目、LEGS は2枚目（レギンス）と同じ配置。
 */
public enum ArmorSlot {
    HEAD("頭"), CHEST("胴"), LEGS("脚"), FEET("足");

    public static final int W = 128, H = 64, SCALE = 2;

    /** 面: 日本語名・位置・大きさ（128x64 の画素）。 */
    public record Face(String part, String side, int x, int y, int w, int h) {
        public boolean contains(int px, int py) { return px >= x && py >= y && px < x + w && py < y + h; }
    }

    private final String label;
    ArmorSlot(String label) { this.label = label; }
    public String label() { return label; }

    /** バニラの箱 UV（u,v と幅・高さ・奥行き）を 2 倍して 6 面に分ける。 */
    private static void box(List<Face> out, String part, int u, int v, int w, int h, int d) {
        u *= SCALE; v *= SCALE; w *= SCALE; h *= SCALE; d *= SCALE;
        out.add(new Face(part, "上", u + d, v, w, d));
        out.add(new Face(part, "下", u + d + w, v, w, d));
        out.add(new Face(part, "右", u, v + d, d, h));
        out.add(new Face(part, "前", u + d, v + d, w, h));
        out.add(new Face(part, "左", u + d + w, v + d, d, h));
        out.add(new Face(part, "後", u + d + w + d, v + d, w, h));
    }

    /** この部位で描ける面の一覧。 */
    public List<Face> faces() {
        List<Face> f = new ArrayList<>();
        switch (this) {
            case HEAD -> box(f, "頭", 0, 0, 8, 8, 8);
            case CHEST -> { box(f, "体", 16, 16, 8, 12, 4); box(f, "腕", 40, 16, 4, 12, 4); }
            case LEGS -> { box(f, "腰", 16, 16, 8, 12, 4); box(f, "脚", 0, 16, 4, 12, 4); }
            case FEET -> box(f, "足", 0, 16, 4, 12, 4);
        }
        return f;
    }

    /** (x,y) がこの部位の描ける面の中か。 */
    public boolean paintable(int x, int y) {
        for (Face fc : faces()) if (fc.contains(x, y)) return true;
        return false;
    }

    /** アイコンに使う面（正面）。CHEST=体の前、LEGS=脚の前、他は最初の「前」。 */
    public Face iconFace() {
        String part = switch (this) { case HEAD -> "頭"; case CHEST -> "体"; case LEGS -> "脚"; case FEET -> "足"; };
        for (Face fc : faces()) if (fc.part().equals(part) && fc.side().equals("前")) return fc;
        return faces().get(0);
    }
}
