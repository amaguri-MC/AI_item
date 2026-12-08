package dev.pixelforge.core;

import java.util.Arrays;

/**
 * 一人称の右手で持った見た目の簡易プレビュー（MC 非依存）。契約 v6 の HeldPose を掛けた結果を、キャンバス等で見せる用。
 *
 * バニラの一人称の手の描き方をそのまま追う（透視・カメラは原点から -Z を見る）:
 *   ItemInHandRenderer の腕の位置 translate(0.56, -0.52, -0.72)
 *   → item/handheld の firstperson_righthand（translation [1.13, 3.2, 1.13]/16、rotation XYZ [0, -90, 25]、scale 0.68）
 *   → モデルの translate(-0.5, -0.5, -0.5) → HeldPose（絵の中心基準、反転→回転→拡大→移動。render と同じ）
 *   → 32x32 の絵（x = 画素/32、y = 1 - 画素/32、厚み 7.5/16..8.5/16）
 * バニラは物を持つと腕を描かないが、分かりやすさのため、画面右下から握る位置へ伸びる肌色の腕と拳を描く（拳の位置は HeldPose に動かされない）。
 * 画角: 実機の画面全体ではなく「一人称の右下の手元」を切り取る。既定の持ち方の絵と拳を囲む四角（を 1.45 倍に広げた範囲）を、
 * 出力の縦横比に関係なく枠の中央に収める（大きさ 1.5・位置ずらしでも大きくは外れない）。向き・回転方向は実機の一人称と同じ。
 */
public final class HeldPreview {
    private HeldPreview() {}

    private static final int SKIN = 0xFFC89A72, SKIN_DARK = 0xFFA87C58, SKIN_LIGHT = 0xFFDDB089;
    /** 握る位置（絵のモデル座標、handheld の柄の辺り）。 */
    private static final double GRIP_X = 0.22, GRIP_Y = 0.22;

    /** itemArgb32x32: 32x32 の ARGB（アルファ 128 未満=透明）。pose: null なら既定。bg: 背景色（0=透明）。out: w*h。 */
    public static void render(int[] itemArgb32x32, HeldPose pose, int w, int h, int bg, int[] out) {
        if (w <= 0 || h <= 0 || out == null || out.length < w * h) return;
        Arrays.fill(out, 0, w * h, bg);
        HeldPose p = pose == null ? HeldPose.DEFAULT : pose;
        Ctx c = new Ctx(w, h, out);

        // 腕（握る位置へ画面右下から）。握る位置は既定の持ち方で決める
        double[] grip = view(GRIP_X, GRIP_Y, 0.5, HeldPose.DEFAULT);
        drawArmScreen(c, grip);

        // アイテム: 遠い方の面（暗く）→ 近い方の面
        if (itemArgb32x32 != null) {
            double zb = 7.5 / 16, zf = 8.5 / 16;
            double db = view(0.5, 0.5, zb, p)[2], df = view(0.5, 0.5, zf, p)[2];
            double far = db < df ? zb : zf, near = db < df ? zf : zb;
            drawPicture(c, itemArgb32x32, p, far, 0.6);
            drawPicture(c, itemArgb32x32, p, near, 1.0);
        }
        // 拳（握っている見た目）
        drawFist(c, grip);
    }

    // ---- 変換 ----

    /** 絵のモデル座標 (x, y, z) → ビュー座標（カメラ原点、-Z が奥）。 */
    static double[] view(double x, double y, double z, HeldPose p) {
        // HeldPose（中心 0.5 基準）: 反転 → 回転（表から見て時計回りが正 = Z 軸まわり -rot）→ 拡大 → 移動
        double px = x - 0.5, py = y - 0.5, pz = z - 0.5;
        if (p.flip()) px = -px;
        double a = Math.toRadians(-p.rot()), ca = Math.cos(a), sa = Math.sin(a);
        double rx = px * ca - py * sa, ry = px * sa + py * ca;
        px = rx * p.scale() + p.dx() / 16.0; py = ry * p.scale() + p.dy() / 16.0; pz = pz * p.scale();
        // translate(-0.5) を戻した点がちょうど (px,py,pz)（中心 0.5 を足して引く）
        // firstperson_righthand: scale 0.68 → rotation XYZ(0,-90,25) → translation
        px *= 0.68; py *= 0.68; pz *= 0.68;
        double[] v = rotXYZ(px, py, pz, 0, -90, 25);
        v[0] += 1.13 / 16; v[1] += 3.2 / 16; v[2] += 1.13 / 16;
        // 腕の位置（右手）
        v[0] += 0.56; v[1] += -0.52; v[2] += -0.72;
        return v;
    }

