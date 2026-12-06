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

		// --- JsonLite ---
		check(JsonLite.parse("{\"a\":[1,\"x\\n\\u3042\"]}") instanceof Map, "JsonLite parse");
		check(JsonLite.quote("a\"b\\\n日").equals("\"a\\\"b\\\\\\n日\""), "JsonLite quote");

		// --- リクエスト本文の形 ---
		String body = ClaudeClient.buildRequestBody("claude-sonnet-5-5", PngEncoder.fromDrawing(px, 32, 8), "ひとこと\"", 6);
		Map<?, ?> m = (Map<?, ?>) JsonLite.parse(body);
		check("claude-sonnet-5-5".equals(m.get("model")), "body.model");
		check(m.get("max_tokens") instanceof Number, "body.max_tokens");
		check(m.get("system") instanceof String s && s.contains("MELEE") && s.contains("FIRE") && s.contains("6") && s.contains("JSON"), "body.system");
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
				case "ok" -> "{\"content\":[{\"type\":\"text\",\"text\":\"```json\\n{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"炎の剣\\\",\\\"description\\\":\\\"燃える剣\\\",\\\"damage\\\":12,\\\"attackSpeed\\\":1.6,\\\"durability\\\":250,\\\"cooldownTicks\\\":0,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"POISON\\\",\\\"power\\\":3}]}\\n```\"}]}";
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
		check(cfg.model().equals("claude-sonnet-5-5") && cfg.budget() == 6 && cfg.timeoutSec() == 20, "config defaults");
		ClaudeClient cl = new ClaudeClient(cfg, uri);

		if (System.getenv("ANTHROPIC_API_KEY") == null) {
			var r0 = cl.judgeAsync(px, "").get();
			check(r0.fallback() && gotKey.get() == null, "no key -> local, no request");
		}
		cfg.setApiKey("sk-test-123");
		var r1 = cl.judgeAsync(px, "").get();
		check(!r1.fallback() && "sk-test-123".equals(gotKey.get()) && "2023-06-01".equals(gotVer.get()), "ok: headers, AI result");
		check(r1.spec().name().equals("炎の剣") && Balance.cost(r1.spec()) <= 6.0, "ok: parsed + clamped to budget (cost " + Balance.cost(r1.spec()) + ")");
		check(gotBody.get().contains("\"image/png\""), "server received image block");
		for (String md : new String[] {"500", "garbage", "notjson"}) {
			mode.set(md);
			var r = cl.judgeAsync(px, "").get();
			check(r.fallback() && r.spec() != null, "failure '" + md + "' -> local");
		}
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
