import dev.pixelforge.core.HeldPose;
import dev.pixelforge.core.HeldPreview;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * HeldPreview の見本。剣の形（左下=茶色の柄、右上=赤い切っ先、刃の左上側に黄色の目印）を
 * 既定・回転45・反転・大きさ1.5・位置ずらし の 5 通りで描き、out/held_<w>x<h>_<n>.png（96x96 と 160x90、黒背景） に書く（held_compose.py が並べる）。
 * 使い方: javac -d /tmp/hp ../../core/src/dev/pixelforge/core/*.java HeldDemo.java && java -cp /tmp/hp HeldDemo /tmp/hpout
 */
public class HeldDemo {
    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "out");
        dir.mkdirs();
        int[] sword = sword();
        HeldPose[] poses = {
            HeldPose.DEFAULT,
            new HeldPose(45, false, 1f, 0f, 0f),
            new HeldPose(0, true, 1f, 0f, 0f),
            new HeldPose(0, false, 1.5f, 0f, 0f),
            new HeldPose(0, false, 1f, 6f, 6f),
        };
        int[][] sizes = {{96, 96}, {160, 90}};
        for (int[] sz : sizes) for (int i = 0; i < poses.length; i++) {
            int w = sz[0], h = sz[1];
            int[] out = new int[w * h];
            HeldPreview.render(sword, poses[i], w, h, 0xFF000000, out);
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            img.setRGB(0, 0, w, h, out, 0, w);
            ImageIO.write(img, "png", new File(dir, "held_" + w + "x" + h + "_" + i + ".png"));
        }
        System.out.println("wrote " + dir);
    }

    static int[] sword() {
        int[] a = new int[32 * 32];
        for (int i = 0; i < 32; i++) {
            int x = i, y = 31 - i; // 左下 → 右上
            for (int t = -1; t <= 1; t++) {
                int xx = x + t, yy = y;
                if (xx < 0 || xx > 31) continue;
                int col = i < 8 ? 0xFF835432 : (i > 26 ? 0xFFB02E26 : 0xFFD0D0D8);
                a[yy * 32 + xx] = col;
            }
        }
        // 鍔（柄と刃の境、斜めに直交）
        for (int k = -4; k <= 4; k++) { int x = 8 + k, y = 31 - 8 + k; if (x >= 0 && x < 32 && y >= 0 && y < 32) a[y * 32 + x] = 0xFF474F52; }
        // 刃の左上側の目印（向き確認用）
        for (int k = 14; k < 20; k++) { int x = k - 2, y = 31 - k - 2; a[y * 32 + x] = 0xFFFED83D; }
        return a;
    }
}
