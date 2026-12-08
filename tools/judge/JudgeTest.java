import com.sun.net.httpserver.HttpServer;
import dev.pixelforge.core.*;
import dev.pixelforge.judge.*;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

/** PNG エンコーダと ClaudeClient の単体テスト。使い方は run_test.sh。 */
public class JudgeTest {
	static int fails = 0;
	static void check(boolean ok, String name) { System.out.println((ok ? "ok   " : "FAIL ") + name); if (!ok) fails++; }

	public static void main(String[] a) throws Exception {
		Path out = Path.of(a[0]);
		Files.createDirectories(out);

		// --- PNG: 全16色＋透明の絵を書き出す（Python が検証する）---
		byte[] px = new byte[1024];
		Arrays.fill(px, (byte) -1);
		for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) if (y < 24 && x < 32) px[y * 32 + x] = (byte) ((x / 8 + 4 * (y / 6)) % 16);
		Files.write(out.resolve("test.png"), PngEncoder.fromDrawing(px, 32, 8));
		Files.write(out.resolve("test.raw"), px);
		check(true, "PNG written");
		// ARGB 版: グラデーション＋透明（アルファ 0）
		int[] argb = new int[1024];
		for (int i = 0; i < 1024; i++) argb[i] = (i % 32 >= 28) ? 0 : 0xFF000000 | ((i % 32) * 8 << 16) | ((i / 32) * 8 << 8) | ((i * 7) & 0xFF);
		Files.write(out.resolve("test_argb.png"), PngEncoder.fromArgb(argb, 32, 8));
		StringBuilder as = new StringBuilder();
		for (int v : argb) as.append(Integer.toUnsignedString(v)).append('\n');
		Files.writeString(out.resolve("test_argb.txt"), as.toString());

		// --- 防具の展開図 PNG（4 部位）---
		for (ArmorSlot sl : ArmorSlot.values()) {
			int[] ar = new int[ArmorSkin.W * ArmorSkin.H];
			for (int y = 0; y < ArmorSkin.H; y++) for (int x = 0; x < ArmorSkin.W; x++)
				if (sl.paintable(x, y) && (x + 2 * y) % 5 != 0) ar[y * ArmorSkin.W + x] = 0xFF000000 | ((x * 2) << 16) | ((y * 3) << 8) | ((x * y) & 0xFF);
			ArmorSkin sk = ArmorSkin.of(sl, ar);
			Files.write(out.resolve("armor_" + sl.name() + ".png"), PngEncoder.fromArmor(sk, 4));
			Files.write(out.resolve("armor_" + sl.name() + ".txt"), java.util.Arrays.toString(sk.argb()).getBytes(StandardCharsets.UTF_8));
		}
		String abody = ClaudeClient.buildRequestBody("m", new byte[200], "", ArmorSlot.HEAD);
		check(abody.contains("防具（部位: 頭）。展開図") && abody.contains("ARMOR") && abody.contains("反撃"), "armor request text + system");
		check(!ClaudeClient.systemPrompt().contains("防具モード"), "normal system has no armor section");

		// --- Scoring ---
		var eq = Scoring.Weights.DEFAULT;
		check(Scoring.quality(new Scoring.Scores(62, 48, 40), eq) == 50, "scores: equal weights 62/48/40 -> 50");
		check(Scoring.quality(new Scoring.Scores(100, 0, 0), new Scoring.Weights(2, 1, 1)) == 50, "scores: weighted 2:1:1");
		check(Scoring.quality(new Scoring.Scores(80, 10, 30), new Scoring.Weights(1, 0, 0)) == 80, "scores: weight 0 ignores item");
		check(Scoring.quality(new Scoring.Scores(80, 10, 30), new Scoring.Weights(0, 0, 0)) == 40, "scores: all-zero weights -> equal");
		check(Scoring.quality(new Scoring.Scores(80, 10, 30), new Scoring.Weights(-1, 1, 1)) == 40, "scores: negative weights -> equal");
		check(Scoring.quality(new Scoring.Scores(150, -5, 100), eq) == 67, "scores: clamped to 0..100");
		check(Scoring.parseScores("```{\"scores\":{\"form\":61.6,\"coloring\":\"x\",\"detail\":1}}```") == null, "parseScores: bad item -> null");
		check(Scoring.parseScores("前置き {\"kind\":\"A\",\"scores\":{\"form\":61.6,\"coloring\":2,\"detail\":1}} 後ろ").form() == 62, "parseScores: ok");

