package dev.pixelforge.judge;

import dev.pixelforge.core.Balance;
import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.LocalJudge;
import dev.pixelforge.core.Palette;
import dev.pixelforge.core.Rank;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** ペット用の判定（ローカル判定と、AI の返答の整え）。MC非依存。 */
public final class PetJudge {
	private PetJudge() {}

	/** 許可するバフ。power は 1 固定。 */
	public static final List<EffectType> BUFFS = List.of(EffectType.SPEED, EffectType.LUCK, EffectType.NIGHT_VISION,
		EffectType.JUMP, EffectType.WATER_BREATHING, EffectType.REGEN);

	/** キャンバスの下 1/4（下 8 行）にほとんど塗りが無ければ「足が地面に着いていない」＝浮く。塗りの 10% 未満なら浮く。 */
	public static boolean looksFlying(Drawing d) {
		int total = d.paintedCount(), bottom = 0;
		if (total == 0) return true;
		int from = Drawing.SIZE - Drawing.SIZE / 4;
		for (int y = from; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) if (d.get(x, y) >= 0) bottom++;
		return bottom * 10 < total;
	}

	/** 色からバフ。ATTACK なら null。 */
	static EffectType roleBuff(int[] counts) {
		int n = 0, dom = 0;
		for (int i = 0; i < 16; i++) { n += counts[i]; if (counts[i] > counts[dom]) dom = i; }
		if (n == 0) return EffectType.LUCK;
		int red = counts[Palette.RED], black = counts[Palette.BLACK];
		if (dom == Palette.RED || red * 100 >= n * 30 || (red > 0 && (red + black) * 2 >= n)) return null;
		return switch (dom) {
			case Palette.YELLOW -> EffectType.SPEED;
			case Palette.GREEN, Palette.LIME -> EffectType.JUMP;
			case Palette.BLUE, Palette.LIGHT_BLUE, Palette.CYAN -> EffectType.WATER_BREATHING;
			case Palette.PURPLE, Palette.BLACK -> EffectType.NIGHT_VISION;
			case Palette.PINK, Palette.MAGENTA -> EffectType.REGEN;
			default -> EffectType.LUCK;
		};
	}

	private static final String[] COLOR_WORDS = {"しろい", "だいだいの", "もものいろの", "そらいろの", "きいろい", "きみどりの", "ピンクの", "はいいろの",
		"うすずみの", "あおみどりの", "むらさきの", "あおい", "ちゃいろの", "みどりの", "あかい", "くろい"};

	/** AI が使えない時のペット判定。quality は LocalJudge の推定（最高 75）。 */
	public static ClaudeClient.JudgeResult local(Drawing d, long seed) {
		int[] counts = new int[16];
		int dom = 0;
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) { int c = d.get(x, y); if (c >= 0) counts[c]++; }
		for (int i = 0; i < 16; i++) if (counts[i] > counts[dom]) dom = i;
		boolean fly = looksFlying(d);
		EffectType buff = roleBuff(counts);
		int quality = d.paintedCount() == 0 ? 0 : LocalJudge.estimateQuality(d);
		Random rnd = new Random(seed * 0x9E3779B97F4A7C15L + d.hashCode());
		String[] flyWords = {"おばけ", "ふわふわ", "とりさん", "ちびフェアリー"}, walkWords = {"どうぶつ", "ころころ", "ちびっこ", "あるきんぼ"};
		String noun = (fly ? flyWords : walkWords)[rnd.nextInt(4)];
		String name = (counts[dom] > 0 ? COLOR_WORDS[dom] : "なぞの") + noun;
		String desc = buff == null ? "敵をつついて助けてくれる、ちいさな相棒。"
			: "いっしょにいると、" + buffPhrase(buff) + "ちいさな相棒。";
		List<Effect> es = buff == null ? List.of() : List.of(new Effect(buff, 1));
		ItemSpec spec = Balance.clamp(new ItemSpec(ItemKind.PET, name, desc, 0, 1.0, 1, 0, es, quality));
		return new ClaudeClient.JudgeResult(spec, true, null, fly);
	}

	static String buffPhrase(EffectType t) {
		return switch (t) {
			case SPEED -> "足が速くなる";
			case JUMP -> "高く跳べる";
			case WATER_BREATHING -> "水の中で息ができる";
			case NIGHT_VISION -> "暗いところが見える";
			case REGEN -> "少しずつ元気になる";
			default -> "運がよくなる";
		};
	}

	/** AI の返答を整える: kind=PET・damage 0、role に合わせて effects（ATTACK は空、BUFF は許可リストのみ・power 1・S は2つ/他は1つ）、fly を読む。 */
	public static ClaudeClient.JudgeResult fix(ClaudeClient.JudgeResult r, String text) {
		boolean fly = false;
		String role = null;
		try {
			int a = text.indexOf('{'), b = text.lastIndexOf('}');
			if (a >= 0 && b > a && JsonLite.parse(text.substring(a, b + 1)) instanceof Map<?, ?> m) {
				fly = Boolean.TRUE.equals(m.get("fly"));
				if (m.get("role") instanceof String s) role = s.strip().toUpperCase();
			}
		} catch (RuntimeException e) {
			// fly=false, role=null のまま
		}
		ItemSpec s = r.spec();
		List<Effect> buffs = new ArrayList<>();
		for (Effect e : s.effects()) {
			if (BUFFS.contains(e.type()) && buffs.stream().noneMatch(x -> x.type() == e.type())) buffs.add(new Effect(e.type(), 1));
		}
		boolean attack = "ATTACK".equals(role) || (!"BUFF".equals(role) && buffs.isEmpty());
		List<Effect> es = new ArrayList<>();
		if (!attack) {
			int max = s.rank() == Rank.S ? 2 : 1;
			for (Effect e : buffs) if (es.size() < max) es.add(e);
			if (es.isEmpty()) es.add(new Effect(EffectType.SPEED, 1));
		}
		ItemSpec out = Balance.clamp(new ItemSpec(ItemKind.PET, s.name(), s.description(), 0, 1.0, s.durability(), 0, es, s.quality()));
		return new ClaudeClient.JudgeResult(out, r.fallback(), r.scores(), fly);
	}
}
