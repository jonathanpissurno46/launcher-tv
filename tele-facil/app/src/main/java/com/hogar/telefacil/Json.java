package com.hogar.telefacil;

import java.util.*;

/** Convierte Map, Iterable, texto, números y booleanos en JSON. */
final class Json {
    /** JSON ya hecho, se copia tal cual. */
    static final class Raw { final String s; Raw(String s) { this.s = s; } }

    static String of(Object o) {
        StringBuilder b = new StringBuilder();
        write(b, o);
        return b.toString();
    }

    static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static void write(StringBuilder b, Object o) {
        if (o instanceof Raw) b.append(((Raw) o).s);
        else if (o == null || o instanceof Number || o instanceof Boolean) b.append(o);
        else if (o instanceof Map) {
            String sep = "{";
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                b.append(sep); sep = ",";
                write(b, String.valueOf(e.getKey())); b.append(':'); write(b, e.getValue());
            }
            b.append(sep.equals("{") ? "{}" : "}");
        } else if (o instanceof Iterable) {
            String sep = "[";
            for (Object x : (Iterable<?>) o) { b.append(sep); sep = ","; write(b, x); }
            b.append(sep.equals("[") ? "[]" : "]");
        } else {
            b.append('"');
            for (char c : o.toString().toCharArray()) {
                if (c == '"' || c == '\\') b.append('\\').append(c);
                else if (c < 32 || c == '<') b.append(String.format("\\u%04x", (int) c));
                else b.append(c);
            }
            b.append('"');
        }
    }

    private Json() { }
}
