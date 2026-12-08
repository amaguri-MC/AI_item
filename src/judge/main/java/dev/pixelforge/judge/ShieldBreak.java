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
		for (String w : WORDS) if (name.contains(w)) return true;
		return kind == ItemKind.TOOL && bigHead(d);
	}

	static boolean bigHead(Drawing d) {
		int x0 = 99, x1 = -1, y0 = 99, y1 = -1, n = 0;
		for (int y = 0; y < Drawing.SIZE; y++) for (int x = 0; x < Drawing.SIZE; x++) if (d.get(x, y) >= 0) {
			n++; x0 = Math.min(x0, x); x1 = Math.max(x1, x); y0 = Math.min(y0, y); y1 = Math.max(y1, y);
		}
		if (n < 12) return false;
		int w = x1 - x0 + 1, h = y1 - y0 + 1;
		for (int side = 0; side < 4; side++) {
			boolean horiz = side < 2; // 上・下の端 / 左・右の端
			int len = horiz ? h : w, span = horiz ? w : h;
			int band = Math.max(1, len / 3), cnt = 0;
			for (int i = 0; i < band; i++) {
				int k = (side % 2 == 0) ? i : len - 1 - i;
				for (int j = 0; j < span; j++) {
					int x = horiz ? x0 + j : x0 + k, y = horiz ? y0 + k : y0 + j;
					if (d.get(x, y) >= 0) cnt++;
				}
			}
			if (cnt >= 0.45 * band * span && cnt >= 0.35 * n && span >= 4) return true;
		}
		return false;
	}
}