    /** JOML rotationXYZ と同じ（M = Rx * Ry * Rz、点には Rz → Ry → Rx の順）。 */
    static double[] rotXYZ(double x, double y, double z, double degX, double degY, double degZ) {
        double c = Math.cos(Math.toRadians(degZ)), s = Math.sin(Math.toRadians(degZ));
        double x1 = x * c - y * s, y1 = x * s + y * c, z1 = z;
        c = Math.cos(Math.toRadians(degY)); s = Math.sin(Math.toRadians(degY));
        double x2 = x1 * c + z1 * s, z2 = -x1 * s + z1 * c, y2 = y1;
        c = Math.cos(Math.toRadians(degX)); s = Math.sin(Math.toRadians(degX));
        double y3 = y2 * c - z2 * s, z3 = y2 * s + z2 * c;
        return new double[]{x2, y3, z3};
    }

    /** 既定の絵と拳を囲む四角に対する枠の余白（大きさ 1.5・位置ずらし用）。 */
    private static final double MARGIN = 1.45;
    /** 切り取り範囲の中心を置く位置（枠に対する割合）。絵の見える部分が中央〜右下に来るよう少し右下へ。 */
    private static final double ANCHOR_X = 0.62, ANCHOR_Y = 0.55;
    /** 切り取る範囲（透視投影した面の座標 u = x/-z, v = y/-z）: 中心と一辺。既定の持ち方から一度だけ求める。 */
    private static final double CROP_U, CROP_V, CROP_SPAN;
    static {
        double u0 = 1e9, u1 = -1e9, v0 = 1e9, v1 = -1e9;
        // 既定の絵の四隅（表と裏）と、拳の周り
        double k = 1.0;
        for (int i = 0; i < 8; i++) {
            double x = 0.5 + ((i & 1) == 0 ? -0.5 : 0.5) * k, y = 0.5 + ((i & 2) == 0 ? -0.5 : 0.5) * k, z = (i & 4) == 0 ? 7.5 / 16 : 8.5 / 16;
            double[] v = view(x, y, z, HeldPose.DEFAULT);
            double pu = v[0] / -v[2], pv = v[1] / -v[2];
            u0 = Math.min(u0, pu); u1 = Math.max(u1, pu); v0 = Math.min(v0, pv); v1 = Math.max(v1, pv);
        }
        double[] g = view(GRIP_X, GRIP_Y, 0.5, HeldPose.DEFAULT);
        for (int i = 0; i < 4; i++) {
            double pu = (g[0] + ((i & 1) == 0 ? -0.08 : 0.08)) / -g[2], pv = (g[1] + ((i & 2) == 0 ? -0.08 : 0.08)) / -g[2];
            u0 = Math.min(u0, pu); u1 = Math.max(u1, pu); v0 = Math.min(v0, pv); v1 = Math.max(v1, pv);
        }
        CROP_U = (u0 + u1) / 2; CROP_V = (v0 + v1) / 2; CROP_SPAN = Math.max(u1 - u0, v1 - v0) * MARGIN;
    }

    private static final class Ctx {
        final int w, h; final int[] out; final double k;
        Ctx(int w, int h, int[] out) { this.w = w; this.h = h; this.out = out; this.k = Math.min(w, h) / CROP_SPAN; }
        /** ビュー座標 → 画面（x 右・y 下）。カメラの後ろは NaN。 */
        double sx(double[] v) { return v[2] >= -1e-3 ? Double.NaN : w * ANCHOR_X + (v[0] / -v[2] - CROP_U) * k; }
        double sy(double[] v) { return v[2] >= -1e-3 ? Double.NaN : h * ANCHOR_Y - (v[1] / -v[2] - CROP_V) * k; }
    }

    // ---- 描画 ----

    private static void drawPicture(Ctx c, int[] img, HeldPose p, double z, double shade) {
        int n = Drawing.SIZE;
        // 格子点を先に投影（33x33）
        double[] gx = new double[(n + 1) * (n + 1)], gy = new double[(n + 1) * (n + 1)];
        for (int j = 0; j <= n; j++) for (int i = 0; i <= n; i++) {
            double[] v = view(i / (double) n, 1.0 - j / (double) n, z, p);
            gx[j * (n + 1) + i] = c.sx(v); gy[j * (n + 1) + i] = c.sy(v);
        }
        for (int ty = 0; ty < n; ty++) for (int tx = 0; tx < n; tx++) {
            int k = ty * n + tx;
            int col = k < img.length ? img[k] : 0;
            if ((col >>> 24) < 128) continue;
            int a = ty * (n + 1) + tx, b = a + 1, d = a + n + 1, e = d + 1;
            fillQuad(c, gx[a], gy[a], gx[b], gy[b], gx[e], gy[e], gx[d], gy[d], shadeColor(col, shade));
        }
    }

