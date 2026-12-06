package dev.pixelforge.core;

/** 絵の上手さ（鑑定ランク）。点数は内部だけで、プレイヤーにはランクだけ見せる。 */
public enum Rank {
    D("落書き", 4, 1, 1, 60, 3, 0x9D9D97),
    C("ふつう", 5, 2, 2, 150, 5, 0xFFFFFF),
    B("上手", 7, 3, 2, 500, 8, 0x55FF55),
    A("達人", 9, 3, 3, 1200, 11, 0x55AAFF),
    S("神絵", 11, 3, 3, 2000, 14, 0xFFAA00);

    private final String label;
    private final int damageCap, maxEffects, maxPower, durability, budget, color;

    Rank(String label, int damageCap, int maxEffects, int maxPower, int durability, int budget, int color) {
        this.label = label; this.damageCap = damageCap; this.maxEffects = maxEffects; this.maxPower = maxPower;
        this.durability = durability; this.budget = budget; this.color = color;
    }

    /** 0-19 D / 20-44 C / 45-69 B / 70-89 A / 90-100 S（範囲外は丸める）。 */
    public static Rank of(int quality) {
        if (quality >= 90) return S;
        if (quality >= 70) return A;
        if (quality >= 45) return B;
        if (quality >= 20) return C;
        return D;
    }

    public String label() { return label; }
    public int damageCap() { return damageCap; }
    public int maxEffects() { return maxEffects; }
    public int maxPower() { return maxPower; }
    public int durability() { return durability; }
    public int budget() { return budget; }
    /** 表示色 0xRRGGBB。 */
    public int color() { return color; }

    /** 防具の防御力（ユーザー承認の表: D=革 1/3/2/1 … S=4/9/7/4）。 */
    public int armor(ArmorSlot slot) {
        int[][] t = {{1, 3, 2, 1}, {2, 5, 4, 1}, {2, 6, 5, 2}, {3, 8, 6, 3}, {4, 9, 7, 4}};
        return t[ordinal()][slot.ordinal()];
    }

    /** 防具強度（D〜B 0、A 2、S 3）。 */
    public double toughness() { return switch (this) { case A -> 2.0; case S -> 3.0; default -> 0.0; }; }
}
