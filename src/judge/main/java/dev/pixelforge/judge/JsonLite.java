package dev.pixelforge.judge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 小さな JSON リーダ／ライタ（MC非依存）。Map / List / String / Double / Boolean / null を返す。 */
public final class JsonLite {
	private JsonLite() {}

	public static Object parse(String text) {
		Reader r = new Reader(text);
		Object v = r.value();
		r.ws();
		if (r.i != text.length()) throw new IllegalArgumentException("trailing characters");
		return v;
	}

	public static String quote(String s) {
		StringBuilder b = new StringBuilder(s.length() + 2).append('"');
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
		return b.append('"').toString();
	}

	private static final class Reader {
		final String s; int i;
		Reader(String s) { this.s = s; }
		void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
		char peek() { if (i >= s.length()) throw new IllegalArgumentException("unexpected end"); return s.charAt(i); }
		Object value() {
			ws();
			char c = peek();
			if (c == '{') return obj();
			if (c == '[') return arr();
			if (c == '"') return string();
			if (s.startsWith("true", i)) { i += 4; return Boolean.TRUE; }
			if (s.startsWith("false", i)) { i += 5; return Boolean.FALSE; }
			if (s.startsWith("null", i)) { i += 4; return null; }
			int st = i;
			while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
			if (st == i) throw new IllegalArgumentException("value expected at " + i);
			return Double.parseDouble(s.substring(st, i));
		}
		Map<String, Object> obj() {
			Map<String, Object> m = new LinkedHashMap<>();
			i++; ws();
			if (peek() == '}') { i++; return m; }
			while (true) {
				ws();
				if (peek() != '"') throw new IllegalArgumentException("key expected at " + i);
				String k = string();
				ws();
				if (peek() != ':') throw new IllegalArgumentException("':' expected at " + i);
				i++;
				m.put(k, value());
				ws();
				char c = peek(); i++;
				if (c == '}') return m;
				if (c != ',') throw new IllegalArgumentException("',' expected at " + (i - 1));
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
				if (c != ',') throw new IllegalArgumentException("',' expected at " + (i - 1));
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
						if (i + 4 > s.length()) throw new IllegalArgumentException("bad \\u");
						b.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
						i += 4;
					}
					default -> b.append(e);
				}
			}
		}
	}
}
