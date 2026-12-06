package dev.pixelforge.core;

import java.util.Objects;

/** 効果。power は 1..3 に丸める。 */
public record Effect(EffectType type, int power) {
    public Effect {
        Objects.requireNonNull(type);
        power = Math.max(1, Math.min(3, power));
    }
}
