import dev.pixelforge.item.ProjectileArt;
import dev.pixelforge.item.ProjectileArt.Look;
import dev.pixelforge.item.ProjectileArt.Style;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** 弾の絵を並べて tools/item/projectiles.png に書く。
 *  javac -d /tmp/gp -sourcepath src/item/main/java:src/core/java src/item/main/java/dev/pixelforge/item/ProjectileArt.java tools/item/GenProjectiles.java
 *  java -cp /tmp/gp GenProjectiles tools/item/projectiles.png */
public class GenProjectiles {
	public static void main(String[] a) throws Exception {
		Look[] looks = {
			new Look(Style.FIRE, 0), new Look(Style.FREEZE, 0), new Look(Style.POISON, 0), new Look(Style.LIGHTNING, 0), new Look(Style.EXPLOSION, 0),
			new Look(Style.ORB, 0xFFF2A0), new Look(Style.ORB, 0xFF8FA3), new Look(Style.ORB, 0xCFE8FF), new Look(Style.ORB, 0xB02E26) };
		int S = 4, W = 32 * S;
		BufferedImage img = new BufferedImage(W * looks.length, W, BufferedImage.TYPE_INT_ARGB);
		for (int i = 0; i < looks.length; i++) {
			int[] px = ProjectileArt.sprite(looks[i]);
			for (int y = 0; y < W; y++) for (int x = 0; x < W; x++) {
				int c = px[(y / S) * 32 + x / S];
				img.setRGB(i * W + x, y, c == 0 ? 0xFF3A3F4C : c);
			}
		}
		ImageIO.write(img, "png", new File(a[0]));
	}
}
