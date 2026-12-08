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

	/**
	 * 浮く（true）か歩く（false）か。外接箱で見る:
	 * 1. 下 25% に、胴より細い縦長の塗りの塊が2本以上離れて並ぶ＝脚 → 歩く
	 * 2. 脚が無く、細長い横線（蛇など: 横長で塗りがまばら）→ 歩く
	 * 3. 脚が無く、外接箱が上寄り（下 1/3 に何も無い）→ 浮く
	 * 4. 脚が無く、左右に胴より高く伸びる翼っぽい張り出しがある → 浮く
	 * 5. 脚が無く、横長でずんぐりした塊（魚など）→ 浮く
	 * 6. どれでもなければ歩く。
	 */
	public static boolean looksFlying(Drawing d) {
		int n = d.paintedCount();
		if (n == 0) return false;
		int x0 = 99, x1 = -1, y0 = 99, y1 = -1;
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) if (d.get(x, y) >= 0) {
			x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
		}
		int w = x1 - x0 + 1, h = y1 - y0 + 1;
		double fill = n / (double) (w * h);
		if (countLegs(d, x0, x1, y0, y1) >= 2) return false;
		if (w >= 2.5 * h && fill < 0.5) return false;
		if (y1 <= 21) return true;
		if (hasWings(d, x0, x1, y0, y1)) return true;
		return w >= 1.4 * h && fill >= 0.5;
	}

	/** 下 25%（切り上げ）の帯の中で、幅が外接箱の 1/3 以下で、幅より高い塗りの塊（4近傍）の数。 */
	static int countLegs(Drawing d, int x0, int x1, int y0, int y1) {
		int w = x1 - x0 + 1, h = y1 - y0 + 1;
		int rows = Math.max(1, (h + 3) / 4), top = y1 - rows + 1;
		boolean[][] seen = new boolean[Drawing.SIZE][Drawing.SIZE];
		int legs = 0;
		for (int y = top; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			if (seen[y][x] || d.get(x, y) < 0) continue;
			int minX = x, maxX = x, minY = y, maxY = y;
			java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
			q.add(new int[] {x, y}); seen[y][x] = true;
			while (!q.isEmpty()) {
				int[] c = q.poll();
				minX = Math.min(minX, c[0]); maxX = Math.max(maxX, c[0]); minY = Math.min(minY, c[1]); maxY = Math.max(maxY, c[1]);
				int[][] nb = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
				for (int[] dd : nb) {
					int nx = c[0] + dd[0], ny = c[1] + dd[1];
					if (nx < x0 || nx > x1 || ny < top || ny > y1 || seen[ny][nx] || d.get(nx, ny) < 0) continue;
					seen[ny][nx] = true; q.add(new int[] {nx, ny});
				}
			}
			int cw = maxX - minX + 1, ch = maxY - minY + 1;
			if (cw * 3 <= w && ch >= 2 && ch > cw) legs++;
		}
		return legs;
	}

	/** 左右の端の 30% に塗りが4画素以上あり、どちらも中央部より平均して高い（上に伸びる）位置にある。 */
	static boolean hasWings(Drawing d, int x0, int x1, int y0, int y1) {
		int w = x1 - x0 + 1;
		double lim = 0.3 * w;
		long ln = 0, rn = 0, cn = 0; double ls = 0, rs = 0, cs = 0;
		for (int y = y0; y <= y1; y++) for (int x = x0; x <= x1; x++) {
			if (d.get(x, y) < 0) continue;
			if (x - x0 < lim) { ln++; ls += y; }
			else if (x1 - x < lim) { rn++; rs += y; }
			else { cn++; cs += y; }
		}
		if (ln < 4 || rn < 4 || cn == 0) return false;
		double cm = cs / cn;
		return ls / ln < cm - 0.5 && rs / rn < cm - 0.5;
	}

	/** 色からバフ。ATTACK なら null。 */
	static EffectType roleBuff(int[] counts) {
		int n = 0, dom = 0;
		for (int i = 0; i < 16; i++) { n += counts[i]; if (counts[i] > counts[dom]) dom = i; }
		if (n == 0) return EffectType.LUCK;
		int red = counts[Palette.RED], black = counts[Palette.BLACK];
		if (dom == Palette.RED || red * 100 >= n * 30 || (red > 0 && (red + black) * 2 >= n)) return null;
		return buffForColor(dom);
	}

	/** 色に合うバフ。 */
	static EffectType buffForColor(int color) {
		return switch (color) {
			case Palette.YELLOW -> EffectType.SPEED;
			case Palette.GREEN, Palette.LIME -> EffectType.JUMP;
			case Palette.BLUE, Palette.LIGHT_BLUE, Palette.CYAN -> EffectType.WATER_BREATHING;
			case Palette.PURPLE, Palette.BLACK -> EffectType.NIGHT_VISION;
			case Palette.PINK, Palette.MAGENTA -> EffectType.REGEN;
			default -> EffectType.LUCK;
		};
	}

	static int[] counts(Drawing d) {
		int[] counts = new int[16];
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) { int c = d.get(x, y); if (c >= 0) counts[c]++; }
		return counts;
	}

	/** 許可リストの重ならない効果を、絵の色の多い順（合う効果）→ リスト順で max 個になるまで足す。 */
	static void completeBuffs(List<Effect> es, int max, int[] counts) {
		Integer[] order = new Integer[16];
		for (int i = 0; i < 16; i++) order[i] = i;
		java.util.Arrays.sort(order, (a, b) -> counts[b] != counts[a] ? Integer.compare(counts[b], counts[a]) : Integer.compare(a, b));
		for (int i = 0; i < 16 && es.size() < max; i++) {
			if (counts[order[i]] == 0) break;
			add(es, buffForColor(order[i]));
		}
		for (EffectType t : BUFFS) if (es.size() < max) add(es, t);
	}

	private static void add(List<Effect> es, EffectType t) {
		if (es.size() < 2 && BUFFS.contains(t) && es.stream().noneMatch(e -> e.type() == t)) es.add(new Effect(t, 1));
	}

	private static final String[] COLOR_WORDS = {"しろい", "だいだいの", "もものいろの", "そらいろの", "きいろい", "きみどりの", "ピンクの", "はいいろの",
		"うすずみの", "あおみどりの", "むらさきの", "あおい", "ちゃいろの", "みどりの", "あかい", "くろい"};

	/** AI が使えない時のペット判定。quality は LocalJudge の推定（最高 75）。 */
	public static ClaudeClient.JudgeResult local(Drawing d, long seed) { return local(d, seed, 0); }

	public static ClaudeClient.JudgeResult local(Drawing d, long seed, int tune) {
		int[] counts = counts(d);
		int dom = 0;
		for (int i = 0; i < 16; i++) if (counts[i] > counts[dom]) dom = i;
		boolean fly = looksFlying(d);
		EffectType buff = roleBuff(counts);
		int quality = Scoring.tuned(d.paintedCount() == 0 ? 0 : LocalJudge.estimateQuality(d), tune);
		Random rnd = new Random(seed * 0x9E3779B97F4A7C15L + d.hashCode());
		String[] flyWords = {"おばけ", "ふわふわ", "とりさん", "ちびフェアリー"}, walkWords = {"どうぶつ", "ころころ", "ちびっこ", "あるきんぼ"};
		String noun = (fly ? flyWords : walkWords)[rnd.nextInt(4)];
		String name = (counts[dom] > 0 ? COLOR_WORDS[dom] : "なぞの") + noun;
		String desc = buff == null ? "敵をつついて助けてくれる、ちいさな相棒。"
			: "いっしょにいると、" + buffPhrase(buff) + "ちいさな相棒。";
		List<Effect> es = new ArrayList<>();
		if (buff != null) {
			es.add(new Effect(buff, 1));
			completeBuffs(es, Rank.of(quality) == Rank.S ? 2 : 1, counts); // ローカルは最高 75 だが、境目の設定次第で S になり得る
		}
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
	public static ClaudeClient.JudgeResult fix(ClaudeClient.JudgeResult r, String text, int[] counts) {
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
			completeBuffs(es, max, counts); // 足りない分は絵の色に合う効果で埋める（S は2つ、他は1つ）
		}
		ItemSpec out = Balance.clamp(new ItemSpec(ItemKind.PET, s.name(), s.description(), 0, 1.0, s.durability(), 0, es, s.quality()));
		return new ClaudeClient.JudgeResult(out, r.fallback(), r.scores(), fly);
	}
}
