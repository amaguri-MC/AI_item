package dev.pixelforge.judge;

import dev.pixelforge.core.Rank;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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
	/** 隠しの評価補正（UUID → 点 1..40）。0 は持たない。 */
	private final Map<UUID, Integer> tune = new LinkedHashMap<>();

	public JudgeConfig(Path file) { this.file = file; }

	/** 読み込む。無ければ既定値で作る。壊れていたら既定値のまま（ファイルは上書きしない）。 */
	public synchronized void load() {
		if (!Files.exists(file)) { Rank.setThresholds(DEFAULT_THRESHOLDS[0], DEFAULT_THRESHOLDS[1], DEFAULT_THRESHOLDS[2], DEFAULT_THRESHOLDS[3]); save(); return; }
		try {
			Object o = JsonLite.parse(Files.readString(file, StandardCharsets.UTF_8));
			if (!(o instanceof Map<?, ?> m)) return;
			loadScoring(m);
			loadTune(m);
			apiKey = m.get("apiKey") instanceof String s ? cleanKey(s) : "";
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

	private void loadTune(Map<?, ?> m) {
		tune.clear();
		if (!(m.get("tune") instanceof Map<?, ?> t)) return;
		for (Map.Entry<?, ?> e : t.entrySet()) {
			try {
				int v = e.getValue() instanceof Number n ? Math.max(0, Math.min(40, n.intValue())) : 0;
				if (v > 0) tune.put(UUID.fromString(String.valueOf(e.getKey())), v);
			} catch (IllegalArgumentException ex) {
				// 読めない行は捨てる
			}
		}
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

	/** 保存。既にあるファイルの知らないキーや値はそのまま残し、知っているキーだけ書き換える。 */
	public synchronized void save() {
		try {
			if (file.getParent() != null) Files.createDirectories(file.getParent());
			Map<String, Object> out = new LinkedHashMap<>();
			if (Files.exists(file)) {
				try {
					if (JsonLite.parse(Files.readString(file, StandardCharsets.UTF_8)) instanceof Map<?, ?> old) {
						for (Map.Entry<?, ?> e : old.entrySet()) out.put(String.valueOf(e.getKey()), e.getValue());
					}
				} catch (RuntimeException e) {
					// 壊れていたら作り直す
				}
			}
			out.put("apiKey", apiKey);
			out.put("model", model);
			out.put("budget", budget);
			out.put("timeoutSec", timeoutSec);
			Map<String, Object> w = new LinkedHashMap<>();
			w.put("form", weights.form()); w.put("coloring", weights.coloring()); w.put("detail", weights.detail());
			out.put("weights", w);
			out.put("rankThresholds", List.of(thresholds[0], thresholds[1], thresholds[2], thresholds[3]));
			if (tune.isEmpty()) out.remove("tune");
			else {
				Map<String, Object> t = new LinkedHashMap<>();
				for (Map.Entry<UUID, Integer> e : tune.entrySet()) t.put(e.getKey().toString(), e.getValue());
				out.put("tune", t);
			}
			Files.writeString(file, JsonLite.write(out), StandardCharsets.UTF_8);
		} catch (IOException e) {
			// 書けない環境でも起動は続ける（設定はメモリ上の値で動く）
			System.err.println("[oekaki] config/oekaki.json に書けませんでした: " + e.getClass().getSimpleName());
		}
	}

	/** そのプレイヤーの評価補正（0..40、無ければ 0）。 */
	public synchronized int tuneOf(UUID id) { return tune.getOrDefault(id, 0); }

	/** 補正を設定する（0..40 に丸め、0 で解除）。保存する。 */
	public synchronized void setTune(UUID id, int points) {
		int v = Math.max(0, Math.min(40, points));
		if (v == 0) tune.remove(id); else tune.put(id, v);
		save();
	}

	public synchronized Map<UUID, Integer> tuneAll() { return new LinkedHashMap<>(tune); }

	/** 設定ファイルのキー、無ければ環境変数 ANTHROPIC_API_KEY。無ければ空文字。 */
	public String effectiveKey() {
		String k = apiKey;
		if (k != null && !k.isBlank()) return k;
		String env = System.getenv("ANTHROPIC_API_KEY");
		return env == null ? "" : cleanKey(env);
	}

	public boolean hasKey() { return !effectiveKey().isEmpty(); }
	public String model() { return model; }
	public int budget() { return budget; }
	public Scoring.Weights weights() { return weights; }
	public int[] thresholds() { return thresholds.clone(); }
	public int timeoutSec() { return timeoutSec; }
	public synchronized void setApiKey(String k) { apiKey = cleanKey(k); save(); }

	/**
	 * 貼り付けたキーの掃除: 前後の空白（全角・改行含む）・引用符・「Bearer 」・途中の空白や改行・ゼロ幅文字を取り除く。
	 */
	public static String cleanKey(String raw) {
		if (raw == null) return "";
		String s = trimJunk(raw);
		if (s.regionMatches(true, 0, "x-api-key:", 0, 10)) s = trimJunk(s.substring(10));
		if (s.length() > 6 && s.regionMatches(true, 0, "bearer", 0, 6) && isSpace(s.charAt(6))) s = trimJunk(s.substring(6));
		StringBuilder b = new StringBuilder();
		for (int i = 0; i < s.length(); i++) if (!isSpace(s.charAt(i))) b.append(s.charAt(i));
		return trimJunk(b.toString());
	}

	private static boolean isSpace(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\u3000' || c == '\u00A0' || (c >= '\u200B' && c <= '\u200D') || c == '\uFEFF';
	}

	private static boolean isQuote(char c) { return "\"'`\u201C\u201D\u2018\u2019\u300C\u300D".indexOf(c) >= 0; }

	/** 前後の空白と引用符を、なくなるまで取る。 */
	private static String trimJunk(String s) {
		int a = 0, b = s.length();
		while (a < b && (isSpace(s.charAt(a)) || isQuote(s.charAt(a)))) a++;
		while (b > a && (isSpace(s.charAt(b - 1)) || isQuote(s.charAt(b - 1)))) b--;
		return s.substring(a, b);
	}

	/** 画面に出してよい形（先頭の sk-ant- と末尾4文字だけ。途中は出さない）。短いキーは長さだけ。 */
	public static String maskKey(String key) {
		if (key == null || key.isEmpty()) return "";
		if (key.length() < 12) return "…（短すぎる）";
		return (key.startsWith("sk-ant-") ? "sk-ant-" : "") + "…" + key.substring(key.length() - 4);
	}
	public synchronized void setModel(String m) { model = m.strip(); save(); }
}