		// --- config: weights / rankThresholds ---
		Path cp = out.resolve("cfg2/oekaki.json");
		Files.createDirectories(cp.getParent());
		JudgeConfig c2 = new JudgeConfig(cp);
		Files.writeString(cp, "{\"weights\":{\"form\":2,\"coloring\":1,\"detail\":0},\"rankThresholds\":[10,30,50,80]}");
		c2.load();
		check(c2.weights().form() == 2 && c2.weights().detail() == 0 && Arrays.equals(Rank.thresholds(), new int[] {10, 30, 50, 80}), "config: weights + thresholds applied");
		check(Rank.of(79) == Rank.A && Rank.of(80) == Rank.S && Rank.of(9) == Rank.D && Rank.of(10) == Rank.C, "config: thresholds borders");
		Files.writeString(cp, "{\"weights\":{\"form\":0,\"coloring\":0,\"detail\":0},\"rankThresholds\":[50,40,70,90]}");
		c2.load();
		check(c2.weights().equals(Scoring.Weights.DEFAULT) && Arrays.equals(Rank.thresholds(), new int[] {20, 45, 70, 90}), "config: invalid -> defaults");
		Files.writeString(cp, "{\"weights\":\"x\",\"rankThresholds\":[1,2,3]}");
		c2.load();
		check(c2.weights().equals(Scoring.Weights.DEFAULT) && Arrays.equals(Rank.thresholds(), new int[] {20, 45, 70, 90}), "config: wrong types -> defaults");
		c2.save();
		c2.load();
		check(Arrays.equals(c2.thresholds(), new int[] {20, 45, 70, 90}), "config: save/load roundtrip");

		// --- JsonLite ---
		check(JsonLite.parse("{\"a\":[1,\"x\\n\\u3042\"]}") instanceof Map, "JsonLite parse");
		check(JsonLite.quote("a\"b\\\n日").equals("\"a\\\"b\\\\\\n日\""), "JsonLite quote");

		// --- リクエスト本文の形 ---
		String body = ClaudeClient.buildRequestBody("claude-sonnet-5-5", PngEncoder.fromDrawing(px, 32, 8), "ひとこと\"");
		Map<?, ?> m = (Map<?, ?>) JsonLite.parse(body);
		check("claude-sonnet-5-5".equals(m.get("model")), "body.model");
		check(m.get("max_tokens") instanceof Number, "body.max_tokens");
		check(m.get("system") instanceof String s && s.contains("MELEE") && s.contains("FIRE") && s.contains("JSON") && s.contains("40前後") && s.contains("90以上") && s.contains("20未満") && s.contains("scores") && s.contains("form") && s.contains("coloring") && s.contains("detail") && s.contains("シルエット") && s.contains("ハイライト") && s.contains("線の整理")
			&& s.contains("大きさ・塗った面積・色の数そのものは点にしない") && s.contains("まとまりが無ければ") && s.contains("ベタ塗りなら detail は低い") && !s.contains("落書き") && !s.contains("神絵"), "body.system");
		List<?> msgs = (List<?>) m.get("messages");
		Map<?, ?> msg = (Map<?, ?>) msgs.get(0);
		List<?> content = (List<?>) msg.get("content");
		Map<?, ?> img = (Map<?, ?>) content.get(0), src = (Map<?, ?>) img.get("source"), txt = (Map<?, ?>) content.get(1);
		check("user".equals(msg.get("role")) && "image".equals(img.get("type")) && "base64".equals(src.get("type"))
			&& "image/png".equals(src.get("media_type")) && src.get("data") instanceof String d && d.length() > 100
			&& "text".equals(txt.get("type")) && ((String) txt.get("text")).contains("ひとこと"), "body.messages shape");
		byte[] dec = Base64.getDecoder().decode((String) src.get("data"));
		check((dec[1] & 0xff) == 'P' && dec.length > 100, "body png base64");

		// --- モックサーバーで ClaudeClient ---
		AtomicReference<String> mode = new AtomicReference<>("ok");
		AtomicReference<String> gotKey = new AtomicReference<>(), gotVer = new AtomicReference<>(), gotBody = new AtomicReference<>();
		HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		srv.createContext("/v1/messages", ex -> {
			gotKey.set(ex.getRequestHeaders().getFirst("x-api-key"));
			gotVer.set(ex.getRequestHeaders().getFirst("anthropic-version"));
			gotBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			String md = mode.get();
			if (md.equals("hang")) { try { Thread.sleep(8000); } catch (InterruptedException e) {} }
			int code = md.equals("500") ? 500 : 200;
			String resp = switch (md) {
				case "ok" -> "{\"content\":[{\"type\":\"text\",\"text\":\"```json\\n{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"炎の剣\\\",\\\"description\\\":\\\"燃える剣\\\",\\\"quality\\\":30,\\\"damage\\\":12,\\\"attackSpeed\\\":1.6,\\\"durability\\\":250,\\\"cooldownTicks\\\":0,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"POISON\\\",\\\"power\\\":3}]}\\n```\"}]}";
				case "armorkind" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"ARMOR\\\",\\\"name\\\":\\\"鉄の鎧\\\",\\\"description\\\":\\\"硬い\\\",\\\"quality\\\":50,\\\"damage\\\":3,\\\"effects\\\":[]}\"}]}";
				case "scores" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"炎の剣\\\",\\\"description\\\":\\\"燃える\\\",\\\"quality\\\":95,\\\"scores\\\":{\\\"form\\\":62,\\\"coloring\\\":48,\\\"detail\\\":40},\\\"damage\\\":3,\\\"effects\\\":[]}\"}]}";
				case "garbage" -> "{\"content\":[{\"type\":\"text\",\"text\":\"ごめん、わからない\"}]}";
				case "notjson" -> "<html>";
				default -> "{\"error\":{}}";
			};
			byte[] rb = resp.getBytes(StandardCharsets.UTF_8);
			ex.sendResponseHeaders(code, rb.length);
			ex.getResponseBody().write(rb);
			ex.close();
		});
		srv.start();
		URI uri = URI.create("http://127.0.0.1:" + srv.getAddress().getPort() + "/v1/messages");

