package dev.pixelforge.judge;

import dev.pixelforge.core.ArmorSkin;
import dev.pixelforge.core.ArmorSlot;
import dev.pixelforge.core.Palette;
import java.util.TreeSet;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/** 自前の小さな PNG エンコーダ（8bit RGB、フィルタなし）。MC非依存。 */
public final class PngEncoder {
	private PngEncoder() {}

	/** 絵に描かれていない場所は薄いグレーの市松（染料のどの色とも違う）で塗る。 */
	public static final int EMPTY_A = 0xD8D8D8, EMPTY_B = 0xC8C8C8;

	/** 32x32 の絵（-1=透明, 0..15）を scale 倍にして PNG にする。 */
	public static byte[] fromDrawing(byte[] pixels, int size, int scale) {
		int w = size * scale;
		int[] rgb = new int[w * w];
		for (int y = 0; y < w; y++) {
			for (int x = 0; x < w; x++) {
				int px = x / scale, py = y / scale;
				int v = pixels[py * size + px];
				if (v >= 0 && v < 16) rgb[y * w + x] = Palette.RGB[v];
				else rgb[y * w + x] = ((px + py) & 1) == 0 ? EMPTY_A : EMPTY_B;
			}
		}
		return encodeRgb(w, w, rgb);
	}

	/** 自由な色の絵（ARGB、アルファ 128 未満は透明＝市松）を scale 倍にして PNG にする。 */
	public static byte[] fromArgb(int[] argb, int size, int scale) {
		int w = size * scale;
		int[] rgb = new int[w * w];
		for (int y = 0; y < w; y++) {
			for (int x = 0; x < w; x++) {
				int px = x / scale, py = y / scale;
				int c = argb[py * size + px];
				if ((c >>> 24) >= 128) rgb[y * w + x] = c & 0xFFFFFF;
				else rgb[y * w + x] = ((px + py) & 1) == 0 ? EMPTY_A : EMPTY_B;
			}
		}
		return encodeRgb(w, w, rgb);
	}

	/** 展開図の面の外・面と面の隙間の色（暗いグレー）。 */
	public static final int OUTSIDE = 0x303030;
	/** 面どうしの隙間（出力画素）。 */
	public static final int GAP = 16;

	/** 防具の展開図: 部位の面だけを切り出して並べ（相対位置は保ち、列・行の間に隙間を空ける）scale 倍にする。文字は入れない。 */
	public static byte[] fromArmor(ArmorSkin skin, int scale) {
		ArmorSlot slot = skin.slot();
		TreeSet<Integer> xs = new TreeSet<>(), ys = new TreeSet<>();
		for (ArmorSlot.Face f : slot.faces()) { xs.add(f.x()); ys.add(f.y()); }
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, w = 0, h = 0;
		for (ArmorSlot.Face f : slot.faces()) { minX = Math.min(minX, f.x()); minY = Math.min(minY, f.y()); }
		int[] ox = new int[slot.faces().size()], oy = new int[ox.length];
		for (int i = 0; i < ox.length; i++) {
			ArmorSlot.Face f = slot.faces().get(i);
			ox[i] = (f.x() - minX) * scale + xs.headSet(f.x()).size() * GAP + GAP;
			oy[i] = (f.y() - minY) * scale + ys.headSet(f.y()).size() * GAP + GAP;
			w = Math.max(w, ox[i] + f.w() * scale + GAP);
			h = Math.max(h, oy[i] + f.h() * scale + GAP);
		}
		int[] rgb = new int[w * h];
		java.util.Arrays.fill(rgb, OUTSIDE);
		for (int i = 0; i < ox.length; i++) {
			ArmorSlot.Face f = slot.faces().get(i);
			for (int y = 0; y < f.h() * scale; y++) for (int x = 0; x < f.w() * scale; x++) {
				int px = f.x() + x / scale, py = f.y() + y / scale;
				int c = skin.get(px, py);
				rgb[(oy[i] + y) * w + ox[i] + x] = (c >>> 24) >= 128 ? c & 0xFFFFFF : ((px + py) & 1) == 0 ? EMPTY_A : EMPTY_B;
			}
		}
		return encodeRgb(w, h, rgb);
	}

	/** rgb は 0xRRGGBB の w*h 個。 */
	public static byte[] encodeRgb(int w, int h, int[] rgb) {
		try {
			byte[] raw = new byte[h * (1 + w * 3)];
			int o = 0;
			for (int y = 0; y < h; y++) {
				raw[o++] = 0; // filter: None
				for (int x = 0; x < w; x++) {
					int c = rgb[y * w + x];
					raw[o++] = (byte) (c >> 16);
					raw[o++] = (byte) (c >> 8);
					raw[o++] = (byte) c;
				}
			}
			ByteArrayOutputStream z = new ByteArrayOutputStream();
			try (DeflaterOutputStream d = new DeflaterOutputStream(z, new Deflater(9))) { d.write(raw); }
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			out.write(new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A});
			byte[] ihdr = new byte[13];
			put32(ihdr, 0, w); put32(ihdr, 4, h);
			ihdr[8] = 8; ihdr[9] = 2; // 8bit, truecolor
			chunk(out, "IHDR", ihdr);
			chunk(out, "IDAT", z.toByteArray());
			chunk(out, "IEND", new byte[0]);
			return out.toByteArray();
		} catch (IOException e) {
			throw new IllegalStateException(e); // メモリ上なので起きない
		}
	}

	private static void chunk(ByteArrayOutputStream out, String type, byte[] data) throws IOException {
		byte[] len = new byte[4];
		put32(len, 0, data.length);
		out.write(len);
		byte[] t = type.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
		out.write(t);
		out.write(data);
		CRC32 crc = new CRC32();
		crc.update(t);
		crc.update(data);
		byte[] c = new byte[4];
		put32(c, 0, (int) crc.getValue());
		out.write(c);
	}

	private static void put32(byte[] b, int o, int v) {
		b[o] = (byte) (v >>> 24); b[o + 1] = (byte) (v >>> 16); b[o + 2] = (byte) (v >>> 8); b[o + 3] = (byte) v;
	}
}
