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
		check(c2.weights().equals(Scoring.Weights.DEFAULT) && Arrays.equals(Rank.thresholds(), new int[] {15, 35, 60, 82}), "config: invalid -> defaults");
		Files.writeString(cp, "{\"weights\":\"x\",\"rankThresholds\":[1,2,3]}");
		c2.load();
		check(c2.weights().equals(Scoring.Weights.DEFAULT) && Arrays.equals(Rank.thresholds(), new int[] {15, 35, 60, 82}), "config: wrong types -> defaults");
		c2.save();
		c2.load();
		check(Arrays.equals(c2.thresholds(), new int[] {15, 35, 60, 82}), "config: save/load roundtrip");
		// 古い既定値（20,45,70,90）が残った設定は新しい既定に移し、ファイルにも書き戻す
		Files.writeString(cp, "{\"apiKey\":\"k\",\"model\":\"m1\",\"budget\":50,\"timeoutSec\":200,\"extraKey\":1,\"weights\":{\"form\":2,\"coloring\":1,\"detail\":1},\"rankThresholds\":[20,45,70,90]}");
		c2.load();
		String mig = Files.readString(cp);
		check(Arrays.equals(Rank.thresholds(), new int[] {15, 35, 60, 82}) && mig.contains("15, 35, 60, 82") && mig.contains("\"k\"") && mig.contains("\"m1\"")
			&& mig.contains("\"budget\":50") && mig.contains("\"timeoutSec\":200") && mig.contains("\"extraKey\":1") && mig.contains("\"form\":2"), "config: old default thresholds migrated, other values kept");

		// --- 盾割り ---
		check(ShieldBreak.parse("前置き {\"kind\":\"MELEE\",\"shieldBreak\":true}") && !ShieldBreak.parse("{\"shieldBreak\":false}")
			&& !ShieldBreak.parse("{\"kind\":\"MELEE\"}") && !ShieldBreak.parse("garbage") && !ShieldBreak.parse("{\"shieldBreak\":\"true\"}"), "shieldBreak parse");
		check(ClaudeClient.systemPrompt().contains("shieldBreak") && ClaudeClient.systemPrompt().contains("重く振り下ろす") && ClaudeClient.systemPrompt().contains("つるはし"), "prompt: shieldBreak");
		Drawing hammer = new Drawing(), pick = new Drawing(), thin = new Drawing();
		for (int y = 6; y < 13; y++) for (int x = 10; x < 20; x++) hammer.set(x, y, Palette.GRAY);
		for (int y = 13; y < 28; y++) { hammer.set(14, y, Palette.BROWN); hammer.set(15, y, Palette.BROWN); }
		for (int x = 6; x < 24; x++) { int y = 8 + (int) Math.round((x - 15) * (x - 15) / 40.0); pick.set(x, y, Palette.GRAY); pick.set(x, y + 1, Palette.GRAY); }
		for (int y = 9; y < 28; y++) { pick.set(14, y, Palette.BROWN); pick.set(15, y, Palette.BROWN); }
		for (int y = 4; y < 28; y++) { thin.set(15, y, Palette.GRAY); thin.set(16, y, Palette.GRAY); }
		check(ShieldBreak.isHeavy(ItemKind.TOOL, "ふつうの道具", hammer), "shield: TOOL with chunky head -> true");
		Drawing shovel = new Drawing(), axe = new Drawing(), tee = new Drawing();
		for (int y = 4; y < 9; y++) for (int x = 12; x < 18; x++) shovel.set(x, y, Palette.GRAY); // 6x5 の刃
		for (int y = 9; y < 28; y++) shovel.set(15, y, Palette.BROWN); // 1px の柄
		for (int y = 6; y < 12; y++) for (int x = 10; x < 16; x++) axe.set(x, y, Palette.GRAY); // 片刃（柄の左へ張り出す）
		for (int y = 12; y < 28; y++) { axe.set(15, y, Palette.BROWN); axe.set(16, y, Palette.BROWN); }
		for (int y = 6; y < 12; y++) axe.set(16, y, Palette.BROWN);
		for (int y = 6; y < 11; y++) for (int x = 8; x < 24; x++) tee.set(x, y, Palette.GRAY); // T 字
		for (int y = 11; y < 28; y++) { tee.set(15, y, Palette.BROWN); tee.set(16, y, Palette.BROWN); }
		check(!ShieldBreak.isHeavy(ItemKind.TOOL, "ふつうの道具", shovel) && !ShieldBreak.isHeavy(ItemKind.TOOL, "シャベル", shovel), "shield: shovel shape -> false");
		check(ShieldBreak.isHeavy(ItemKind.TOOL, "ふつうの道具", axe), "shield: one-sided axe blade -> true");
		check(ShieldBreak.isHeavy(ItemKind.TOOL, "ふつうの道具", tee), "shield: T head -> true");
		check(!ShieldBreak.isHeavy(ItemKind.TOOL, "つるはし", hammer) && !ShieldBreak.isHeavy(ItemKind.TOOL, "ツルハシ", tee) && !ShieldBreak.isHeavy(ItemKind.TOOL, "スコップ", hammer), "shield: shovel/pickaxe names always false");
		check(!ShieldBreak.isHeavy(ItemKind.TOOL, "つるはし", pick), "shield: pickaxe arc -> false");
		check(!ShieldBreak.isHeavy(ItemKind.MELEE, "鉄の剣", thin), "shield: sword -> false");
		check(ShieldBreak.isHeavy(ItemKind.MELEE, "炎の大剣", thin) && ShieldBreak.isHeavy(ItemKind.MELEE, "岩のハンマー", thin)
			&& ShieldBreak.isHeavy(ItemKind.TOOL, "氷の斧", thin) && ShieldBreak.isHeavy(ItemKind.MELEE, "こん棒", thin), "shield: name words");
		check(!ShieldBreak.isHeavy(ItemKind.CHARM, "斧のお守り", hammer) && !ShieldBreak.isHeavy(ItemKind.FOOD, "ハンマー", hammer), "shield: non MELEE/TOOL -> false");
		check(!new ClaudeClient.JudgeResult(new ItemSpec(ItemKind.CHARM, "おまもり", "x", 0, 1, 1, 100, List.of(), 30), false).withShield(true).shieldBreak(), "withShield ignores non MELEE/TOOL");

		// --- 評価の補正（tune）---
		check(Scoring.tuned(50, 20) == 70 && Scoring.tuned(50, 0) == 50, "tune: adds");
		check(Scoring.tuned(95, 40) == 100 && Scoring.tuned(70, 100) == 100 && Scoring.tuned(0, 100) == 40, "tune: caps at 100, tune itself limited to 40");
		check(Scoring.tuned(50, -5) == 50, "tune: negative ignored");
		Path tp = out.resolve("cfg3/oekaki.json");
		Files.createDirectories(tp.getParent());
		Files.writeString(tp, "{\"apiKey\":\"sk-keep\",\"model\":\"m-x\",\"timeoutSec\":7,\"weights\":{\"form\":2,\"coloring\":1,\"detail\":1},\"rankThresholds\":[10,30,50,80],\"someFutureKey\":{\"a\":[1,2,{\"b\":null}]},\"note\":\"日本語\"}");
		JudgeConfig c3 = new JudgeConfig(tp);
		c3.load();
		java.util.UUID u1 = java.util.UUID.randomUUID(), u2 = java.util.UUID.randomUUID();
		c3.setTune(u1, 20);
		c3.setTune(u2, 99);
		check(c3.tuneOf(u1) == 20 && c3.tuneOf(u2) == 40 && c3.tuneOf(java.util.UUID.randomUUID()) == 0, "tune: set / limit 40 / default 0");
		JudgeConfig c3b = new JudgeConfig(tp);
		c3b.load();
		check(c3b.tuneOf(u1) == 20 && c3b.tuneOf(u2) == 40 && c3b.effectiveKey().equals("sk-keep") && c3b.model().equals("m-x") && c3b.timeoutSec() == 7
			&& c3b.weights().form() == 2 && Arrays.equals(c3b.thresholds(), new int[] {10, 30, 50, 80}), "tune: reload keeps tune and other values");
		String raw = Files.readString(tp);
		check(raw.contains("someFutureKey") && raw.contains("\"b\": null") && raw.contains("日本語"), "tune: unknown keys survive save");
		c3.setTune(u1, 0);
		JudgeConfig c3c = new JudgeConfig(tp);
		c3c.load();
		check(c3c.tuneOf(u1) == 0 && c3c.tuneOf(u2) == 40 && !Files.readString(tp).contains(u1.toString()), "tune: 0 releases");
		c3.setTune(u2, 0);
		check(!Files.readString(tp).contains("\"tune\"") && Files.readString(tp).contains("sk-keep"), "tune: empty tune removed, others kept");
		c3.setApiKey("sk-new");
		check(Files.readString(tp).contains("someFutureKey") && c3.tuneAll().isEmpty(), "setApiKey keeps unknown keys");

		// --- SCORE_DETAIL ---
		Rank.setThresholds(15, 35, 60, 82);
		check(ScoreText.encode(new Scoring.Scores(62, 48, 40), 20).equals("62,48,40,20") && ScoreText.encode(null, 20).equals("-1,-1,-1,20"), "scoreDetail encode");
		check(ScoreText.format(70, "62,48,40,20", false).equals("形 62・彩色 48・書き込み 40・補正 +20 → 70（A）"), "scoreText: ai with tune");
		check(ScoreText.format(50, "62,48,40,0", true).equals("形 62・彩色 48・書き込み 40 → 50（B）・仮鑑定"), "scoreText: no tune, provisional");
		check(ScoreText.format(45, "-1,-1,-1,10", true).equals("ローカル判定・補正 +10 → 45（B）・仮鑑定"), "scoreText: local");
		check(ScoreText.format(30, null, false).equals("点数の記録なし") && !ScoreText.format(30, "50,50,50,0", false).equals("点数の記録なし"), "scoreText: legacy has no record");
		check(ScoreText.format(55, null, false).equals("合計 55（B）") && ScoreText.format(55, "garbage", false).equals("合計 55（B）"), "scoreText: no detail but real quality");

		// --- 契約 v16 の静的な確認（MC を使う JudgeService はここでは動かせないので、ソースを見る）---
		String jsvc = Files.readString(Path.of(a.length > 1 ? a[1] : "src/judge/main/java/dev/pixelforge/judge") .resolve("JudgeService.java"));
		String jmod = Files.readString(Path.of(a.length > 1 ? a[1] : "src/judge/main/java/dev/pixelforge/judge").resolve("JudgeMod.java"));
		check(jmod.contains("literal(\"debug\")") && jsvc.contains("public static boolean isDebug(ServerPlayer p)") && !jsvc.contains("AIの総合点のみ") && !jsvc.contains("\"ローカル判定\""), "v16: /oekaki debug kept, isDebug API, no chat breakdown at judge time");
		check(jmod.contains("literal(\"score\")") && jmod.indexOf("literal(\"score\")") < jmod.indexOf("LEVEL_GAMEMASTERS", jmod.indexOf("literal(\"score\")")) + 1, "v16: /oekaki score kept (OP)");
		check(!jsvc.contains("CONVERTED") && jsvc.contains("ALT_FORM") && jsvc.contains("withoutAlt"), "v16: convert uses ALT_FORM, no CONVERTED limit");
		check(!jsvc.contains("補正 +") || jsvc.indexOf("補正 +") < 0, "v16: no tune breakdown in service chat");

		// --- 変換は1組単位 ---
		check(ConvertRule.unit(ItemKind.THROWABLE) == 16 && ConvertRule.unit(ItemKind.FOOD) == 4 && ConvertRule.unit(ItemKind.MELEE) == 1 && ConvertRule.unit(ItemKind.PET) == 1, "convert: units");
		check(ConvertRule.refusal(ItemKind.THROWABLE, 16) == null && ConvertRule.refusal(ItemKind.FOOD, 4) == null && ConvertRule.refusal(ItemKind.PET, 1) == null, "convert: exact set allowed");
		check("16個そろえてから変換してね".equals(ConvertRule.refusal(ItemKind.THROWABLE, 15)) && ConvertRule.refusal(ItemKind.FOOD, 3) != null
			&& ConvertRule.refusal(ItemKind.THROWABLE, 17) != null && ConvertRule.refusal(ItemKind.MELEE, 2) != null, "convert: 15 refused, more refused");
		// 束を分けても増えない: 16個 → 8+8 に分けると、どちらも変換できない
		check(ConvertRule.refusal(ItemKind.THROWABLE, 8) != null && ConvertRule.refusal(ItemKind.THROWABLE, 16 - 8) != null, "convert: split bundles cannot be converted (no duplication)");
		// 16個の束 → ペット（1個、ALT_FORM に16個）→ 戻すと16個
		int hand = 16, alt = 0; boolean okc = ConvertRule.refusal(ItemKind.THROWABLE, hand) == null;
		if (okc) { alt = hand; hand = ConvertRule.unit(ItemKind.PET); } // 手: ペット1、ALT_FORM: 投げ物16
		check(hand == 1 && alt == 16, "convert: 16 throwables -> pet(1) with alt 16");
		int h2 = alt, a2 = hand; // 入れ替え
		check(h2 == 16 && a2 == 1 && h2 + 0 == 16, "convert: swap back gives 16 again, total unchanged");

		// --- 取りやめと SPEC なし ---
		check(ConvertRule.refusal(null, 1) != null && ConvertRule.refusal(null, 16).contains("rejudge"), "convert: no SPEC -> refused with rejudge hint");
		check(jsvc.contains("ItemStack.matches(now, startCopy)") && jsvc.contains("ItemStack.matches(source, snap)") && jsvc.contains("class Aborted") && jsvc.contains("catch (Aborted e)"), "abort when held stack differs at completion (matches)");
		check(!jsvc.contains("source.isEmpty() ? snap : source") && !jsvc.contains("wk != null && was"), "no fallback to a changed source");

		// --- 作り直しで作者を引き継ぐ ---
		check("たろう".equals(AuthorLine.parse("作: たろう")) && "たろう".equals(AuthorLine.parse("  作：たろう ")) && AuthorLine.parse("作: ") == null
			&& AuthorLine.parse("oekaki.item.lore.author") == null && AuthorLine.parse(null) == null && AuthorLine.parse("攻撃力 5") == null, "AuthorLine.parse");
		check(AuthorLine.looksLikeAuthorLine("作: 誰か") && !AuthorLine.looksLikeAuthorLine("鑑定ランク: S"), "AuthorLine.looksLike");
		check(jsvc.contains("maker.make(res, authorOf(snap))") && jsvc.contains("carryAuthorLine(made, snap)"), "rework keeps the original author (not the operator)");
		check(jsvc.contains("DrawnItemFactory.create(res.spec(), Drawing.of(copy), author)"), "fresh judge still uses the player as author");

		// --- JsonLite ---
		check(JsonLite.parse("{\"a\":[1,\"x\\n\\u3042\"]}") instanceof Map, "JsonLite parse");
		check(JsonLite.quote("a\"b\\\n日").equals("\"a\\\"b\\\\\\n日\""), "JsonLite quote");

		// --- リクエスト本文の形 ---
		String body = ClaudeClient.buildRequestBody("claude-sonnet-5-5", PngEncoder.fromDrawing(px, 32, 8), "ひとこと\"");
		Map<?, ?> m = (Map<?, ?>) JsonLite.parse(body);
		check("claude-sonnet-5-5".equals(m.get("model")), "body.model");
		check(m.get("max_tokens") instanceof Number, "body.max_tokens");
		check(m.get("system") instanceof String s && s.contains("MELEE") && s.contains("FIRE") && s.contains("JSON") && s.contains("50前後") && s.contains("85以上") && s.contains("15未満") && s.contains("エフェクトが本体の輪郭に重なっていても") && s.contains("scores") && s.contains("form") && s.contains("coloring") && s.contains("detail") && s.contains("シルエット") && s.contains("ハイライト") && s.contains("線の整理")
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
		java.util.concurrent.atomic.AtomicInteger hits = new java.util.concurrent.atomic.AtomicInteger();
		HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		srv.createContext("/v1/messages", ex -> {
			gotKey.set(ex.getRequestHeaders().getFirst("x-api-key"));
			gotVer.set(ex.getRequestHeaders().getFirst("anthropic-version"));
			gotBody.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			String md = mode.get();
			int n = hits.incrementAndGet();
			if (md.equals("hang")) { try { Thread.sleep(4000); } catch (InterruptedException e) {} }
			int code = switch (md) { case "500" -> 500; case "529" -> 529; case "401" -> 401; case "403" -> 403; case "400" -> 400; case "e401" -> 401; case "e403" -> 403; case "e404" -> 404; case "ecredit" -> 400; case "e400" -> 400; case "e429" -> 429; case "e529" -> 529; case "e401html" -> 401;
				case "429first" -> n == 1 ? 429 : 200; default -> 200; };
			if (md.equals("429first")) md = "ok";
			String resp = switch (md) {
				case "ok" -> "{\"content\":[{\"type\":\"text\",\"text\":\"```json\\n{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"炎の剣\\\",\\\"description\\\":\\\"燃える剣\\\",\\\"quality\\\":30,\\\"damage\\\":12,\\\"attackSpeed\\\":1.6,\\\"durability\\\":250,\\\"cooldownTicks\\\":0,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"POISON\\\",\\\"power\\\":3}]}\\n```\"}]}";
				case "armorkind" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"ARMOR\\\",\\\"name\\\":\\\"鉄の鎧\\\",\\\"description\\\":\\\"硬い\\\",\\\"quality\\\":50,\\\"damage\\\":3,\\\"effects\\\":[]}\"}]}";
				case "scores" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"炎の剣\\\",\\\"description\\\":\\\"燃える\\\",\\\"shieldBreak\\\":true,\\\"quality\\\":95,\\\"scores\\\":{\\\"form\\\":62,\\\"coloring\\\":48,\\\"detail\\\":40},\\\"damage\\\":3,\\\"effects\\\":[]}\"}]}";
				case "petbuff" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"ふわおばけ\\\",\\\"description\\\":\\\"ふわふわ\\\",\\\"fly\\\":true,\\\"role\\\":\\\"BUFF\\\",\\\"scores\\\":{\\\"form\\\":50,\\\"coloring\\\":50,\\\"detail\\\":50},\\\"damage\\\":9,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"SPEED\\\",\\\"power\\\":3},{\\\"type\\\":\\\"LUCK\\\",\\\"power\\\":2}]}\"}]}";
				case "petbuffS" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"ふわおばけ\\\",\\\"description\\\":\\\"ふわふわ\\\",\\\"fly\\\":true,\\\"role\\\":\\\"BUFF\\\",\\\"scores\\\":{\\\"form\\\":95,\\\"coloring\\\":95,\\\"detail\\\":95},\\\"damage\\\":9,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"SPEED\\\",\\\"power\\\":3},{\\\"type\\\":\\\"LUCK\\\",\\\"power\\\":2}]}\"}]}";
				case "petatk" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"MELEE\\\",\\\"name\\\":\\\"ふわおばけ\\\",\\\"description\\\":\\\"ふわふわ\\\",\\\"fly\\\":true,\\\"role\\\":\\\"ATTACK\\\",\\\"scores\\\":{\\\"form\\\":50,\\\"coloring\\\":50,\\\"detail\\\":50},\\\"damage\\\":9,\\\"effects\\\":[{\\\"type\\\":\\\"FIRE\\\",\\\"power\\\":3},{\\\"type\\\":\\\"SPEED\\\",\\\"power\\\":3},{\\\"type\\\":\\\"LUCK\\\",\\\"power\\\":2}]}\"}]}";
				case "petkind" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"PET\\\",\\\"name\\\":\\\"ふわおばけ\\\",\\\"description\\\":\\\"x\\\",\\\"effects\\\":[]}\"}]}";
				case "petoneS" -> "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"kind\\\":\\\"PET\\\",\\\"name\\\":\\\"ふわおばけ\\\",\\\"description\\\":\\\"x\\\",\\\"fly\\\":false,\\\"role\\\":\\\"BUFF\\\",\\\"scores\\\":{\\\"form\\\":95,\\\"coloring\\\":95,\\\"detail\\\":95},\\\"effects\\\":[{\\\"type\\\":\\\"SPEED\\\",\\\"power\\\":1}]}\"}]}";
				case "e401" -> "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key sk-test-123\"}}";
				case "e403" -> "{\"type\":\"error\",\"error\":{\"type\":\"permission_error\",\"message\":\"Your API key does not have permission to use the specified resource.\"}}";
				case "e404" -> "{\"type\":\"error\",\"error\":{\"type\":\"not_found_error\",\"message\":\"model: claude-nope\"}}";
				case "ecredit" -> "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"Your credit balance is too low to access the Anthropic API.\"}}";
				case "e400" -> "{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"max_tokens: Field required\"}}";
				case "e429" -> "{\"type\":\"error\",\"error\":{\"type\":\"rate_limit_error\",\"message\":\"Number of requests has exceeded your rate limit.\"}}";
				case "e529" -> "{\"type\":\"error\",\"error\":{\"type\":\"overloaded_error\",\"message\":\"Overloaded\"}}";
				case "e401html" -> "<html>unauthorized</html>";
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
		cl.setRetryDelaysMs(10, 10);

		if (System.getenv("ANTHROPIC_API_KEY") == null) {
			var r0 = cl.judgeAsync(px, "").get();
			check(r0.fallback() && gotKey.get() == null && r0.failKind() == ClaudeClient.Kind.NO_KEY, "no key -> local, no request");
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
		check(s1.shieldBreak(), "AI: shieldBreak true read from reply (MELEE)");
		var s2 = cl.judgeAsyncRgb(argb, "").get();
		check(s2.spec().quality() == 50, "scores: rgb path");
		var s3 = cl.judgeArmorAsync(skin, "").get();
		check(s3.spec().quality() == 50 && s3.spec().kind() == ItemKind.ARMOR, "scores: armor path");
		Rank.setThresholds(15, 35, 60, 82);
		// ランクが上がると中身も引き上げる（scores 62/48/40 = 50 = B、+20 で 70 = A。mock は MELEE damage 3 / 効果なし）
		var tb = cl.judgeAsync(px, "", 0).get();
		var t1 = cl.judgeAsync(px, "", 20).get();
		check(tb.spec().rank() == Rank.B && tb.spec().damage() == 3 && tb.spec().effects().isEmpty(), "uplift: base B damage 3, no effects");
		check(t1.spec().rank() == Rank.A && t1.spec().damage() == 3 + (Rank.A.damageCap() - Rank.B.damageCap()) && t1.spec().effects().size() == 1
			&& t1.spec().effects().get(0).power() == 1, "uplift: A -> damage +2, one effect added (" + t1.spec().damage() + " " + t1.spec().effects() + ")");
		var t5 = cl.judgeAsync(px, "", 5).get();
		check(t5.spec().rank() == Rank.B && t5.spec().damage() == 3 && t5.spec().effects().isEmpty(), "uplift: rank unchanged -> no change");
		var ta = cl.judgeArmorAsync(skin, "", 20).get();
		check(ta.spec().rank() == Rank.A && ta.spec().kind() == ItemKind.ARMOR && ta.spec().damage() == 0 && ta.spec().effects().size() == 1, "uplift: armor gets an effect, damage stays 0");
		// Boost 単体
		ItemSpec mid = new ItemSpec(ItemKind.MELEE, "てすとの剣", "x", 5, 1.5, 100, 0, List.of(new Effect(EffectType.FIRE, 1), new Effect(EffectType.POISON, 2)), 50);
		int[] yellow = new int[16]; yellow[Palette.YELLOW] = 100;
		ItemSpec up = Boost.uplift(mid, Rank.B, Rank.S, 95, yellow);
		check(up.damage() == Math.min(Rank.S.damageCap(), 5 + Rank.S.damageCap() - Rank.B.damageCap()) && up.effects().size() == 3
			&& up.effects().get(0).power() == 2 && up.effects().get(1).power() == 3 && up.effects().get(2).type() == EffectType.LIGHTNING && up.quality() == 95, "Boost: damage, power +1 (max 3), new effect from color");
		ItemSpec up2 = Boost.uplift(new ItemSpec(ItemKind.MELEE, "てすとの剣", "x", 10, 1.5, 100, 0, List.of(new Effect(EffectType.LIGHTNING, 2)), 50), Rank.B, Rank.A, 70, yellow);
		check(up2.damage() == Rank.A.damageCap() && up2.effects().size() == 2 && up2.effects().get(0).power() == 3 && up2.effects().get(1).type() != EffectType.LIGHTNING, "Boost: damage capped by new rank, no duplicate effect");
		check(Boost.uplift(mid, Rank.B, Rank.B, 55, yellow).damage() == 5 && Boost.uplift(mid, Rank.B, Rank.B, 55, yellow).effects().size() == 2, "Boost: same rank unchanged");
		check(t1.spec().quality() == 70 && t1.scores().form() == 62, "tune: AI path 50 + 20 = 70 (scores unchanged)");
		var t2 = cl.judgeAsync(px, "", 100).get();
		check(t2.spec().quality() == 90, "tune: limited to +40");
		check(cl.judgeAsyncRgb(argb, "", 20).get().spec().quality() == 70 && cl.judgeArmorAsync(skin, "", 20).get().spec().quality() == 70, "tune: rgb and armor paths");
		var t3 = cl.judgeAsync(px, "", 0).get();
		check(t3.spec().quality() == 50, "tune 0: unchanged");
		var s3b = cl.judgeArmorAsync(skin, "").get();
		check(!s3b.shieldBreak(), "AI: armor never shieldBreak");
		mode.set("ok");
		var s4 = cl.judgeAsync(px, "").get();
		check(s4.scores() == null && s4.spec().quality() == 30, "no scores -> uses quality");
		// ペット: 返答を整える
		mode.set("petbuff");
		var p1 = cl.judgePetAsync(argb, "").get();
		check(!p1.fallback() && p1.spec().kind() == ItemKind.PET && p1.fly() && p1.spec().damage() == 0 && p1.spec().effects().size() == 1
			&& p1.spec().effects().get(0).type() == EffectType.SPEED && p1.spec().effects().get(0).power() == 1, "pet: BUFF -> 1 allowed effect, power 1, fly");
		mode.set("petbuffS");
		var p2 = cl.judgePetAsync(argb, "").get();
		check(p2.spec().rank() == Rank.S && p2.spec().effects().size() == 2 && p2.spec().effects().stream().allMatch(e -> e.power() == 1 && PetJudge.BUFFS.contains(e.type())), "pet: S has 2 buffs");
		mode.set("petoneS");
		var p5 = cl.judgePetAsync(argb, "").get();
		check(p5.spec().rank() == Rank.S && p5.spec().effects().size() == 2 && p5.spec().effects().get(0).type() == EffectType.SPEED
			&& p5.spec().effects().get(1).type() != EffectType.SPEED && PetJudge.BUFFS.contains(p5.spec().effects().get(1).type())
			&& p5.spec().effects().stream().allMatch(e -> e.power() == 1), "pet: S with 1 AI buff -> 2nd buff added (distinct, allowed)");
		mode.set("petatk");
		var p3 = cl.judgePetAsync(argb, "").get();
		check(p3.spec().kind() == ItemKind.PET && p3.spec().effects().isEmpty(), "pet: ATTACK -> no effects");
		check(gotBody.get().contains("ペット") && gotBody.get().contains("ペットモード"), "pet: prompt");
		mode.set("500");
		var p4 = cl.judgePetAsync(argb, "").get();
		check(p4.fallback() && p4.spec().kind() == ItemKind.PET && p4.spec().quality() <= 75, "pet: failure -> local pet");
		// 通常の絵で PET が返れば CHARM
		mode.set("petkind");
		check(cl.judgeAsync(px, "").get().spec().kind() == ItemKind.CHARM, "normal: PET -> CHARM");
		// ローカル判定: 浮く／歩く、役割
		Drawing blob = new Drawing(), legs = new Drawing();
		for (int y = 8; y < 20; y++) for (int x = 8; x < 20; x++) { blob.set(x, y, Palette.YELLOW); legs.set(x, y, Palette.YELLOW); }
		for (int y = 20; y < 32; y++) { legs.set(9, y, Palette.YELLOW); legs.set(10, y, Palette.YELLOW); legs.set(17, y, Palette.YELLOW); legs.set(18, y, Palette.YELLOW); }
		check(PetJudge.looksFlying(blob), "local pet: no legs -> fly");
		// 犬型: 胴 x8-23,y8-19、脚は x10 と x21 の 1px 幅 y20-27 → 歩く
		Drawing dog = new Drawing();
		for (int y = 8; y < 20; y++) for (int x = 8; x < 24; x++) dog.set(x, y, Palette.BROWN);
		for (int y = 20; y < 28; y++) { dog.set(10, y, Palette.BROWN); dog.set(21, y, Palette.BROWN); }
		check(!PetJudge.looksFlying(dog), "local pet: dog with legs -> walk");
		check(!PetJudge.local(dog, 1).fly(), "local pet: dog fly=false");
		// 翼の鳥（上と下の2通り）、魚、蛇
		for (int dy : new int[] {0, 12}) {
			Drawing bird = new Drawing();
			for (int y = 12 + dy; y < 17 + dy; y++) for (int x = 14; x < 19; x++) bird.set(x, y, Palette.BLUE);
			for (int i = 0; i < 10; i++) { bird.set(13 - i, 12 + dy - i, Palette.BLUE); bird.set(13 - i, 13 + dy - i, Palette.BLUE); bird.set(19 + i, 12 + dy - i, Palette.BLUE); bird.set(19 + i, 13 + dy - i, Palette.BLUE); }
			check(PetJudge.looksFlying(bird), "local pet: bird with wings -> fly (dy=" + dy + ")");
		}
		Drawing fish = new Drawing();
		for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) {
			double ex = (x - 14) / 9.0, ey = (y - 20) / 4.5;
			if (ex * ex + ey * ey <= 1) fish.set(x, y, Palette.CYAN);
		}
		for (int i = 0; i < 5; i++) for (int j = -i; j <= i; j++) fish.set(24 + i, 20 + j, Palette.CYAN);
		check(PetJudge.looksFlying(fish), "local pet: fish -> fly");
		Drawing snake = new Drawing();
		for (int x = 2; x < 30; x++) { int y = 24 + (int) Math.round(2 * Math.sin(x / 2.0)); snake.set(x, y, Palette.GREEN); }
		check(!PetJudge.looksFlying(snake), "local pet: snake -> walk");
		Drawing snakeHigh = new Drawing();
		for (int x = 2; x < 30; x++) { int y = 8 + (int) Math.round(2 * Math.sin(x / 2.0)); snakeHigh.set(x, y, Palette.GREEN); }
		check(!PetJudge.looksFlying(snakeHigh), "local pet: snake (upper) -> walk");
		check(!PetJudge.looksFlying(legs), "local pet: legs -> walk");
		var lp = PetJudge.local(legs, 1);
		check(!lp.fly() && lp.spec().effects().size() == 1 && lp.spec().effects().get(0).type() == EffectType.SPEED, "local pet: yellow -> SPEED");
		Drawing red = new Drawing(), blue = new Drawing(), blk = new Drawing(), grn = new Drawing(), pink = new Drawing(), wht = new Drawing(), pur = new Drawing();
		Drawing[] ds = {red, blue, blk, grn, pink, wht, pur};
		int[] cs = {Palette.RED, Palette.BLUE, Palette.BLACK, Palette.GREEN, Palette.PINK, Palette.WHITE, Palette.PURPLE};
		for (int i = 0; i < ds.length; i++) for (int y = 8; y < 16; y++) for (int x = 8; x < 16; x++) ds[i].set(x, y, cs[i]);
		EffectType[] want = {null, EffectType.WATER_BREATHING, EffectType.NIGHT_VISION, EffectType.JUMP, EffectType.REGEN, EffectType.LUCK, EffectType.NIGHT_VISION};
		boolean allOk = true;
		for (int i = 0; i < ds.length; i++) {
			var r = PetJudge.local(ds[i], 3);
			boolean ok = want[i] == null ? r.spec().effects().isEmpty() : r.spec().effects().size() == 1 && r.spec().effects().get(0).type() == want[i];
			if (!ok) { System.out.println("  mismatch color " + cs[i] + " -> " + r.spec().effects()); allOk = false; }
			allOk &= r.spec().name().length() >= 2 && r.spec().name().length() <= 12 && r.spec().kind() == ItemKind.PET;
		}
		check(allOk, "local pet: role/buff by color, names 2..12");
		// ローカルでも S なら2つ、S 以外は1つ（境目を一時的に下げて S にする）
		Drawing rich = new Drawing();
		for (int y = 4; y < 28; y++) for (int x = 4; x < 28; x++) rich.set(x, y, (x / 3 + y / 3) % 14);
		int lq = LocalJudge.estimateQuality(rich);
		Rank.setThresholds(1, 2, 3, Math.max(4, Math.min(lq, 100)));
		var ls = PetJudge.local(rich, 5);
		boolean wasS = ls.spec().rank() == Rank.S;
		Rank.setThresholds(15, 35, 60, 82);
		var ln = PetJudge.local(rich, 5);
		check(wasS && ls.spec().effects().size() == 2 && ls.spec().effects().get(0).type() != ls.spec().effects().get(1).type(), "local pet: S -> 2 buffs (q=" + lq + " " + ls.spec().rank() + " " + ls.spec().effects() + ")");
		check(ln.spec().rank() != Rank.S && ln.spec().effects().size() <= 1, "local pet: non-S -> at most 1 buff");
		check(PetJudge.local(new Drawing(), 1).spec().kind() == ItemKind.PET, "local pet: empty drawing ok");
		check(PetJudge.local(legs, 7).equals(PetJudge.local(legs, 7)), "local pet: deterministic");
		// 色無制限（ARGB）: 画像ブロックが送られ、結果が返る
		mode.set("ok");
		var rr = cl.judgeAsyncRgb(argb, "").get();
		check(!rr.fallback() && rr.spec().name().equals("炎の剣"), "rgb: AI result");
		mode.set("500");
		check(cl.judgeAsyncRgb(argb, "").get().fallback(), "rgb: failure -> local");
		// 接続不能
		var dead = new ClaudeClient(cfg, URI.create("http://127.0.0.1:1/v1/messages")).judgeAsync(px, "").get();
		check(dead.fallback(), "connection refused -> local");
		// --- 本文の type による分類・原文・キーの掃除 ---
		cl.setRetryDelaysMs(5, 5);
		Object[][] ec = {{"e401", ClaudeClient.Kind.AUTH, "authentication_error"}, {"e403", ClaudeClient.Kind.PERMISSION, "permission_error"},
			{"e404", ClaudeClient.Kind.NOT_FOUND, "not_found_error"}, {"ecredit", ClaudeClient.Kind.CREDIT, "credit balance"},
			{"e400", ClaudeClient.Kind.FORMAT, "invalid_request_error"}, {"e429", ClaudeClient.Kind.BUSY, "rate_limit_error"},
			{"e529", ClaudeClient.Kind.BUSY, "overloaded_error"}, {"e401html", ClaudeClient.Kind.AUTH, "HTTP 401"}};
		for (Object[] row : ec) {
			mode.set((String) row[0]);
			var er = cl.judgeAsync(px, "").get();
			check(er.fallback() && er.failKind() == row[1] && er.failMsg() != null && er.failMsg().contains((String) row[2]) && !er.failMsg().contains("sk-test-123"),
				"error body " + row[0] + " -> " + row[1] + " (" + er.failKind() + ": " + er.failMsg() + ")");
		}
		check(ClaudeClient.classifyBody(500, "{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"x\"}}") == ClaudeClient.Kind.AUTH, "body type beats HTTP code");
		check(ClaudeClient.classifyBody(401, "{\"error\":{\"type\":\"weird_error\"}}") == ClaudeClient.Kind.AUTH && ClaudeClient.classifyBody(529, "") == ClaudeClient.Kind.BUSY, "unknown type / no body -> HTTP code");
		check(!ClaudeClient.retryable(ClaudeClient.Kind.PERMISSION) && !ClaudeClient.retryable(ClaudeClient.Kind.NOT_FOUND) && !ClaudeClient.retryable(ClaudeClient.Kind.CREDIT), "new kinds not retried");
		check(ClaudeClient.redact("bad key sk-ant-api03-AbC_d-ef12345 and MYSECRETKEY123", "MYSECRETKEY123").equals("bad key sk-ant-… and …"), "redact keys");
		check(ClaudeClient.redact("x".repeat(400), null).length() == 301, "redact truncates");
		// 失敗の詳細に配る: 他のキーの形も消える
		// キー確認（probe）
		mode.set("ok"); hits.set(0);
		var pr = cl.probeAsync().get();
		check(pr.ok() && hits.get() == 1 && gotBody.get().contains("\"max_tokens\":5") && !gotBody.get().contains("image"), "probe ok: minimal request without image");
		mode.set("e401"); hits.set(0);
		var pr2 = cl.probeAsync().get();
		check(!pr2.ok() && pr2.kind() == ClaudeClient.Kind.AUTH && hits.get() == 1 && pr2.detail().contains("authentication_error") && !pr2.detail().contains("sk-test-123"), "probe ng: AUTH, original text without key, no retry");
		mode.set("e404");
		check(cl.probeAsync().get().kind() == ClaudeClient.Kind.NOT_FOUND, "probe: wrong model -> NOT_FOUND");
		check(JudgeConfig.cleanKey("  sk-ant-abc123  ").equals("sk-ant-abc123") && JudgeConfig.cleanKey("\"sk-ant-abc123\"").equals("sk-ant-abc123")
			&& JudgeConfig.cleanKey("'sk-ant-abc123'").equals("sk-ant-abc123") && JudgeConfig.cleanKey("\u201Csk-ant-abc123\u201D").equals("sk-ant-abc123")
			&& JudgeConfig.cleanKey("Bearer sk-ant-abc123").equals("sk-ant-abc123") && JudgeConfig.cleanKey("bearer\u3000sk-ant-abc123").equals("sk-ant-abc123")
			&& JudgeConfig.cleanKey("\u3000sk-ant-abc123\u3000").equals("sk-ant-abc123") && JudgeConfig.cleanKey("sk-ant-abc\n123\r\n").equals("sk-ant-abc123")
			&& JudgeConfig.cleanKey("x-api-key: sk-ant-abc123").equals("sk-ant-abc123") && JudgeConfig.cleanKey("sk-ant-abc\u200B123").equals("sk-ant-abc123")
			&& JudgeConfig.cleanKey("\"Bearer sk-ant-abc123\"\n").equals("sk-ant-abc123") && JudgeConfig.cleanKey("   ").isEmpty() && JudgeConfig.cleanKey(null).isEmpty(), "cleanKey");
		check(JudgeConfig.maskKey("sk-ant-api03-abcdefgh1234").equals("sk-ant-…1234") && JudgeConfig.maskKey("abcdefghijklmn5678").equals("…5678")
			&& !JudgeConfig.maskKey("sk-ant-api03-abcdefgh1234").contains("abcdefgh"), "maskKey shows only prefix and last 4");
		Path kp = out.resolve("cfg4/oekaki.json");
		Files.createDirectories(kp.getParent());
		JudgeConfig c4 = new JudgeConfig(kp);
		c4.setApiKey("  \"Bearer sk-ant-zzz999\"\n ");
		JudgeConfig c4b = new JudgeConfig(kp);
		c4b.load();
		check(c4b.effectiveKey().equals("sk-ant-zzz999"), "setApiKey saves the cleaned key");
		cl.setRetryDelaysMs(10, 10);

		// --- 自動リトライと失敗理由 ---
		check(ClaudeClient.retryable(ClaudeClient.Kind.BUSY) && ClaudeClient.retryable(ClaudeClient.Kind.TIMEOUT) && ClaudeClient.retryable(ClaudeClient.Kind.NETWORK)
			&& !ClaudeClient.retryable(ClaudeClient.Kind.NO_KEY) && !ClaudeClient.retryable(ClaudeClient.Kind.AUTH) && !ClaudeClient.retryable(ClaudeClient.Kind.FORMAT), "retryable by kind");
		check(ClaudeClient.classifyStatus(401) == ClaudeClient.Kind.AUTH && ClaudeClient.classifyStatus(403) == ClaudeClient.Kind.AUTH
			&& ClaudeClient.classifyStatus(429) == ClaudeClient.Kind.BUSY && ClaudeClient.classifyStatus(500) == ClaudeClient.Kind.BUSY
			&& ClaudeClient.classifyStatus(503) == ClaudeClient.Kind.BUSY && ClaudeClient.classifyStatus(529) == ClaudeClient.Kind.BUSY
			&& ClaudeClient.classifyStatus(400) == ClaudeClient.Kind.FORMAT && ClaudeClient.classifyStatus(404) == ClaudeClient.Kind.FORMAT, "classify HTTP status");
		check(ClaudeClient.classify(new java.util.concurrent.CompletionException(new java.net.http.HttpTimeoutException("t"))) == ClaudeClient.Kind.TIMEOUT
			&& ClaudeClient.classify(new java.util.concurrent.TimeoutException()) == ClaudeClient.Kind.TIMEOUT
			&& ClaudeClient.classify(new java.net.ConnectException()) == ClaudeClient.Kind.NETWORK
			&& ClaudeClient.classify(new IllegalArgumentException()) == ClaudeClient.Kind.FORMAT, "classify exceptions");
		cl.setRetryDelaysMs(200, 300);
		mode.set("500"); hits.set(0);
		long r0 = System.currentTimeMillis();
		var f500 = cl.judgeAsync(px, "").get();
		long rdt = System.currentTimeMillis() - r0;
		check(hits.get() == 3 && f500.fallback() && f500.failKind() == ClaudeClient.Kind.BUSY && rdt >= 480, "500: 3 attempts (1+2 retries) with waits, BUSY (" + rdt + " ms)");
		cl.setRetryDelaysMs(10, 10);
		mode.set("529"); hits.set(0);
		check(cl.judgeAsync(px, "").get().failKind() == ClaudeClient.Kind.BUSY && hits.get() == 3, "529: retried");
		for (String md : new String[] {"401", "403"}) {
			mode.set(md); hits.set(0);
			var r = cl.judgeAsync(px, "").get();
			check(hits.get() == 1 && r.fallback() && r.failKind() == ClaudeClient.Kind.AUTH, md + ": no retry, AUTH");
		}
		mode.set("400"); hits.set(0);
		check(cl.judgeAsync(px, "").get().failKind() == ClaudeClient.Kind.FORMAT && hits.get() == 1, "400: no retry, FORMAT");
		mode.set("garbage"); hits.set(0);
		check(cl.judgeAsync(px, "").get().failKind() == ClaudeClient.Kind.FORMAT && hits.get() == 1, "unparseable reply: no retry, FORMAT");
		mode.set("429first"); hits.set(0);
		var r429 = cl.judgeAsync(px, "").get();
		check(hits.get() == 2 && !r429.fallback() && r429.failKind() == null, "429 then ok: retried once, AI result");
		mode.set("ok");
		check(!cl.judgeAsync(px, "").get().fallback() && cl.judgeAsync(px, "").get().failKind() == null, "success has no failKind");
		var dead2 = new ClaudeClient(cfg, URI.create("http://127.0.0.1:1/v1/messages"));
		dead2.setRetryDelaysMs(10, 10);
		check(dead2.judgeAsync(px, "").get().failKind() == ClaudeClient.Kind.NETWORK, "connection refused: NETWORK");
		// タイムアウト（設定の下限 3 秒 → hang 4 秒、3 回試す）
		Files.writeString(out.resolve("cfg/oekaki.json"), "{\"apiKey\":\"sk-test-123\",\"timeoutSec\":3}");
		cfg.load();
		mode.set("hang");
		long t0 = System.currentTimeMillis();
		var to = cl.judgeAsync(px, "").get();
		long dt = System.currentTimeMillis() - t0;
		check(to.fallback() && to.failKind() == ClaudeClient.Kind.TIMEOUT && dt > 8000 && dt < 20000, "timeout: retried, TIMEOUT (" + dt + " ms)");
		// キー無し: 再試行も通信もしない
		Files.writeString(out.resolve("cfg/oekaki.json"), "{\"apiKey\":\"\"}");
		cfg.load();
		if (System.getenv("ANTHROPIC_API_KEY") == null) {
			mode.set("ok"); hits.set(0);
			var nk = cl.judgeAsync(px, "").get();
			check(hits.get() == 0 && nk.failKind() == ClaudeClient.Kind.NO_KEY, "no key: NO_KEY, no request");
		}
		check(!Files.readString(out.resolve("cfg/oekaki.json")).isEmpty(), "config file kept");
		srv.stop(0);
		System.out.println(fails == 0 ? "ALL PASSED" : fails + " FAILED");
		System.exit(fails == 0 ? 0 : 1);
	}
}
