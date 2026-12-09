package dev.pixelforge.core;

/**
 * 手に持った時の見た目の調整（見た目だけ。強さには関係しない）。
 * rot: 画面内の回転（度、-180..180、15 刻みに丸める。正 = 時計回り）。flip: 左右反転。
 * scale: 大きさ（0.5..2.0）。dx, dy: 位置（アイテムの画素 1/16 ブロック単位、-8..8。dx 正 = 右、dy 正 = 上）。
 * dz: 絵の面に垂直な方向の位置（-8..8、1/16 ブロック）。正面から見たプレイヤーの左右の移動に使う（絵の面は正面からは縁に見えるため）。
 * tilt: 左右の傾き（度、-180..180、15 刻み）。正面から見て奥行きの軸まわり（rot は正面からは前後に倒れる回転になるので、それと別の軸）。正 = 正面から見て時計回り（先端が右へ倒れる）。
 * twist: ひねり（度、-180..180、15 刻み）。正面から見て縦向きの軸まわり。正 = 正面から見て右へ向きを変える。
 * 適用順（render と canvas のプレビューで同じ）: 握る点を中心に 反転 → 回転(rot) → 傾き(tilt) → ひねり(twist) → 拡大 → 平行移動（dx, dy, dz）。
 */
public record HeldPose(int rot, boolean flip, float scale, float dx, float dy, float dz, int tilt, int twist) {
    public static final HeldPose DEFAULT = new HeldPose(0, false, 1f, 0f, 0f, 0f, 0, 0);

    public HeldPose(int rot, boolean flip, float scale, float dx, float dy) { this(rot, flip, scale, dx, dy, 0f, 0, 0); }
    public HeldPose(int rot, boolean flip, float scale, float dx, float dy, float dz) { this(rot, flip, scale, dx, dy, dz, 0, 0); }

    public HeldPose {
        tilt = Math.round(Math.max(-180, Math.min(180, tilt)) / 15f) * 15;
        twist = Math.round(Math.max(-180, Math.min(180, twist)) / 15f) * 15;
        dz = Float.isFinite(dz) ? Math.max(-8f, Math.min(8f, dz)) : 0f;
        rot = Math.round(Math.max(-180, Math.min(180, rot)) / 15f) * 15;
        scale = Float.isFinite(scale) ? Math.max(0.5f, Math.min(2.0f, scale)) : 1f;
        dx = Float.isFinite(dx) ? Math.max(-8f, Math.min(8f, dx)) : 0f;
        dy = Float.isFinite(dy) ? Math.max(-8f, Math.min(8f, dy)) : 0f;
    }

    public boolean isDefault() { return equals(DEFAULT); }

    /** 保存用 "rot,flip,scale,dx,dy"。 */
    public String encode() { return rot + "," + (flip ? 1 : 0) + "," + scale + "," + dx + "," + dy + "," + dz + "," + tilt + "," + twist; }

    public static HeldPose decode(String s) {
        try {
            String[] p = s.split(",");
            return new HeldPose(Integer.parseInt(p[0]), "1".equals(p[1]), Float.parseFloat(p[2]), Float.parseFloat(p[3]), Float.parseFloat(p[4]),
                p.length > 5 ? Float.parseFloat(p[5]) : 0f, // 古い保存（5・6 項目）も読める
                p.length > 7 ? Integer.parseInt(p[6]) : 0, p.length > 7 ? Integer.parseInt(p[7]) : 0);
        } catch (RuntimeException e) { return DEFAULT; }
    }
}
