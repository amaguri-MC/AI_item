package dev.pixelforge.judge;

import java.util.Map;

/** Claude の採点（形・彩色・書き込み）と、重み付き平均から quality を出す計算。MC非依存。 */
public final class Scoring {
	private Scoring() {}

	/** 各 0..100。 */
	public record Scores(int form, int coloring, int detail) {}

	/** 重み（形・彩色・書き込み）。0 はその項目を無視、全部 0 や負・非数は無効。 */
	public record Weights(double form, double coloring, double detail) {
		public static final Weights DEFAULT = new Weights(1, 1, 1);
		public boolean valid() {
			return form >= 0 && coloring >= 0 && detail >= 0 && form + coloring + detail > 0
				&& Double.isFinite(form) && Double.isFinite(coloring) && Double.isFinite(detail);
		}
	}

	/** 重み付き平均（四捨五入、0..100）。重みが無効なら既定（均等）で計算する。 */
	public static int quality(Scores s, Weights w) {
		if (w == null || !w.valid()) w = Weights.DEFAULT;
		double sum = w.form() + w.coloring() + w.detail();
		double v = (w.form() * clamp(s.form()) + w.coloring() * clamp(s.coloring()) + w.detail() * clamp(s.detail())) / sum;
		return (int) Math.max(0, Math.min(100, Math.floor(v + 0.5)));
	}

	/** 合計点に補正を足す（補正は 0..40 に丸め、合計は 100 で頭打ち）。 */
	public static int tuned(int quality, int tune) {
		return Math.max(0, Math.min(100, quality + Math.max(0, Math.min(40, tune))));
	}

	private static int clamp(int v) { return Math.max(0, Math.min(100, v)); }

	/** 返答テキストの最初の { … } から scores を読む。3項目そろっていなければ null。 */
	public static Scores parseScores(String text) {
		try {
			int a = text.indexOf('{'), b = text.lastIndexOf('}');
			if (a < 0 || b <= a) return null;
			if (!(JsonLite.parse(text.substring(a, b + 1)) instanceof Map<?, ?> m)) return null;
			if (!(m.get("scores") instanceof Map<?, ?> sc)) return null;
			if (!(sc.get("form") instanceof Number f) || !(sc.get("coloring") instanceof Number c) || !(sc.get("detail") instanceof Number d)) return null;
			return new Scores(round(f), round(c), round(d));
		} catch (RuntimeException e) {
			return null;
		}
	}

	private static int round(Number n) {
		double v = n.doubleValue();
		return Double.isFinite(v) ? (int) Math.max(0, Math.min(100, Math.floor(v + 0.5))) : 0;
	}

}
