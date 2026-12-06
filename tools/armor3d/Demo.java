import dev.pixelforge.core.Armor3D;
import dev.pixelforge.core.ArmorSlot;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * Armor3D の見本。4 部位 × 4 方向（前・右・後・斜め上）を out/<部位>_<方向>.png に書く（compose.py が preview.png に並べる）。
 * 面ごとに色を変え、向きが分かる文字を塗る: 前=F 後=J 右=R 左=L 上=P 下=7（どれも上下左右が非対称）。
 * 正しければ: 前から F、後ろから J、右から R、上から P が正しい向きで読める（左腕・左脚はバニラどおり鏡像）。
 * 使い方: javac -d /tmp/a3 ../../core/src/dev/pixelforge/core/*.java Demo.java && java -cp /tmp/a3 Demo out
 */
public class Demo {
    static final String[] FONT_F = {"###", "#..", "##.", "#..", "#.."};
    static final String[] FONT_J = {"..#", "..#", "..#", "#.#", ".#."};
    static final String[] FONT_R = {"##.", "#.#", "##.", "#.#", "#.#"};
    static final String[] FONT_L = {"#..", "#..", "#..", "#..", "###"};
    static final String[] FONT_P = {"##.", "#.#", "##.", "#..", "#.."};
    static final String[] FONT_7 = {"###", "..#", ".#.", ".#.", ".#."};

    public static void main(String[] args) throws Exception {
        File dir = new File(args.length > 0 ? args[0] : "out");
        dir.mkdirs();
        String[] viewNames = {"front", "right", "back", "top"};
        double[][] views = {{0, 0}, {90, 0}, {180, 0}, {35, 50}};
        for (ArmorSlot sl : ArmorSlot.values()) {
            int[] tex = texture(sl);
            Armor3D a = new Armor3D(sl);
            for (int v = 0; v < views.length; v++) {
                a.setView(views[v][0], views[v][1], 1.0);
                int[] out = new int[256 * 256];
                a.render(tex, 256, 256, out, new int[256 * 256], true);
                BufferedImage img = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
                img.setRGB(0, 0, 256, 256, out, 0, 256);
                ImageIO.write(img, "png", new File(dir, sl.name().toLowerCase() + "_" + viewNames[v] + ".png"));
            }
        }
        System.out.println("wrote " + dir);
    }

    static int[] texture(ArmorSlot sl) {
        int[] t = new int[ArmorSlot.W * ArmorSlot.H];
        for (ArmorSlot.Face f : sl.faces()) {
            int bg, fg; String[] glyph;
            switch (f.side()) {
                case "前" -> { bg = 0xFFE05050; glyph = FONT_F; }
                case "後" -> { bg = 0xFF5070E0; glyph = FONT_J; }
                case "右" -> { bg = 0xFF50C050; glyph = FONT_R; }
                case "左" -> { bg = 0xFFE0C040; glyph = FONT_L; }
                case "上" -> { bg = 0xFFFFFFFF; glyph = FONT_P; }
                default -> { bg = 0xFF9050C0; glyph = FONT_7; }
            }
            fg = 0xFF202020;
            for (int y = 0; y < f.h(); y++) for (int x = 0; x < f.w(); x++) t[(f.y() + y) * ArmorSlot.W + f.x() + x] = bg;
            // 左上の 1 テクセルに白い印（向きの確認用）
            t[f.y() * ArmorSlot.W + f.x()] = 0xFFFFFFFF;
            int k = Math.max(1, Math.min((f.w() - 2) / 3, (f.h() - 2) / 5));
            int gx = f.x() + (f.w() - 3 * k) / 2, gy = f.y() + (f.h() - 5 * k) / 2;
            for (int y = 0; y < 5 * k; y++) for (int x = 0; x < 3 * k; x++)
                if (glyph[y / k].charAt(x / k) == '#') t[(gy + y) * ArmorSlot.W + gx + x] = fg;
        }
        return t;
    }
}
