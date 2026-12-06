package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.List;

/** アイテム仕様。生成時に範囲へ丸める（budget は Balance.clamp が担当）。 */
public record ItemSpec(ItemKind kind, String name, String description, int damage, double attackSpeed,
                       int durability, int cooldownTicks, List<Effect> effects, int quality) {
    public static final int NAME_MIN = 2, NAME_MAX = 12, DESC_MAX = 40, MAX_EFFECTS = 3, DEFAULT_QUALITY = 30;

    /** 旧8引数（quality=30 扱い）。 */
    public ItemSpec(ItemKind kind, String name, String description, int damage, double attackSpeed,
                    int durability, int cooldownTicks, List<Effect> effects) {
        this(kind, name, description, damage, attackSpeed, durability, cooldownTicks, effects, DEFAULT_QUALITY);
    }

    public Rank rank() { return Rank.of(quality); }

    public ItemSpec {
        if (kind == null) throw new IllegalArgumentException("kind is null");
        name = name == null ? "" : name.strip();
        if (name.codePointCount(0, name.length()) > NAME_MAX)
            name = name.substring(0, name.offsetByCodePoints(0, NAME_MAX));
        if (name.codePointCount(0, name.length()) < NAME_MIN) name = "名無しの品";
        description = description == null ? "" : description.strip();
        if (description.codePointCount(0, description.length()) > DESC_MAX)
            description = description.substring(0, description.offsetByCodePoints(0, DESC_MAX));
        damage = Math.max(0, Math.min(12, damage));
        attackSpeed = Double.isNaN(attackSpeed) ? 1.0 : Math.max(0.5, Math.min(2.5, attackSpeed));
        durability = Math.max(1, Math.min(2000, durability));
        cooldownTicks = Math.max(0, Math.min(200, cooldownTicks));
        List<Effect> es = new ArrayList<>();
        if (effects != null) for (Effect e : effects) {
            if (e == null || es.size() >= MAX_EFFECTS) continue;
            es.add(e);
        }
        effects = List.copyOf(es);
        quality = Math.max(0, Math.min(100, quality));
    }
}
