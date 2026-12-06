package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 防具の 3D ビュー（MC 非依存のソフトウェア描画、正投影＋z バッファ）。契約 v5。
 *
 * 座標（ワールド、単位 = 1/16 ブロック = バニラのモデルの 1 画素）: X = 正面から見て右（＝プレイヤーの左手側）、Y = 上、Z = 手前（プレイヤーの正面方向）。
 * 首の付け根が原点。バニラ HumanoidModel の配置: 頭 8x8x8（Y 0..8）、体 8x12x4（Y -12..0）、腕 4x12x4（X ±4..±8, Y -12..0）、
 * 脚 4x12x4（X -3.9..0.1 / -0.1..3.9, Y -24..-12）。バニラのモデル空間（y 下・正面 -z）とは (x, -y, -z) の関係。
 *
 * 面の UV はバニラ ModelPart.Cube と同じ:
 *   前(u+d, v+d)  左上テクセル = 正面から見て左上（プレイヤーの右・上）
 *   右(u, v+d)    プレイヤーの右側面。外から見て左が背中側・右が正面側
 *   左(u+d+w, v+d) プレイヤーの左側面。外から見て左が正面側・右が背中側
 *   後(u+2d+w, v+d) 後ろから見て左上が左上（プレイヤーの左・上）
 *   上(u+d, v)    上から見て、テクスチャの上辺が背中側・下辺が正面側、左がプレイヤーの右
 *   下(u+d+w, v)  テクスチャの上辺が背中側・下辺が正面側、左がプレイヤーの右（下から見ると左右が逆に見える。バニラと同じ）
 * 左腕・左脚は右と同じテクセルを箱の中心で左右反転して使う（バニラの mirror）。
 */
public final class Armor3D {
    public static final int TEX_W = ArmorSlot.W, TEX_H = ArmorSlot.H;

    /** 箱 1 つ（ワールド座標の最小・最大、テクスチャの u,v はバニラ 64x32 の単位）。 */
    private record Box(double x0, double y0, double z0, double x1, double y1, double z1, int u, int v, int w, int h, int d, boolean mirror) {
        Box inflate(double g) { return new Box(x0 - g, y0 - g, z0 - g, x1 + g, y1 + g, z1 + g, u, v, w, h, d, mirror); }
        Box shiftX(double dx) { return new Box(x0 + dx, y0, z0, x1 + dx, y1, z1, u, v, w, h, d, mirror); }
        Box shiftY(double dy) { return new Box(x0, y0 + dy, z0, x1, y1 + dy, z1, u, v, w, h, d, mirror); }
    }

    /** 面 1 枚: 原点 O（テクスチャ領域の左上の角）、U（テクスチャ +u 方向に面の幅ぶん）、V（+v 方向に高さぶん）、テクスチャ領域、陰影。 */
    private record Face(double[] o, double[] uVec, double[] vVec, double[] normal, int tx, int ty, int tw, int th, double shade) {}

    private static Box box(double x0, double y0, double z0, int w, int h, int d, int u, int v, boolean mirror) {
        return new Box(x0, y0, z0, x0 + w, y0 + h, z0 + d, u, v, w, h, d, mirror);
    }

    // バニラ HumanoidModel（ワールド座標に直したもの）
    private static final Box HEAD = box(-4, 0, -4, 8, 8, 8, 0, 0, false);
    private static final Box BODY = box(-4, -12, -2, 8, 12, 4, 16, 16, false);
    private static final Box R_ARM = box(-8, -12, -2, 4, 12, 4, 40, 16, false);
    private static final Box L_ARM = box(4, -12, -2, 4, 12, 4, 40, 16, true);
    private static final Box R_LEG = box(-3.9, -24, -2, 4, 12, 4, 0, 16, false);
    private static final Box L_LEG = box(-0.1, -24, -2, 4, 12, 4, 0, 16, true);
    /** 離すときの距離（モデルの画素）。膨らみ(片側1)を引いてもすき間が十分あり、斜めから内側の面が見える。 */
    private static final double APART_ARM = 5, APART_LEG = 4;

    private static final int CHECK_A = 0xFFE4E4E4, CHECK_B = 0xFFCDCDCD, BODY_COLOR = 0xFF8C8C8C;

