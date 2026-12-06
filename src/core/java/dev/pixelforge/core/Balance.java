package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.List;

/** 合計コスト = Σpower + damage/3 ≤ budget。超えたら弱い効果から削る。 */
public final class Balance {
    private Balance() {}
    public static final int DEFAULT_BUDGET = 6;

    public static double cost(ItemSpec s) {
        int p = 0;
        for (Effect e : s.effects()) p += e.power();
        return p + s.damage() / 3.0;
    }

    public static ItemSpec clamp(ItemSpec s) { return clamp(s, DEFAULT_BUDGET); }

    public static ItemSpec clamp(ItemSpec s, int budget) {
        List<Effect> es = new ArrayList<>(s.effects());
        int damage = s.damage();
        // 整数で比較: 3*Σpower + damage ≤ 3*budget
        while (true) {
            int sum = 0;
            for (Effect e : es) sum += e.power();
            if (3 * sum + damage <= 3 * budget) break;
            if (!es.isEmpty()) {
                int idx = 0; // 最も弱い（power最小、同点は後ろ）
                for (int i = 0; i < es.size(); i++) if (es.get(i).power() <= es.get(idx).power()) idx = i;
                Effect w = es.get(idx);
                if (w.power() <= 1) es.remove(idx); else es.set(idx, new Effect(w.type(), w.power() - 1));
            } else if (damage > 0) {
                damage--;
            } else break;
        }
        return new ItemSpec(s.kind(), s.name(), s.description(), damage, s.attackSpeed(), s.durability(),
                s.cooldownTicks(), es);
    }
}
