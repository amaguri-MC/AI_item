package dev.pixelforge.core;

/**
 * 手に持った時の見た目の調整（見た目だけ。強さには関係しない）。
 * rot: 画面内の回転（度、-180..180、15 刻みに丸める。正 = 時計回り）。flip: 左右反転。
 * scale: 大きさ（0.5..2.0）。dx, dy: 位置（アイテムの画素 1/16 ブロック単位、-8..8。dx 正 = 右、dy 正 = 上）。
 * 適用順（render と canvas のプレビューで同じ）: 握る点を中心に 反転 → 回転 → 拡大 → 平行移動。
 */
public record HeldPose(int rot, boolean flip, float scale, float dx, float dy) {
    public static final HeldPose DEFAULT = new HeldPose(0, false, 1f, 0f, 0f);

    public HeldPose {
        rot = Math.round(Math.max(-180, Math.min(180, rot)) / 15f) * 15;
        scale = Float.isFinite(scale) ? Math.max(0.5f, Math.min(2.0f, scale)) : 1f;
        dx = Float.isFinite(dx) ? Math.max(-8f, Math.min(8f, dx)) : 0f;
        dy = Float.isFinite(dy) ? Math.max(-8f, Math.min(8f, dy)) : 0f;
    }

    public boolean isDefault() { return equals(DEFAULT); }

    /** 保存用 "rot,flip,scale,dx,dy"。 */
    public String encode() { return rot + "," + (flip ? 1 : 0) + "," + scale + "," + dx + "," + dy; }

    public static HeldPose decode(String s) {
        try {
            String[] p = s.split(",");
            return new HeldPose(Integer.parseInt(p[0]), "1".equals(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4]));
        } catch (RuntimeException e) { return DEFAULT; }
    }
}