    /** 腕: 握る位置から枠の右下の外へ伸びる、太さ一定の帯（画面上で描く。陰の側を少し暗く）。 */
    private static void drawArmScreen(Ctx c, double[] grip) {
        double gx = c.sx(grip), gy = c.sy(grip);
        if (!Double.isFinite(gx) || !Double.isFinite(gy)) return;
        double ex = c.w + 0.25 * Math.min(c.w, c.h), ey = c.h + 0.45 * Math.min(c.w, c.h);
        double dx = ex - gx, dy = ey - gy, len = Math.hypot(dx, dy);
        if (len < 1e-6) return;
        double r = 0.07 * Math.min(c.w, c.h), nx = -dy / len * r, ny = dx / len * r;
        fillQuad(c, gx - nx, gy - ny, gx, gy, ex, ey, ex - nx, ey - ny, SKIN_LIGHT);
        fillQuad(c, gx, gy, gx + nx, gy + ny, ex + nx, ey + ny, ex, ey, SKIN_DARK);
    }

    private static void drawFist(Ctx c, double[] g) {
        double r = 0.055;
        // 箱の見える 3 面（手前・上・左）を大まかに
        double[][] front = {{g[0] - r, g[1] - r, g[2] + r}, {g[0] + r, g[1] - r, g[2] + r}, {g[0] + r, g[1] + r * 0.6, g[2] + r}, {g[0] - r, g[1] + r * 0.6, g[2] + r}};
        double[][] top = {{g[0] - r, g[1] + r * 0.6, g[2] + r}, {g[0] + r, g[1] + r * 0.6, g[2] + r}, {g[0] + r, g[1] + r * 0.6, g[2] - r}, {g[0] - r, g[1] + r * 0.6, g[2] - r}};
        double[][] left = {{g[0] - r, g[1] - r, g[2] - r}, {g[0] - r, g[1] - r, g[2] + r}, {g[0] - r, g[1] + r * 0.6, g[2] + r}, {g[0] - r, g[1] + r * 0.6, g[2] - r}};
        fillPoly(c, left, SKIN_DARK);
        fillPoly(c, top, SKIN_LIGHT);
        fillPoly(c, front, SKIN);
    }

    private static double[] add(double[] a, double[] b) { return new double[]{a[0] + b[0], a[1] + b[1], a[2] + b[2]}; }

    private static void fillPoly(Ctx c, double[][] pts, int col) {
        fillQuad(c, c.sx(pts[0]), c.sy(pts[0]), c.sx(pts[1]), c.sy(pts[1]), c.sx(pts[2]), c.sy(pts[2]), c.sx(pts[3]), c.sy(pts[3]), col);
    }

    /** 凸四角形を塗る（画素の中心が中に入るか。向きはどちらでも可）。 */
    static void fillQuad(Ctx c, double x0, double y0, double x1, double y1, double x2, double y2, double x3, double y3, int col) {
        double[] xs = {x0, x1, x2, x3}, ys = {y0, y1, y2, y3};
        double minX = 1e18, maxX = -1e18, minY = 1e18, maxY = -1e18;
        for (int i = 0; i < 4; i++) {
            if (!Double.isFinite(xs[i]) || !Double.isFinite(ys[i])) return;
            minX = Math.min(minX, xs[i]); maxX = Math.max(maxX, xs[i]); minY = Math.min(minY, ys[i]); maxY = Math.max(maxY, ys[i]);
        }
        int ix0 = Math.max(0, (int) Math.floor(minX)), ix1 = Math.min(c.w - 1, (int) Math.ceil(maxX));
        int iy0 = Math.max(0, (int) Math.floor(minY)), iy1 = Math.min(c.h - 1, (int) Math.ceil(maxY));
        if (ix0 > ix1 || iy0 > iy1) return;
        // 面積の符号で向きをそろえる
        double area = 0;
        for (int i = 0; i < 4; i++) { int j = (i + 1) % 4; area += xs[i] * ys[j] - xs[j] * ys[i]; }
        if (Math.abs(area) < 1e-9) return;
        double sg = area > 0 ? 1 : -1;
        for (int y = iy0; y <= iy1; y++) {
            double py = y + 0.5;
            for (int x = ix0; x <= ix1; x++) {
                double px = x + 0.5;
                boolean in = true;
                for (int i = 0; i < 4 && in; i++) {
                    int j = (i + 1) % 4;
                    double e = (xs[j] - xs[i]) * (py - ys[i]) - (ys[j] - ys[i]) * (px - xs[i]);
                    if (e * sg < -1e-9) in = false;
                }
                if (in) c.out[y * c.w + x] = col;
            }
        }
    }

    private static int shadeColor(int c, double k) {
        int r = (int) (((c >> 16) & 255) * k), g = (int) (((c >> 8) & 255) * k), b = (int) ((c & 255) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