		JudgeConfig cfg = new JudgeConfig(out.resolve("cfg/oekaki.json"));
		Files.deleteIfExists(out.resolve("cfg/oekaki.json"));
		cfg.load();
		check(Files.exists(out.resolve("cfg/oekaki.json")), "config created");
		check(cfg.model().equals("claude-sonnet-5-5") && cfg.timeoutSec() == 20, "config defaults");
		ClaudeClient cl = new ClaudeClient(cfg, uri);

		if (System.getenv("ANTHROPIC_API_KEY") == null) {
			var r0 = cl.judgeAsync(px, "").get();
			check(r0.fallback() && gotKey.get() == null, "no key -> local, no request");
		}
		cfg.setApiKey("sk-test-123");
		var r1 = cl.judgeAsync(px, "").get();
		check(!r1.fallback() && "sk-test-123".equals(gotKey.get()) && "2023-06-01".equals(gotVer.get()), "ok: headers, AI result");
		check(r1.spec().name().equals("炎の剣") && r1.spec().quality() == 30 && r1.spec().rank() == Rank.C && Balance.cost(r1.spec()) <= Rank.C.budget(), "ok: quality parsed, clamped by rank (cost " + Balance.cost(r1.spec()) + ")");
		check(gotBody.get().contains("\"image/png\""), "server received image block");
		for (String md : new String[] {"500", "garbage", "notjson"}) {
			mode.set(md);
			var r = cl.judgeAsync(px, "").get();
			check(r.fallback() && r.spec() != null, "failure '" + md + "' -> local");
		}
		// 防具: AI が MELEE/damage 12 を返しても ARMOR・damage 0 に直る。通常の絵で ARMOR が返れば CHARM
		mode.set("ok");
		ArmorSkin skin = ArmorSkin.of(ArmorSlot.CHEST, new int[ArmorSkin.W * ArmorSkin.H]);
		var ra = cl.judgeArmorAsync(skin, "").get();
		check(!ra.fallback() && ra.spec().kind() == ItemKind.ARMOR && ra.spec().damage() == 0, "armor: forced ARMOR, damage 0");
		check(gotBody.get().contains("部位: 胴"), "armor: slot in request");
		mode.set("armorkind");
		var rc = cl.judgeAsync(px, "").get();
		check(!rc.fallback() && rc.spec().kind() == ItemKind.CHARM, "normal: ARMOR -> CHARM");
		mode.set("500");
		var rf = cl.judgeArmorAsync(skin, "").get();
		check(rf.fallback() && rf.spec().kind() == ItemKind.ARMOR, "armor: failure -> judgeArmor");
		mode.set("ok");
		// scores が quality より優先（通常・色無制限・防具の3経路）
		mode.set("scores");
		var s1 = cl.judgeAsync(px, "").get();
		check(!s1.fallback() && s1.spec().quality() == 50 && s1.scores().form() == 62, "scores: normal path quality 50 (ignores quality 95)");
		var s2 = cl.judgeAsyncRgb(argb, "").get();
		check(s2.spec().quality() == 50, "scores: rgb path");
		var s3 = cl.judgeArmorAsync(skin, "").get();
		check(s3.spec().quality() == 50 && s3.spec().kind() == ItemKind.ARMOR, "scores: armor path");
		mode.set("ok");
		var s4 = cl.judgeAsync(px, "").get();
		check(s4.scores() == null && s4.spec().quality() == 30, "no scores -> uses quality");
		// 色無制限（ARGB）: 画像ブロックが送られ、結果が返る
		mode.set("ok");
		var rr = cl.judgeAsyncRgb(argb, "").get();
		check(!rr.fallback() && rr.spec().name().equals("炎の剣"), "rgb: AI result");
		mode.set("500");
		check(cl.judgeAsyncRgb(argb, "").get().fallback(), "rgb: failure -> local");
		// 接続不能
		var dead = new ClaudeClient(cfg, URI.create("http://127.0.0.1:1/v1/messages")).judgeAsync(px, "").get();
		check(dead.fallback(), "connection refused -> local");
		// タイムアウト（設定の下限 3 秒 → hang 8 秒）
		Files.writeString(out.resolve("cfg/oekaki.json"), "{\"apiKey\":\"sk-test-123\",\"timeoutSec\":3}");
		cfg.load();
		mode.set("hang");
		long t0 = System.currentTimeMillis();
		var to = cl.judgeAsync(px, "").get();
		long dt = System.currentTimeMillis() - t0;
		check(to.fallback() && dt < 7000, "timeout -> local (" + dt + " ms)");
		check(!Files.readString(out.resolve("cfg/oekaki.json")).isEmpty(), "config file kept");
		srv.stop(0);
		System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
		System.exit(fails == 0 ? 0 : 1);
	}
}
