package dev.pixelforge.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON の読み書き（自前）。parse は最初の { … } を読み、未知の値は捨て、範囲外は丸める。 */
public final class ItemSpecJson {
    private ItemSpecJson() {}

    /** @throws IllegalArgumentException JSON が壊れている／kind が不明で仕様にできない場合 */
    public static ItemSpec parse(String text) {
        if (text == null) throw new IllegalArgumentException("null");
        int start = text.indexOf('{');
        if (start < 0) throw new IllegalArgumentException("JSON object not found");
        Object v;
        try {
            v = new Reader(text, start).value();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("broken JSON: " + e.getMessage(), e);
        }
        if (!(v instanceof Map<?, ?> m)) throw new IllegalArgumentException("not an object");
        ItemKind kind = null;
        if (m.get("kind") instanceof String ks) {
            try { kind = ItemKind.valueOf(ks.strip().toUpperCase()); } catch (IllegalArgumentException ignored) {}
        }
        if (kind == null) throw new IllegalArgumentException("unknown kind");
        String name = m.get("name") instanceof String s ? s : "";
        String desc = m.get("description") instanceof String s ? s : "";
        int damage = (int) Math.round(num(m.get("damage"), 0));
        double speed = num(m.get("attackSpeed"), 1.0);
        int dur = (int) Math.round(num(m.get("durability"), 100));
        int cd = (int) Math.round(num(m.get("cooldownTicks"), 0));
        List<Effect> es = new ArrayList<>();
        if (m.get("effects") instanceof List<?> l) {
            for (Object o : l) {
                if (es.size() >= ItemSpec.MAX_EFFECTS) break;
                if (!(o instanceof Map<?, ?> em) || !(em.get("type") instanceof String ts)) continue;
                EffectType t;
                try { t = EffectType.valueOf(ts.strip().toUpperCase()); } catch (IllegalArgumentException e) { continue; }
                boolean dup = false;
                for (Effect e : es) if (e.type() == t) dup = true;
                if (dup) continue;
                es.add(new Effect(t, (int) Math.round(num(em.get("power"), 1))));
            }
        }
        int quality = (int) Math.round(num(m.get("quality"), ItemSpec.DEFAULT_QUALITY));
        return new ItemSpec(kind, name, desc, damage, speed, dur, cd, es, quality);
    }

    private static double num(Object o, double def) {
        if (o instanceof Number n) { double d = n.doubleValue(); return Double.isFinite(d) ? d : def; }
        if (o instanceof String s) { try { return Double.parseDouble(s.strip()); } catch (NumberFormatException e) { return def; } }
        return def;
    }

    public static String write(ItemSpec s) {
        StringBuilder b = new StringBuilder();
        b.append("{\"kind\":\"").append(s.kind().name()).append("\",\"name\":");
        str(b, s.name());
        b.append(",\"description\":");
        str(b, s.description());
        b.append(",\"damage\":").append(s.damage());
        b.append(",\"attackSpeed\":").append(s.attackSpeed());
        b.append(",\"durability\":").append(s.durability());
        b.append(",\"cooldownTicks\":").append(s.cooldownTicks());
        b.append(",\"effects\":[");
        for (int i = 0; i < s.effects().size(); i++) {
            Effect e = s.effects().get(i);
            if (i > 0) b.append(',');
            b.append("{\"type\":\"").append(e.type().name()).append("\",\"power\":").append(e.power()).append('}');
        }
        b.append("],\"quality\":").append(s.quality());
        return b.append('}').toString();
    }

    private static void str(StringBuilder b, String s) {
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                default -> { if (c < 0x20) b.append(String.format("\\u%04x", (int) c)); else b.append(c); }
            }
        }
        b.append('"');
    }

    /** 最小の JSON リーダ。最初の値を読み終えたら止まる（後続の文字は無視）。 */
    private static final class Reader {
        final String s; int i;
        Reader(String s, int i) { this.s = s; this.i = i; }

        void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
        char peek() { if (i >= s.length()) throw new IllegalStateException("unexpected end"); return s.charAt(i); }

        Object value() {
            ws();
            char c = peek();
            if (c == '{') return obj();
            if (c == '[') return arr();
            if (c == '"') return string();
            if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
            if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
            if (s.startsWith("null", i)) { i += 4; return null; }
            return number();
        }

        Map<String, Object> obj() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++; ws();
            if (peek() == '}') { i++; return m; }
            while (true) {
                ws();
                if (peek() != '"') throw new IllegalStateException("key expected at " + i);
                String k = string();
                ws();
                if (peek() != ':') throw new IllegalStateException("':' expected at " + i);
                i++;
                m.put(k, value());
                ws();
                char c = peek(); i++;
                if (c == '}') return m;
                if (c != ',') throw new IllegalStateException("',' expected at " + (i - 1));
            }
        }

        List<Object> arr() {
            List<Object> l = new ArrayList<>();
            i++; ws();
            if (peek() == ']') { i++; return l; }
            while (true) {
                l.add(value());
                ws();
                char c = peek(); i++;
                if (c == ']') return l;
                if (c != ',') throw new IllegalStateException("',' expected at " + (i - 1));
            }
        }

        String string() {
            StringBuilder b = new StringBuilder();
            i++;
            while (true) {
                char c = peek(); i++;
                if (c == '"') return b.toString();
                if (c != '\\') { b.append(c); continue; }
                char e = peek(); i++;
                switch (e) {
                    case 'n' -> b.append('\n');
                    case 't' -> b.append('\t');
                    case 'r' -> b.append('\r');
                    case 'b' -> b.append('\b');
                    case 'f' -> b.append('\f');
                    case 'u' -> {
                        if (i + 4 > s.length()) throw new IllegalStateException("bad \\u");
                        b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    }
                    default -> b.append(e);
                }
            }
        }

        Double number() {
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            if (st == i) throw new IllegalStateException("value expected at " + i);
            return Double.parseDouble(s.substring(st, i));
        }
    }
}
