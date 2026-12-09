package dev.pixelforge.judge;

import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.Rank;

/** 採点の内訳（SCORE_DETAIL "form,coloring,detail,tune"、不明は -1）の作成と表示用の文。OP の確認用。MC非依存。 */
public final class ScoreText {
	private ScoreText() {}

	/** 保存用の文字列。scores が無い（ローカル判定など）ときは "-1,-1,-1,tune"。 */
	public static String encode(Scoring.Scores s, int tune) {
		return s == null ? "-1,-1,-1," + tune : s.form() + "," + s.coloring() + "," + s.detail() + "," + tune;
	}

	/** 「形 62・彩色 48・書き込み 40・補正 +20 → 70（A）」。記録が無い旧作品は「点数の記録なし」。 */
	public static String format(int quality, String detail, boolean provisional) {
		boolean hasDetail = detail != null && !detail.isBlank();
		if (!hasDetail && quality == ItemSpec.DEFAULT_QUALITY) return "点数の記録なし";
		String body = "";
		if (hasDetail) {
			String[] p = detail.split(",");
			try {
				int f = Integer.parseInt(p[0].strip()), c = Integer.parseInt(p[1].strip()), d = Integer.parseInt(p[2].strip());
				int t = p.length > 3 ? Integer.parseInt(p[3].strip()) : 0;
				body = (f < 0 ? "ローカル判定" : "形 " + f + "・彩色 " + c + "・書き込み " + d) + (t > 0 ? "・補正 +" + t : "");
			} catch (RuntimeException e) {
				body = "";
			}
		}
		String tail = quality + "（" + Rank.of(quality).name() + "）" + (provisional ? "・仮鑑定" : "");
		return body.isEmpty() ? "合計 " + tail : body + " → " + tail;
	}
}
