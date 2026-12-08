package dev.pixelforge.judge;

import dev.pixelforge.core.Rank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** config/oekaki.json。apiKey は絶対にログへ出さない。MC非依存。 */
public final class JudgeConfig {
	public static final String DEFAULT_MODEL = "claude-sonnet-5-5";
	public static final int DEFAULT_BUDGET = 6, DEFAULT_TIMEOUT_SEC = 20;

	private final Path file;
	private volatile String apiKey = "";
	private volatile String model = DEFAULT_MODEL;
	private volatile int budget = DEFAULT_BUDGET;
	private volatile int timeoutSec = DEFAULT_TIMEOUT_SEC;
	public static final int[] DEFAULT_THRESHOLDS = {15, 35, 60, 82}; // 2026-12-08 ユーザー決定「少し優しく」
	/** 前の既定値。設定ファイルにこれがそのまま残っていたら新しい既定に置き換える（自分で変えた値は残す）。 */
	private static final int[] OLD_DEFAULT_THRESHOLDS = {20, 45, 70, 90};
	private volatile Scoring.Weights weights = Scoring.Weights.DEFAULT;
	private volatile int[] thresholds = DEFAULT_THRESHOLDS.clone();
	/** 読み込み中に古い既定値を新しい既定へ置き換えたら true（読み終わったら書き戻す）。 */
	private boolean needsSave;

	public JudgeConfig(Path file) { this.file = file; }

	/** 読み込む。無ければ既定値で作る。壊れていたら既定値のまま（ファイルは上書きしない）。 */
	public synchronized void load() {
		if (!Files.exists(file)) { Rank.setThresholds(DEFAULT_THRESHOLDS[0], DEFAULT_THRESHOLDS[1], DEFAULT_THRESHOLDS[2], DEFAULT_THRESHOLDS[3]); save(); return; }
		try {
			Object o = JsonLite.parse(Files.readString(file, StandardCharsets.UTF_8));
			if (!(o instanceof Map<?, ?> m)) return;
			loadScoring(m);
			apiKey = m.get("apiKey") instanceof String s ? s.strip() : "";
			model = m.get("model") instanceof String s && !s.isBlank() ? s.strip() : DEFAULT_MODEL;
			budget = m.get("budget") instanceof Number n ? Math.max(1, Math.min(30, n.intValue())) : DEFAULT_BUDGET;
			timeoutSec = m.get("timeoutSec") instanceof Number n ? Math.max(3, Math.min(120, n.intValue())) : DEFAULT_TIMEOUT_SEC;
			if (needsSave) { needsSave = false; migrateThresholdsInFile(); }
		} catch (IOException | RuntimeException e) {
			// 壊れた設定は無視して既定値で動く
		}
	}

	/** weights と rankThresholds を読み、不正なら既定に戻して警告する。 */
	private void loadScoring(Map<?, ?> m) {
		weights = Scoring.Weights.DEFAULT;
		if (m.get("weights") instanceof Map<?, ?> w) {
			Scoring.Weights nw = new Scoring.Weights(num(w.get("form")), num(w.get("coloring")), num(w.get("detail")));
			if (nw.valid()) weights = nw; else warn("weights が不正なので既定（1,1,1）に戻しました");
		} else if (m.containsKey("weights")) warn("weights が不正なので既定（1,1,1）に戻しました");
		thresholds = DEFAULT_THRESHOLDS.clone();
		boolean migrated = false;
		if (m.get("rankThresholds") instanceof List<?> l) {
			int[] t = new int[4];
			boolean ok = l.size() == 4;
			for (int i = 0; ok && i < 4; i++) { if (l.get(i) instanceof Number n) t[i] = n.intValue(); else ok = false; }
			ok = ok && 0 < t[0] && t[0] < t[1] && t[1] < t[2] && t[2] < t[3] && t[3] <= 100;
			if (ok && java.util.Arrays.equals(t, OLD_DEFAULT_THRESHOLDS)) { migrated = true; ok = false; } // 古い既定 → 新しい既定へ
			if (ok) thresholds = t; else if (!migrated) warn("rankThresholds が不正なので既定（15,35,60,82）に戻しました");
		} else if (m.containsKey("rankThresholds")) warn("rankThresholds が不正なので既定（15,35,60,82）に戻しました");
		Rank.setThresholds(thresholds[0], thresholds[1], thresholds[2], thresholds[3]);
		if (migrated) needsSave = true;
	}

	private static double num(Object o) { return o instanceof Number n ? n.doubleValue() : Double.NaN; }
	/** 旧既定の rankThresholds の行だけを書き換える（他の値・知らないキーは書いたまま残す）。 */
	private void migrateThresholdsInFile() {
		try {
			String txt = Files.readString(file, StandardCharsets.UTF_8);
			String rep = txt.replaceFirst("\"rankThresholds\"\\s*:\\s*\\[\\s*20\\s*,\\s*45\\s*,\\s*70\\s*,\\s*90\\s*\\]",
				"\"rankThresholds\": [" + DEFAULT_THRESHOLDS[0] + ", " + DEFAULT_THRESHOLDS[1] + ", " + DEFAULT_THRESHOLDS[2] + ", " + DEFAULT_THRESHOLDS[3] + "]");
			if (!rep.equals(txt)) Files.writeString(file, rep, StandardCharsets.UTF_8);
		} catch (IOException | RuntimeException e) {
			warn("rankThresholds を新しい既定に書き換えられませんでした: " + e.getClass().getSimpleName());
		}
	}

	private static void warn(String msg) { System.err.println("[oekaki] config/oekaki.json: " + msg); }

	public synchronized void save() {
		try {
			if (file.getParent() != null) Files.createDirectories(file.getParent());
			String json = "{\n  \"apiKey\": " + JsonLite.quote(apiKey) + ",\n  \"model\": " + JsonLite.quote(model)
				+ ",\n  \"budget\": " + budget + ",\n  \"timeoutSec\": " + timeoutSec
				+ ",\n  \"weights\": {\"form\": " + weights.form() + ", \"coloring\": " + weights.coloring() + ", \"detail\": " + weights.detail() + "}"
				+ ",\n  \"rankThresholds\": [" + thresholds[0] + ", " + thresholds[1] + ", " + thresholds[2] + ", " + thresholds[3] + "]\n}\n";
			Files.writeString(file, json, StandardCharsets.UTF_8);
		} catch (IOException e) {
			// 書けない環境でも起動は続ける（設定はメモリ上の値で動く）
			System.err.println("[oekaki] config/oekaki.json に書けませんでした: " + e.getClass().getSimpleName());
		}
	}

	/** 設定ファイルのキー、無ければ環境変数 ANTHROPIC_API_KEY。無ければ空文字。 */
	public String effectiveKey() {
		String k = apiKey;
		if (k != null && !k.isBlank()) return k;
		String env = System.getenv("ANTHROPIC_API_KEY");
		return env == null ? "" : env.strip();
	}

	public boolean hasKey() { return !effectiveKey().isEmpty(); }
	public String model() { return model; }
	public int budget() { return budget; }
	public Scoring.Weights weights() { return weights; }
	public int[] thresholds() { return thresholds.clone(); }
	public int timeoutSec() { return timeoutSec; }
	public synchronized void setApiKey(String k) { apiKey = k == null ? "" : k.strip(); save(); }
	public synchronized void setModel(String m) { model = m.strip(); save(); }
}
