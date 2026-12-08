package dev.pixelforge.judge;

import dev.pixelforge.core.Drawing;
import dev.pixelforge.core.ItemKind;
import java.util.List;
import java.util.Map;

/** 盾割り（重く振り下ろす武器）の判定。MC非依存。 */
public final class ShieldBreak {
	private ShieldBreak() {}

	/** 名前にこれが入っていれば盾割り（ローカル判定）。 */
	public static final List<String> WORDS = List.of("斧", "ハンマー", "槌", "メイス", "大剣", "こん棒", "大鎌");

	/** 名前にこれが入っていれば常に盾割りなし。 */
	public static final List<String> LIGHT = List.of("シャベル", "ショベル", "スコップ", "つるはし", "ツルハシ", "ピッケル");

	/** 返答 JSON の "shieldBreak"。無い・壊れていれば false。 */
	public static boolean parse(String text) {
		try {
			int a = text.indexOf('{'), b = text.lastIndexOf('}');
			if (a < 0 || b <= a) return false;
			return JsonLite.parse(text.substring(a, b + 1)) instanceof Map<?, ?> m && Boolean.TRUE.equals(m.get("shieldBreak"));
		} catch (RuntimeException e) {
			return false;
		}
	}

	/** ローカル判定の結果に盾割りを付ける。 */
	public static ClaudeClient.JudgeResult local(ClaudeClient.JudgeResult r, Drawing d) {
		return r.withShield(isHeavy(r.spec().kind(), r.spec().name(), d));
	}

	/** 名前の語、または TOOL で頭（上下左右どれかの端の 1/3）が大きく詰まった形（つるはしの細い弧は対象外）。 */
	public static boolean isHeavy(ItemKind kind, String name, Drawing d) {
		if (kind != ItemKind.MELEE && kind != ItemKind.TOOL) return false;
		for (String w : LIGHT) if (name.contains(w)) return false; // シャベル・つるはし系は形に関係なく付けない
		for (String w : WORDS) if (name.contains(w)) return true;
		return kind == ItemKind.TOOL && bigHead(d);
	}

	/**
	 * 頭が柄に対して左右（柄に直交する向き）に大きく張り出す T 字・斧の片刃だけ true:
	 * 絵の上下左右どれかの端の 1/3 を頭、反対側の端の 1/3 を柄として、頭の幅が柄の幅の 2.5 倍以上、
	 * 柄の縁から片側へ 4 画素以上はみ出し、頭の領域が 55% 以上詰まっていること（つるはしの細い弧・幅の狭いシャベルの刃は対象外）。
	 */
	static boolean bigHead(Drawing d) {
		int x0 = 99, x1 = -1, y0 = 99, y1 = -1, n = 0;
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) if (d.get(x, y) >= 0) {
			n++; x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
		}
		if (n < 12) return false;
		int w = x1 - x0 + 1, h = y1 - y0 + 1;
		for (int side = 0; side < 4; side++) {
			boolean vertical = side < 2; // 柄が縦（頭は上か下の端）か、横（頭は左か右の端）か
			int len = vertical ? h : w;
			int band = Math.max(1, len / 3);
			if (band < 3) continue;
			boolean headFirst = side % 2 == 0;
			int hs = 99, he = -1, hc = 0, ks = 99, ke = -1; // 頭の横方向の範囲・画素数、柄の横方向の範囲
			for (int i = 0; i < len; i++) {
				boolean inHead = headFirst ? i < band : i >= len - band;
				boolean inHandle = headFirst ? i >= len - band : i < band;
				if (!inHead && !inHandle) continue;
				int a0 = vertical ? y0 + i : x0 + i;
				for (int j = 0; j < (vertical ? w : h); j++) {
					int x = vertical ? x0 + j : a0, y = vertical ? a0 : y0 + j;
					if (d.get(x, y) < 0) continue;
					if (inHead) { hs = Math.min(hs, j); he = Math.max(he, j); hc++; }
					else { ks = Math.min(ks, j); ke = Math.max(ke, j); }
				}
			}
			if (he < 0 || ke < 0) continue;
			int headSpan = he - hs + 1, handle = ke - ks + 1;
			int overhang = Math.max(ks - hs, he - ke);
			boolean dense = hc >= 0.55 * headSpan * band;
			if (headSpan >= 2.5 * handle && overhang >= 4 && dense) return true;
		}
		return false;
	}

	/** 名前がシャベル・つるはし系なら true（AI が盾割りを返しても付けない）。 */
	public static boolean isLightName(String name) {
		if (name == null) return false;
		for (String w : LIGHT) if (name.contains(w)) return true;
		return false;
	}
}
