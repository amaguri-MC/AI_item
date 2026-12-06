package dev.pixelforge.judge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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

	public JudgeConfig(Path file) { this.file = file; }

	/** 読み込む。無ければ既定値で作る。壊れていたら既定値のまま（ファイルは上書きしない）。 */
	public synchronized void load() {
		if (!Files.exists(file)) { save(); return; }
		try {
			Object o = JsonLite.parse(Files.readString(file, StandardCharsets.UTF_8));
			if (!(o instanceof Map<?, ?> m)) return;
			apiKey = m.get("apiKey") instanceof String s ? s.strip() : "";
			model = m.get("model") instanceof String s && !s.isBlank() ? s.strip() : DEFAULT_MODEL;
			budget = m.get("budget") instanceof Number n ? Math.max(1, Math.min(30, n.intValue())) : DEFAULT_BUDGET;
			timeoutSec = m.get("timeoutSec") instanceof Number n ? Math.max(3, Math.min(120, n.intValue())) : DEFAULT_TIMEOUT_SEC;
		} catch (IOException | RuntimeException e) {
			// 壊れた設定は無視して既定値で動く
		}
	}

	public synchronized void save() {
		try {
			if (file.getParent() != null) Files.createDirectories(file.getParent());
			String json = "{\n  \"apiKey\": " + JsonLite.quote(apiKey) + ",\n  \"model\": " + JsonLite.quote(model)
				+ ",\n  \"budget\": " + budget + ",\n  \"timeoutSec\": " + timeoutSec + "\n}\n";
			Files.writeString(file, json, StandardCharsets.UTF_8);
		} catch (IOException e) {
			// 書けない環境でも起動は続ける（設定はメモリ上の値で動く）
			org.slf4j.LoggerFactory.getLogger("oekaki-judge").warn("config/oekaki.json に書けませんでした: {}", e.getClass().getSimpleName());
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
	public int timeoutSec() { return timeoutSec; }
	public synchronized void setApiKey(String k) { apiKey = k == null ? "" : k.strip(); save(); }
	public synchronized void setModel(String m) { model = m.strip(); save(); }
}
