package dev.pixelforge.judge;

/** 説明行の作者行「作: 〇〇」から作者名を読む（作り直しで作者を引き継ぐため）。MC非依存。 */
public final class AuthorLine {
	private AuthorLine() {}

	/** 「作: 〇〇」「作：〇〇」→「〇〇」。作者行でない・名前が空なら null。 */
	public static String parse(String line) {
		if (line == null) return null;
		String t = line.strip();
		if (!t.startsWith("作:") && !t.startsWith("作：")) return null;
		String name = t.substring(2).strip();
		return name.isEmpty() ? null : name;
	}

	public static boolean looksLikeAuthorLine(String line) {
		return line != null && (line.strip().startsWith("作:") || line.strip().startsWith("作："));
	}
}
