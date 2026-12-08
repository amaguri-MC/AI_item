package dev.pixelforge.judge;

import dev.pixelforge.core.Effect;
import dev.pixelforge.core.EffectType;
import dev.pixelforge.core.ItemKind;
import dev.pixelforge.core.ItemSpec;
import dev.pixelforge.core.Palette;
import dev.pixelforge.core.Rank;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 補正（tune）でランクが上がった時に、AI やローカル判定が補正前の点に合わせて作った中身を新しいランクの大きさへ引き上げる。
 * damage は（新ランクの上限 − 元ランクの上限）だけ増やし、各効果の power を +1（新ランクの上限まで）、
 * 効果数が足りなければ絵の色に合う効果を1つ足す。最後の予算の丸めは呼び出し側の Balance.clamp が行う。MC非依存。
 */
public final class Boost {
	private Boost() {}

	/** quality を newQuality にして、from → to のランク差ぶん中身を引き上げた仕様。ペットは対象外（PetJudge が決める）。 */
	public static ItemSpec uplift(ItemSpec s, Rank from, Rank to, int newQuality, int[] counts) {
		if (to.ordinal() <= from.ordinal() || s.kind() == ItemKind.PET) {
			return withQuality(s, s.damage(), s.effects(), newQuality);
		}
		int damage = s.damage();
		if (damage > 0) damage = Math.min(to.damageCap(), damage + (to.damageCap() - from.damageCap()));
		List<Effect> es = new ArrayList<>();
		for (Effect e : s.effects()) es.add(new Effect(e.type(), Math.min(to.maxPower(), e.power() + 1)));
		if (es.size() < to.maxEffects()) {
			EffectType t = pick(es, s.kind(), counts);
			if (t != null) es.add(new Effect(t, 1));
		}
		return withQuality(s, damage, es, newQuality);
	}

	private static ItemSpec withQuality(ItemSpec s, int damage, List<Effect> es, int q) {
		return new ItemSpec(s.kind(), s.name(), s.description(), damage, s.attackSpeed(), s.durability(), s.cooldownTicks(), es, q);
	}

	/** 絵の色の多い順に合う効果を探し、既存と重ならない最初のもの。無ければ全種類から重ならない最初のもの。 */
	static EffectType pick(List<Effect> have, ItemKind kind, int[] counts) {
		Integer[] order = new Integer[16];
		for (int i = 0; i < 16; i++) order[i] = i;
		if (counts != null && counts.length >= 16) Arrays.sort(order, (a, b) -> counts[b] != counts[a] ? Integer.compare(counts[b], counts[a]) : Integer.compare(a, b));
		for (int c : order) {
			if (counts != null && counts.length >= 16 && counts[c] == 0) break;
			EffectType t = effectFor(c, kind);
			if (have.stream().noneMatch(e -> e.type() == t)) return t;
		}
		for (EffectType t : EffectType.values()) if (have.stream().noneMatch(e -> e.type() == t)) return t;
		return null;
	}

	static EffectType effectFor(int color, ItemKind kind) {
		boolean offense = kind == ItemKind.MELEE || kind == ItemKind.RANGED || kind == ItemKind.THROWABLE || kind == ItemKind.TOOL;
		return switch (color) {
			case Palette.RED, Palette.ORANGE -> EffectType.FIRE;
			case Palette.LIGHT_BLUE, Palette.CYAN -> EffectType.FREEZE;
			case Palette.LIME, Palette.GREEN -> EffectType.POISON;
			case Palette.YELLOW -> EffectType.LIGHTNING;
			case Palette.PINK, Palette.MAGENTA -> offense ? EffectType.LIFESTEAL : EffectType.REGEN;
			case Palette.WHITE -> EffectType.GLOW;
			case Palette.PURPLE -> EffectType.LEVITATE;
			case Palette.BLUE -> EffectType.WATER_BREATHING;
			case Palette.BLACK -> EffectType.EXPLOSION;
			case Palette.BROWN, Palette.GRAY, Palette.LIGHT_GRAY -> offense ? EffectType.KNOCKBACK : EffectType.RESISTANCE;
			default -> EffectType.LUCK;
		};
	}
}
