package dev.pixelforge.judge;

import dev.pixelforge.core.Palette;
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
