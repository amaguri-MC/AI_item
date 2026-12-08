package dev.pixelforge.item;

import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemSpec;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 遠距離武器の弾の見た目（32x32 の ARGB をコードで描く）。MC に依存しないので tools/item/GenProjectiles.java からも使える。 */
public final class ProjectileArt {
	public enum Style { FIRE, FREEZE, POISON, LIGHTNING, EXPLOSION, ORB }

	/** 弾の見た目の種類。ORB のときは rgb が光の玉の色。それ以外でも rgb は軌跡・弾けの色として使う。 */
	public record Look(Style style, int rgb) {}

	private static final int N = 32;
	private static final Map<Look, int[]> CACHE = new ConcurrentHashMap<>();

	private ProjectileArt() {}

	/** 属性（効果）から決める。専用の見た目がある効果が先にあればそれ、無ければ最初の効果の色の玉、効果なしは fallbackRgb（絵で一番多い色）の玉。 */
	public static Look look(ItemSpec spec, int fallbackRgb) {
		for (Effect e : spec.effects()) {
			switch (e.type()) {
				case FIRE -> { return new Look(Style.FIRE, 0xFF8A2E); }
				case FREEZE -> { return new Look(Style.FREEZE, 0x9BE3FF); }
				case POISON -> { return new Look(Style.POISON, 0x6BC93A); }
				case LIGHTNING -> { return new Look(Style.LIGHTNING, 0xFFE95C); }
				case EXPLOSION -> { return new Look(Style.EXPLOSION, 0xC0392B); }
				default -> {}
			}
		}
		if (!spec.effects().isEmpty()) return norm(new Look(Style.ORB, EffectInfo.of(spec.effects().get(0).type()).color()));
		return norm(new Look(Style.ORB, fallbackRgb));
	}

	/** ORB の色は各成分 8 段階に丸める（キャッシュが色の数だけ溜まらないように。最大 512 種）。専用の見た目は色を固定。 */
	private static Look norm(Look l) {
		if (l.style() != Style.ORB) return new Look(l.style(), 0);
		int c = l.rgb();
		int r = (c >> 16 & 0xE0) | 0x10, g = (c >> 8 & 0xE0) | 0x10, b = (c & 0xE0) | 0x10;
		return new Look(Style.ORB, r << 16 | g << 8 | b);
	}

	/** 弾の絵（キャッシュ済み。書き換えないこと）。 */
	public static int[] sprite(Look look) {
		return CACHE.computeIfAbsent(norm(look), ProjectileArt::draw);
	}

	// ---- 描画
	private static int[] draw(Look look) {
		int[] px = new int[N * N];
		switch (look.style()) {
			case FIRE -> {
				for (int a : new int[] {200, 230, 250, 270, 290, 310, 340}) spike(px, 15.5, 17, a, 14, 3.2, 0xFF7A1F, 0xFFE45C);
				orb(px, 15.5, 17.5, 8.5, 0xFFE45C, 0xFFA726, 0xE8481E, 0);
			}
			case FREEZE -> {
				for (int a = 0; a < 360; a += 45) spike(px, 15.5, 15.5, a, 14.5, 2.4, 0xBFEFFF, 0xFFFFFF);
				orb(px, 15.5, 15.5, 6.5, 0xFFFFFF, 0xDDF7FF, 0x8FD8F5, 0);
			}
			case POISON -> {
				orb(px, 15.5, 16, 9, 0xC9F36E, 0x6BC93A, 0x8E3FB8, 0);
				orb(px, 7, 8, 3.5, 0xE6FFA8, 0x9BE05A, 0x9B59C8, 0);
				orb(px, 25, 9, 2.8, 0xE6FFA8, 0x9BE05A, 0x9B59C8, 0);
				orb(px, 24, 25, 3.2, 0xE6FFA8, 0x9BE05A, 0x9B59C8, 0);
			}
			case LIGHTNING -> {
				ring(px, 15.5, 15.5, 11.5, 12.5, 0x6FA0FF);
				for (int a : new int[] {20, 100, 170, 250, 320}) spike(px, 15.5, 15.5, a, 14, 1.8, 0xFFF08A, 0xFFFFFF);
				orb(px, 15.5, 15.5, 7, 0xFFFFFF, 0xFFF8B8, 0xFFE24A, 0x3F6BE0);
			}
			case EXPLOSION -> {
				orb(px, 15, 17.5, 9.5, 0xD65A48, 0x9E3027, 0x5A2224, 0x4A2438);
				for (int i = 0; i < 4; i++) { set(px, 21 + i, 8 - i, 0x8B5A2B); set(px, 22 + i, 8 - i, 0xA8743A); }
				set(px, 25, 4, 0xFFE45C); set(px, 26, 3, 0xFF9F2E); set(px, 24, 3, 0xFFB43C); set(px, 26, 5, 0xFF9F2E); set(px, 25, 2, 0xFFF3A0);
			}
			case ORB -> {
				int c = look.rgb();
				ring(px, 15.5, 15.5, 11, 12, mix(c, 0xFFFFFF, 0.2), 0.5);
				for (int a = 0; a < 360; a += 90) spike(px, 15.5, 15.5, a, 14, 1.6, mix(c, 0xFFFFFF, 0.5), 0xFFFFFF);
				orb(px, 15.5, 15.5, 8, mix(c, 0xFFFFFF, 0.8), mix(c, 0xFFFFFF, 0.35), c, 0);
			}
		}
		return px;
	}