    private final ArmorSlot slot;
    private final List<Face> armorFaces = new ArrayList<>();
    private final List<Face> bodyFaces = new ArrayList<>();
    private final double cx, cy, cz, radius;
    private double yaw, pitch, zoom = 1.0;

    // 作業用バッファ（サイズが変わったら作り直す）
    private float[] depth = new float[0];

    public Armor3D(ArmorSlot slot) { this(slot, false); }

    /**
     * apart=true: 腕と脚を体から離して表示する（くっついて隠れる内側の面＝腕の内側・体の側面・脚の内側にも塗れるように）。
     * テクセルの対応は変わらない。着た姿には関係ない（表示だけ）。
     */
    public Armor3D(ArmorSlot slot, boolean apart) {
        this.slot = slot;
        double arm = apart ? APART_ARM : 0, leg = apart ? APART_LEG : 0;
        Box rArm = R_ARM.shiftX(-arm), lArm = L_ARM.shiftX(arm), rLeg = R_LEG.shiftX(-leg).shiftY(-leg), lLeg = L_LEG.shiftX(leg).shiftY(-leg); // 脚は下にも離す（腰の下面・脚の上面のため）
        List<Box> armor = new ArrayList<>();
        switch (slot) {
            case HEAD -> armor.add(HEAD.inflate(1.0));
            case CHEST -> { armor.add(BODY.inflate(1.0)); armor.add(rArm.inflate(1.0)); armor.add(lArm.inflate(1.0)); }
            case LEGS -> { armor.add(BODY.inflate(0.5)); armor.add(rLeg.inflate(0.5)); armor.add(lLeg.inflate(0.5)); }
            case FEET -> { armor.add(rLeg.inflate(1.0)); armor.add(lLeg.inflate(1.0)); }
        }
        for (Box b : armor) addFaces(b, armorFaces);
        for (Box b : new Box[] {HEAD, BODY, rArm, lArm, rLeg, lLeg}) addFaces(b, bodyFaces);
        // 部位全体を囲む球（どの向きでも収まる）
        double mx0 = 1e9, my0 = 1e9, mz0 = 1e9, mx1 = -1e9, my1 = -1e9, mz1 = -1e9;
        for (Box b : armor) {
            mx0 = Math.min(mx0, b.x0); my0 = Math.min(my0, b.y0); mz0 = Math.min(mz0, b.z0);
            mx1 = Math.max(mx1, b.x1); my1 = Math.max(my1, b.y1); mz1 = Math.max(mz1, b.z1);
        }
        cx = (mx0 + mx1) / 2; cy = (my0 + my1) / 2; cz = (mz0 + mz1) / 2;
        double r = 0;
        for (Box b : armor) for (int i = 0; i < 8; i++) {
            double x = (i & 1) == 0 ? b.x0 : b.x1, y = (i & 2) == 0 ? b.y0 : b.y1, z = (i & 4) == 0 ? b.z0 : b.z1;
            r = Math.max(r, Math.sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy) + (z - cz) * (z - cz)));
        }
        radius = r;
    }

    public ArmorSlot slot() { return slot; }

    /** yaw: 0 = 正面、90 = プレイヤーの右側から、180 = 背中。pitch: 正で上から見下ろす（-89..89 に丸める）。zoom 1.0 = 部位全体がちょうど収まる。 */
    public void setView(double yawDeg, double pitchDeg, double zoom) {
        this.yaw = Math.toRadians(yawDeg);
        this.pitch = Math.toRadians(Math.max(-89, Math.min(89, pitchDeg)));
        this.zoom = zoom > 0 && Double.isFinite(zoom) ? zoom : 1.0;
    }

    /**
     * tex: 128x64 の ARGB（ArmorSkin と同じ配置、アルファ 128 未満 = 未塗り）。out: w*h の ARGB（背景 0）。
     * pick: w*h、見えている防具テクセル番号 y*128+x（無ければ -1。null 可）。showBody: 灰色のマネキンも描く（pick は -1）。
     */
    public void render(int[] tex, int w, int h, int[] out, int[] pick, boolean showBody) {
        if (w <= 0 || h <= 0 || out == null || out.length < w * h) return;
        int n = w * h;
        Arrays.fill(out, 0, n, 0);
        boolean doPick = pick != null && pick.length >= n;
        if (doPick) Arrays.fill(pick, 0, n, -1);
        if (depth.length < n) depth = new float[n];
        Arrays.fill(depth, 0, n, Float.NEGATIVE_INFINITY);

        double cyw = Math.cos(yaw), syw = Math.sin(yaw), cp = Math.cos(pitch), sp = Math.sin(pitch);
        double scale = Math.min(w, h) / (2.0 * radius) * zoom;
        // ワールド → 画面: Ry(yaw) の後 Rx(pitch)。画面 x = 右、画面 y = 下、奥行き = 大きいほど手前
        double[] m = {
            cyw, 0, syw,
            syw * sp, cp, -cyw * sp,
            -syw * cp, sp, cyw * cp
        };
        double ox = w / 2.0, oy = h / 2.0;
        if (showBody) for (Face f : bodyFaces) raster(f, null, m, scale, ox, oy, w, h, out, doPick ? pick : null, false);
        for (Face f : armorFaces) raster(f, tex, m, scale, ox, oy, w, h, out, doPick ? pick : null, true);
    }

    private void raster(Face f, int[] tex, double[] m, double scale, double ox, double oy, int w, int h, int[] out, int[] pick, boolean armor) {
        double[] nn = f.normal;
        double nz = m[6] * nn[0] + m[7] * nn[1] + m[8] * nn[2];
        if (nz <= 1e-6) return; // 裏向き
        double px = f.o[0] - cx, py = f.o[1] - cy, pz = f.o[2] - cz;
        double p0x = ox + scale * (m[0] * px + m[1] * py + m[2] * pz);
        double p0y = oy - scale * (m[3] * px + m[4] * py + m[5] * pz);
        double p0z = m[6] * px + m[7] * py + m[8] * pz;
        double[] U = f.uVec, V = f.vVec;
        double ax = scale * (m[0] * U[0] + m[1] * U[1] + m[2] * U[2]), ay = -scale * (m[3] * U[0] + m[4] * U[1] + m[5] * U[2]), az = m[6] * U[0] + m[7] * U[1] + m[8] * U[2];
        double bx = scale * (m[0] * V[0] + m[1] * V[1] + m[2] * V[2]), by = -scale * (m[3] * V[0] + m[4] * V[1] + m[5] * V[2]), bz = m[6] * V[0] + m[7] * V[1] + m[8] * V[2];
        double det = ax * by - ay * bx;
        if (Math.abs(det) < 1e-9) return;
        double minX = Math.min(Math.min(p0x, p0x + ax), Math.min(p0x + bx, p0x + ax + bx));
        double maxX = Math.max(Math.max(p0x, p0x + ax), Math.max(p0x + bx, p0x + ax + bx));
        double minY = Math.min(Math.min(p0y, p0y + ay), Math.min(p0y + by, p0y + ay + by));
        double maxY = Math.max(Math.max(p0y, p0y + ay), Math.max(p0y + by, p0y + ay + by));
        int x0 = Math.max(0, (int) Math.floor(minX)), x1 = Math.min(w - 1, (int) Math.ceil(maxX));
        int y0 = Math.max(0, (int) Math.floor(minY)), y1 = Math.min(h - 1, (int) Math.ceil(maxY));
        if (x0 > x1 || y0 > y1) return;
        // 逆行列: s = ( by*dx - bx*dy)/det, t = (-ay*dx + ax*dy)/det
        double isx = by / det, isy = -bx / det, itx = -ay / det, ity = ax / det;
        final double eps = 1e-4;
        double shade = f.shade;
        int tw = f.tw, th = f.th;
        for (int y = y0; y <= y1; y++) {
            double dy = y + 0.5 - p0y;
            double dx0 = x0 + 0.5 - p0x;
            double s = isx * dx0 + isy * dy, t = itx * dx0 + ity * dy;
            for (int x = x0; x <= x1; x++, s += isx, t += itx) {
                if (s < -eps || s > 1 + eps || t < -eps || t > 1 + eps) continue;
                int i = y * w + x;
                float z = (float) (p0z + s * az + t * bz);
                if (z <= depth[i]) continue;
                int col, texel = -1;
                if (armor) {
                    int u = Math.min(tw - 1, Math.max(0, (int) (s * tw))), v = Math.min(th - 1, Math.max(0, (int) (t * th)));
                    int tx = f.tx + u, ty = f.ty + v;
                    texel = ty * TEX_W + tx;
                    int c = tex != null && texel < tex.length ? tex[texel] : 0;
                    col = (c >>> 24) >= 128 ? (0xFF000000 | (c & 0xFFFFFF)) : (((tx + ty) & 1) == 0 ? CHECK_A : CHECK_B);
                } else {
                    col = BODY_COLOR;
                }
                depth[i] = z;
                out[i] = shadeColor(col, shade);
                if (pick != null) pick[i] = texel;
            }
        }
    }

    private static int shadeColor(int c, double k) {
        int r = (int) (((c >> 16) & 255) * k), g = (int) (((c >> 8) & 255) * k), b = (int) ((c & 255) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    /** バニラ ModelPart.Cube の 6 面（ワールド座標）。テクスチャは 2 倍（128x64）。 */
    private static void addFaces(Box b, List<Face> out) {
        double X = b.x1 - b.x0, Y = b.y1 - b.y0, Z = b.z1 - b.z0;
        int s = ArmorSlot.SCALE, u = b.u * s, v = b.v * s, w = b.w * s, h = b.h * s, d = b.d * s;
        double[] right = {X, 0, 0}, down = {0, -Y, 0}, toFront = {0, 0, Z}, toBack = {0, 0, -Z}, left = {-X, 0, 0};
        // 前: 左上 = (x0, 上, 前)
        add(out, b, new double[]{b.x0, b.y1, b.z1}, right, down, u + d, v + d, w, h, 0.8);
        // 右（プレイヤーの右 = x0 側）: 左上 = (x0, 上, 後)、u は正面へ
        add(out, b, new double[]{b.x0, b.y1, b.z0}, toFront, down, u, v + d, d, h, 0.6);
        // 左（x1 側）: 左上 = (x1, 上, 前)、u は背中へ
        add(out, b, new double[]{b.x1, b.y1, b.z1}, toBack, down, u + d + w, v + d, d, h, 0.6);
        // 後: 左上 = (x1, 上, 後)、u は x0 へ
        add(out, b, new double[]{b.x1, b.y1, b.z0}, left, down, u + 2 * d + w, v + d, w, h, 0.8);
        // 上: 左上 = (x0, 上, 後)、v は正面へ
        add(out, b, new double[]{b.x0, b.y1, b.z0}, right, toFront, u + d, v, w, d, 1.0);
        // 下: 左上 = (x0, 下, 後)、v は正面へ
        add(out, b, new double[]{b.x0, b.y0, b.z0}, right, toFront, u + d + w, v, w, d, 0.5);
        // 下の面は上の面と同じ軸の取り方なので V×U が上を向いてしまう → 外向き（下）に直す（直さないと下から見えない）
        double[] nb = out.get(out.size() - 1).normal();
        nb[0] = -nb[0]; nb[1] = -nb[1]; nb[2] = -nb[2];
    }

    private static void add(List<Face> out, Box b, double[] o, double[] uv, double[] vv, int tx, int ty, int tw, int th, double shade) {
        double[] O = o.clone(), U = uv.clone(), V = vv.clone();
        if (b.mirror) { // 箱の中心で左右反転（バニラの mirror）
            O[0] = b.x0 + b.x1 - O[0];
            U[0] = -U[0];
            V[0] = -V[0];
        }
        // 外向き法線 = V × U（反転した箱は向きが逆になるので符号を戻す）
        double[] n = {V[1] * U[2] - V[2] * U[1], V[2] * U[0] - V[0] * U[2], V[0] * U[1] - V[1] * U[0]};
        if (b.mirror) { n[0] = -n[0]; n[1] = -n[1]; n[2] = -n[2]; }
        double len = Math.sqrt(n[0] * n[0] + n[1] * n[1] + n[2] * n[2]);
        n[0] /= len; n[1] /= len; n[2] /= len;
        out.add(new Face(O, U, V, n, tx, ty, tw, th, shade));
    }
}
