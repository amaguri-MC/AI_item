package dev.pixelforge.item;

import dev.pixelforge.core.EffectType;
import java.util.EnumMap;
import java.util.Map;

/** 効果の表示用の情報（記号・色・言語キー）。 */
public final class EffectInfo {
	public record Info(String symbol, int color, String langKey) {}

	private static final Map<EffectType, Info> INFO = new EnumMap<>(EffectType.class);

	private static void put(EffectType t, String symbol, int color) {
		INFO.put(t, new Info(symbol, color, "oekaki.item.effect." + t.name().toLowerCase()));
	}

	static {
		// 記号は BMP 内（バニラのフォントで出る範囲）にしてある
		put(EffectType.FIRE, "♨", 0xFF7A2E);
		put(EffectType.FREEZE, "❄", 0x7FD8FF);
		put(EffectType.POISON, "☠", 0x7BC043);
		put(EffectType.LIGHTNING, "⚡", 0xFFE14D);
		put(EffectType.KNOCKBACK, "➤", 0xE0E0E0);
		put(EffectType.LIFESTEAL, "♥", 0xE0405A);
		put(EffectType.HEAL, "✚", 0xFF8FA3);
		put(EffectType.SPEED, "»", 0x6FE3FF);
		put(EffectType.JUMP, "↑", 0xA8F06A);
		put(EffectType.NIGHT_VISION, "☾", 0xB9A7FF);
		put(EffectType.EXPLOSION, "✹", 0xFF5A36);
		put(EffectType.WATER_BREATHING, "≈", 0x4DA3FF);
		put(EffectType.GLOW, "✦", 0xFFF2A0);
		put(EffectType.LEVITATE, "☁", 0xCFE8FF);
		put(EffectType.MINING, "⚒", 0xC9B38A);
		put(EffectType.LUCK, "☘", 0x5FD38D);
		put(EffectType.REGEN, "♻", 0x66E0A3);
		put(EffectType.RESISTANCE, "⛨", 0xA0AEC0);
	}

	public static Info of(EffectType t) { return INFO.get(t); }

	public static String roman(int power) {
		return switch (power) { case 1 -> "Ⅰ"; case 2 -> "Ⅱ"; default -> "Ⅲ"; };
	}

	private EffectInfo() {}
}
