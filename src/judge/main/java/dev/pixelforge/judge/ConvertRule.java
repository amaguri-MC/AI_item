package dev.pixelforge.judge;

import dev.pixelforge.core.ItemKind;

/** 変換（アイテム⇔ペット）は「1組」単位: THROWABLE 16・FOOD 4・他 1。個数が1組ちょうどの時だけ変換できる（増殖防止）。MC非依存。 */
public final class ConvertRule {
	private ConvertRule() {}

	public static int unit(ItemKind k) {
		return switch (k) { case THROWABLE -> 16; case FOOD -> 4; default -> 1; };
	}

	/** 変換してよければ null、だめなら本人に見せる理由。 */
	public static String refusal(ItemKind kind, int count) {
		if (kind == null) return "この作品は変換できないよ（/oekaki rejudge で鑑定してから）"; // SPEC の無い旧作品は個数の規則を確かめられない
		int u = unit(kind);
		if (count == u) return null;
		return u == 1 ? "1個だけにしてから変換してね" : (count < u ? u + "個そろえてから変換してね" : u + "個ちょうどにしてから変換してね");
	}
}