	/** 同心円の玉。縁は外側の色を暗くした色相（黒一色にしない）。rim が 0 以外ならその色。左上にハイライト。 */
	private static void orb(int[] px, double cx, double cy, double r, int core, int mid, int outer, int rim) {
		outer = floor(outer);
		int rimC = rim != 0 ? rim : floor(darken(outer, 0.62));
		for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
			double d = Math.hypot(x + 0.5 - cx - 0.5, y + 0.5 - cy - 0.5) / r;
			if (d > 1.0) continue;
			int c = d < 0.3 ? core : d < 0.62 ? mid : d < 0.84 ? outer : rimC;
			px[y * N + x] = 0xFF000000 | c;
		}
		int hx = (int) Math.round(cx - r * 0.38), hy = (int) Math.round(cy - r * 0.42);
		if (r >= 5) { set(px, hx, hy, mix(core, 0xFFFFFF, 0.7)); set(px, hx + 1, hy, mix(core, 0xFFFFFF, 0.4)); set(px, hx, hy + 1, mix(core, 0xFFFFFF, 0.4)); }
	}

	private static void ring(int[] px, double cx, double cy, double r0, double r1, int c) { ring(px, cx, cy, r0, r1, c, 1.0); }

	/** 輪（density < 1 なら市松に間引いて薄く見せる）。 */
	private static void ring(int[] px, double cx, double cy, double r0, double r1, int c, double density) {
		for (int y = 0; y < N; y++) for (int x = 0; x < N; x++) {
			double d = Math.hypot(x - cx, y - cy);
			if (d < r0 || d > r1) continue;
			if (density < 1.0 && ((x + y) & 1) == 1) continue;
			px[y * N + x] = 0xFF000000 | c;
		}
	}

	/** 中心から角度 a（度、画面上向きが 270）へ伸びる先細りのとげ。根本は color、先は tip。 */
	private static void spike(int[] px, double cx, double cy, double angle, double len, double width, int color, int tip) {
		double dx = Math.cos(Math.toRadians(angle)), dy = Math.sin(Math.toRadians(angle));
		for (double t = 4; t <= len; t += 0.5) {
			double w = width * (1.0 - (t - 4) / (len - 4 + 1));
			if (w < 0.4) w = 0.4;
			int c = (t - 4) / (len - 4) > 0.65 ? tip : color;
			for (double s = -w / 2; s <= w / 2; s += 0.5) {
				int x = (int) Math.round(cx + dx * t - dy * s), y = (int) Math.round(cy + dy * t + dx * s);
				set(px, x, y, c);
			}
		}
	}

	private static void set(int[] px, int x, int y, int rgb) {
		if (x < 0 || y < 0 || x >= N || y >= N) return;
		px[y * N + x] = 0xFF000000 | rgb;
	}

	private static int mix(int a, int b, double t) {
		int r = (int) Math.round((a >> 16 & 255) * (1 - t) + (b >> 16 & 255) * t);
		int g = (int) Math.round((a >> 8 & 255) * (1 - t) + (b >> 8 & 255) * t);
		int bl = (int) Math.round((a & 255) * (1 - t) + (b & 255) * t);
		return r << 16 | g << 8 | bl;
	}

	/** 暗すぎる色（黒基調の絵）は青紫寄りの下限色へ寄せて、縁や外側の帯が黒に潰れないようにする。 */
	private static int floor(int c) {
		double lum = 0.299 * (c >> 16 & 255) + 0.587 * (c >> 8 & 255) + 0.114 * (c & 255);
		return lum >= 70 ? c : mix(c, 0x5A4A8C, lum < 35 ? 0.8 : 0.5);
	}

	/** 暗くしつつ少し青紫寄りにして、黒に潰れない縁にする。 */
	private static int darken(int c, double f) {
		int r = (int) ((c >> 16 & 255) * f), g = (int) ((c >> 8 & 255) * f), b = (int) ((c & 255) * f);
		b = Math.min(255, b + 18);
		return r << 16 | g << 8 | b;
	}
}
