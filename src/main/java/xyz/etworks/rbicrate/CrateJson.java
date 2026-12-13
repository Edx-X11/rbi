package xyz.etworks.rbicrate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small, dependency-free JSON reader and writer (RFC 8259).
 *
 * <p>Parsing gives {@link LinkedHashMap} for objects (key order kept), {@link ArrayList} for arrays,
 * {@link String}, {@link Boolean}, {@code null}, and numbers as {@link Long} when they are whole and fit, otherwise
 * {@link BigInteger} or {@link BigDecimal}. Duplicate keys, trailing commas, comments, a byte order mark and
 * nesting deeper than {@value #MAX_DEPTH} levels are refused.
 *
 * <p>Writing takes the same types (plus any {@link Number}, {@link Map} with string keys and {@link Collection})
 * and produces two-space indented output with a trailing newline, the layout every {@code rbi-crate.json} uses.
 */
public final class CrateJson {

    /** Deepest nesting the parser accepts, so hostile input can't exhaust the stack. */
    public static final int MAX_DEPTH = 256;

    private CrateJson() {
    }

    /** Thrown for text that isn't valid JSON. The message says where. */
    public static final class JsonException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        private final int offset;

        JsonException(String message, int offset) {
            super(message + " (at character " + offset + ")");
            this.offset = offset;
        }

        /** Character offset in the input where the problem was found. */
        public int offset() {
            return offset;
        }
    }

    // ------------------------------------------------------------------------------------------------ parsing

    /** Parses one JSON value; anything but whitespace after it is an error. */
    public static Object parse(String text) {
        Parser p = new Parser(text);
        if (!text.isEmpty() && text.charAt(0) == '\uFEFF') {
            throw new JsonException("JSON must not start with a byte order mark", 0);
        }
        p.skipWhitespace();
        Object value = p.value(0);
        p.skipWhitespace();
        if (p.pos != text.length()) {
            throw new JsonException("Unexpected text after the JSON value", p.pos);
        }
        return value;
    }

    private static final class Parser {
        private final String s;
        private int pos;

        Parser(String s) {
            this.s = s;
        }

        void skipWhitespace() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
                else break;
            }
        }

        JsonException error(String message) {
            return new JsonException(message, pos);
        }

        Object value(int depth) {
            if (depth > MAX_DEPTH) throw error("JSON is nested too deeply");
            if (pos >= s.length()) throw error("Unexpected end of JSON");
            char c = s.charAt(pos);
            return switch (c) {
                case '{' -> object(depth);
                case '[' -> array(depth);
                case '"' -> string();
                case 't' -> literal("true", Boolean.TRUE);
                case 'f' -> literal("false", Boolean.FALSE);
                case 'n' -> literal("null", null);
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) yield number();
                    throw error("Unexpected character '" + printable(c) + "'");
                }
            };
        }

        Object literal(String word, Object result) {
            if (!s.startsWith(word, pos)) throw error("Expected " + word);
            pos += word.length();
            return result;
        }

        Map<String, Object> object(int depth) {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // {
            skipWhitespace();
            if (peek() == '}') {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (peek() != '"') throw error("Expected a quoted key");
                int keyAt = pos;
                String key = string();
                skipWhitespace();
                if (peek() != ':') throw error("Expected ':' after a key");
                pos++;
                skipWhitespace();
                Object v = value(depth + 1);
                if (map.containsKey(key)) throw new JsonException("Duplicate key \"" + key + "\"", keyAt);
                map.put(key, v);
                skipWhitespace();
                char c = peek();
                if (c == ',') {
                    pos++;
                    skipWhitespace();
                    if (peek() == '}') throw error("Trailing comma in object");
                } else if (c == '}') {
                    pos++;
                    return map;
                } else {
                    throw error("Expected ',' or '}' in object");
                }
            }
        }

        List<Object> array(int depth) {
            List<Object> list = new ArrayList<>();
            pos++; // [
            skipWhitespace();
            if (peek() == ']') {
                pos++;
                return list;
            }
            while (true) {
                skipWhitespace();
                list.add(value(depth + 1));
                skipWhitespace();
                char c = peek();
                if (c == ',') {
                    pos++;
                    skipWhitespace();
                    if (peek() == ']') throw error("Trailing comma in array");
                } else if (c == ']') {
                    pos++;
                    return list;
                } else {
                    throw error("Expected ',' or ']' in array");
                }
            }
        }

        char peek() {
            if (pos >= s.length()) throw error("Unexpected end of JSON");
            return s.charAt(pos);
        }

        String string() {
            pos++; // opening quote
            StringBuilder sb = null;
            int start = pos;
            while (true) {
                if (pos >= s.length()) throw error("Unterminated string");
                char c = s.charAt(pos);
                if (c == '"') {
                    String out = sb == null ? s.substring(start, pos) : sb.append(s, start, pos).toString();
                    pos++;
                    return out;
                }
                if (c < 0x20) throw error("Control character in string");
                if (c == '\\') {
                    if (sb == null) sb = new StringBuilder();
                    sb.append(s, start, pos);
                    pos++;
                    if (pos >= s.length()) throw error("Unterminated escape");
                    char e = s.charAt(pos);
                    switch (e) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 >= s.length()) throw error("Short \\u escape");
                            int code = 0;
                            for (int i = 1; i <= 4; i++) {
                                int d = Character.digit(s.charAt(pos + i), 16);
                                if (d < 0) throw error("Bad \\u escape");
                                code = code * 16 + d;
                            }
                            sb.append((char) code);
                            pos += 4;
                        }
                        default -> throw error("Unknown escape \\" + printable(e));
                    }
                    pos++;
                    start = pos;
                } else {
                    pos++;
                }
            }
        }

        Number number() {
            int start = pos;
            if (peek() == '-') pos++;
            if (pos >= s.length()) throw error("Bad number");
            char c = s.charAt(pos);
            if (c == '0') {
                pos++;
            } else if (c >= '1' && c <= '9') {
                while (pos < s.length() && Character.isDigit(s.charAt(pos)) && s.charAt(pos) < 128) pos++;
            } else {
                throw error("Bad number");
            }
            boolean whole = true;
            if (pos < s.length() && s.charAt(pos) == '.') {
                whole = false;
                pos++;
                int digits = pos;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
                if (pos == digits) throw error("Bad number: no digits after '.'");
            }
            if (pos < s.length() && (s.charAt(pos) == 'e' || s.charAt(pos) == 'E')) {
                whole = false;
                pos++;
                if (pos < s.length() && (s.charAt(pos) == '+' || s.charAt(pos) == '-')) pos++;
                int digits = pos;
                while (pos < s.length() && s.charAt(pos) >= '0' && s.charAt(pos) <= '9') pos++;
                if (pos == digits) throw error("Bad number: no digits in exponent");
            }
            String text = s.substring(start, pos);
            if (whole) {
                BigInteger big = new BigInteger(text);
                return big.bitLength() < 64 ? (Number) big.longValue() : big;
            }
            return new BigDecimal(text);
        }

        private static String printable(char c) {
            return c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c);
        }
    }

    // ------------------------------------------------------------------------------------------------ writing

    /** Writes a value as indented JSON with a trailing newline. */
    public static String write(Object value) {
        StringBuilder sb = new StringBuilder();
        write(sb, value, 0);
        sb.append('\n');
        return sb.toString();
    }

    /** Writes a value as compact single-line JSON. */
    public static String writeCompact(Object value) {
        StringBuilder sb = new StringBuilder();
        writeCompact(sb, value);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v, int indent) {
        if (v instanceof Map<?, ?> m) {
            if (m.isEmpty()) {
                sb.append("{}");
                return;
            }
            sb.append("{\n");
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                pad(sb, indent + 1);
                quote(sb, key(e.getKey()));
                sb.append(": ");
                write(sb, e.getValue(), indent + 1);
                if (++i < m.size()) sb.append(',');
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append('}');
        } else if (v instanceof Collection<?> c) {
            if (c.isEmpty()) {
                sb.append("[]");
                return;
            }
            boolean simple = c.stream().allMatch(x -> x == null || x instanceof String || x instanceof Number || x instanceof Boolean);
            if (simple && c.size() <= 8) {
                sb.append('[');
                int i = 0;
                for (Object x : c) {
                    if (i++ > 0) sb.append(", ");
                    write(sb, x, indent);
                }
                sb.append(']');
                return;
            }
            sb.append("[\n");
            int i = 0;
            for (Object x : c) {
                pad(sb, indent + 1);
                write(sb, x, indent + 1);
                if (++i < c.size()) sb.append(',');
                sb.append('\n');
            }
            pad(sb, indent);
            sb.append(']');
        } else {
            scalar(sb, v);
        }
    }

    private static void writeCompact(StringBuilder sb, Object v) {
        if (v instanceof Map<?, ?> m) {
            sb.append('{');
            int i = 0;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (i++ > 0) sb.append(',');
                quote(sb, key(e.getKey()));
                sb.append(':');
                writeCompact(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof Collection<?> c) {
            sb.append('[');
            int i = 0;
            for (Object x : c) {
                if (i++ > 0) sb.append(',');
                writeCompact(sb, x);
            }
            sb.append(']');
        } else {
            scalar(sb, v);
        }
    }

    private static String key(Object k) {
        if (k instanceof String s) return s;
        throw new IllegalArgumentException("JSON object keys must be strings, not " + (k == null ? "null" : k.getClass().getSimpleName()));
    }

    private static void scalar(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            quote(sb, s);
        } else if (v instanceof Boolean b) {
            sb.append(b);
        } else if (v instanceof Double d) {
            if (d.isNaN() || d.isInfinite()) throw new IllegalArgumentException("JSON has no NaN or infinity");
            sb.append(d == Math.rint(d) && Math.abs(d) < 1e15 ? String.valueOf(d.longValue()) : d.toString());
        } else if (v instanceof Float f) {
            scalar(sb, (double) f);
        } else if (v instanceof BigDecimal bd) {
            sb.append(bd.toString());
        } else if (v instanceof Number n) {
            sb.append(n.toString());
        } else {
            throw new IllegalArgumentException("Can't write " + v.getClass().getSimpleName() + " as JSON");
        }
    }

    private static void pad(StringBuilder sb, int indent) {
        sb.append("  ".repeat(indent));
    }

    /** Appends {@code s} as a JSON string literal. Non-ASCII stays as UTF-8; control characters are escaped. */
    public static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20 || c == '\u2028' || c == '\u2029') sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
    }
}
