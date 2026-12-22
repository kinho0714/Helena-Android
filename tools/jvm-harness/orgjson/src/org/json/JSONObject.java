package org.json;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/**
 * Test-only reimplementation compatible with org.json:json:20240303 (JSON-java), the library the
 * project declares as testImplementation. Insertion order is kept (LinkedHashMap) for deterministic
 * output. Not shipped in the app; the APK uses Android's org.json.
 */
public class JSONObject {
    private static final class Null {
        @Override protected final Object clone() { return this; }
        @Override public boolean equals(Object object) { return object == null || object == this; }
        @Override public int hashCode() { return 0; }
        @Override public String toString() { return "null"; }
    }

    public static final Object NULL = new Null();

    private final Map<String, Object> map;

    public JSONObject() { this.map = new LinkedHashMap<>(); }

    public JSONObject(JSONTokener x) throws JSONException {
        this();
        char c;
        String key;
        if (x.nextClean() != '{') throw x.syntaxError("A JSONObject text must begin with '{'");
        for (;;) {
            c = x.nextClean();
            switch (c) {
                case 0: throw x.syntaxError("A JSONObject text must end with '}'");
                case '}': return;
                default:
                    x.back();
                    key = x.nextValue().toString();
            }
            c = x.nextClean();
            if (c != ':') throw x.syntaxError("Expected a ':' after a key");
            if (key != null) {
                if (this.opt(key) != null) throw x.syntaxError("Duplicate key \"" + key + "\"");
                Object value = x.nextValue();
                if (value != null) this.put(key, value);
            }
            switch (x.nextClean()) {
                case ';':
                case ',':
                    if (x.nextClean() == '}') return;
                    if (x.end()) throw x.syntaxError("A JSONObject text must end with '}'");
                    x.back();
                    break;
                case '}':
                    return;
                default:
                    throw x.syntaxError("Expected a ',' or '}'");
            }
        }
    }

    public JSONObject(String source) throws JSONException { this(new JSONTokener(source)); }

    public JSONObject(Map<?, ?> m) {
        this();
        if (m != null) {
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (e.getKey() == null) throw new NullPointerException("Null key.");
                Object value = e.getValue();
                if (value != null) map.put(String.valueOf(e.getKey()), wrap(value));
            }
        }
    }

    public JSONObject(JSONObject jo, String... names) {
        this();
        for (String name : names) {
            Object v = jo.opt(name);
            if (v != null) map.put(name, v);
        }
    }

    // ---- access -----------------------------------------------------------------------------

    public Object opt(String key) { return key == null ? null : map.get(key); }

    public Object get(String key) throws JSONException {
        if (key == null) throw new JSONException("Null key.");
        Object object = opt(key);
        if (object == null) throw new JSONException("JSONObject[" + quote(key) + "] not found.");
        return object;
    }

    public boolean has(String key) { return map.containsKey(key); }
    public boolean isNull(String key) { return NULL.equals(opt(key)); }
    public int length() { return map.size(); }
    public boolean isEmpty() { return map.isEmpty(); }
    public Iterator<String> keys() { return keySet().iterator(); }
    public Set<String> keySet() { return map.keySet(); }
    public Object remove(String key) { return map.remove(key); }
    public void clear() { map.clear(); }

    public JSONArray names() {
        if (map.isEmpty()) return null;
        return new JSONArray(map.keySet());
    }

    public static String[] getNames(JSONObject jo) {
        if (jo.isEmpty()) return null;
        return jo.keySet().toArray(new String[jo.length()]);
    }

    private static JSONException wrongValueFormatException(String key, String valueType, Object value, Throwable cause) {
        if (value == null) {
            return new JSONException("JSONObject[" + quote(key) + "] is not a " + valueType + " (null).", cause);
        }
        if (value instanceof Map || value instanceof Iterable || value instanceof JSONObject) {
            return new JSONException("JSONObject[" + quote(key) + "] is not a " + valueType + " (" + value.getClass() + ").", cause);
        }
        return new JSONException("JSONObject[" + quote(key) + "] is not a " + valueType + " (" + value.getClass() + " : " + value + ").", cause);
    }

    public String getString(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof String) return (String) object;
        throw wrongValueFormatException(key, "string", object, null);
    }

    public boolean getBoolean(String key) throws JSONException {
        Object object = get(key);
        if (Boolean.FALSE.equals(object) || (object instanceof String && ((String) object).equalsIgnoreCase("false"))) return false;
        if (Boolean.TRUE.equals(object) || (object instanceof String && ((String) object).equalsIgnoreCase("true"))) return true;
        throw wrongValueFormatException(key, "Boolean", object, null);
    }

    public Number getNumber(String key) throws JSONException {
        Object object = get(key);
        try {
            if (object instanceof Number) return (Number) object;
            return stringToNumber(object.toString());
        } catch (Exception e) {
            throw wrongValueFormatException(key, "number", object, e);
        }
    }

    public double getDouble(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof Number) return ((Number) object).doubleValue();
        try { return Double.parseDouble(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(key, "double", object, e); }
    }

    public int getInt(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof Number) return ((Number) object).intValue();
        try { return Integer.parseInt(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(key, "int", object, e); }
    }

    public long getLong(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof Number) return ((Number) object).longValue();
        try { return Long.parseLong(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(key, "long", object, e); }
    }

    public JSONObject getJSONObject(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof JSONObject) return (JSONObject) object;
        throw wrongValueFormatException(key, "JSONObject", object, null);
    }

    public JSONArray getJSONArray(String key) throws JSONException {
        Object object = get(key);
        if (object instanceof JSONArray) return (JSONArray) object;
        throw wrongValueFormatException(key, "JSONArray", object, null);
    }

    public String optString(String key) { return optString(key, ""); }

    public String optString(String key, String defaultValue) {
        Object object = opt(key);
        return NULL.equals(object) ? defaultValue : object.toString();
    }

    public boolean optBoolean(String key) { return optBoolean(key, false); }

    public boolean optBoolean(String key, boolean defaultValue) {
        Object val = opt(key);
        if (NULL.equals(val)) return defaultValue;
        if (val instanceof Boolean) return (Boolean) val;
        try { return getBoolean(key); } catch (Exception e) { return defaultValue; }
    }

    public Number optNumber(String key, Number defaultValue) {
        Object val = opt(key);
        if (NULL.equals(val)) return defaultValue;
        if (val instanceof Number) return (Number) val;
        try { return stringToNumber(val.toString()); } catch (Exception e) { return defaultValue; }
    }

    public int optInt(String key) { return optInt(key, 0); }
    public int optInt(String key, int defaultValue) {
        Number val = optNumber(key, null);
        return val == null ? defaultValue : val.intValue();
    }

    public long optLong(String key) { return optLong(key, 0L); }
    public long optLong(String key, long defaultValue) {
        Number val = optNumber(key, null);
        return val == null ? defaultValue : val.longValue();
    }

    public double optDouble(String key) { return optDouble(key, Double.NaN); }
    public double optDouble(String key, double defaultValue) {
        Number val = optNumber(key, null);
        return val == null ? defaultValue : val.doubleValue();
    }

    public JSONObject optJSONObject(String key) { return optJSONObject(key, null); }
    public JSONObject optJSONObject(String key, JSONObject defaultValue) {
        Object object = opt(key);
        return object instanceof JSONObject ? (JSONObject) object : defaultValue;
    }

    public JSONArray optJSONArray(String key) { return optJSONArray(key, null); }
    public JSONArray optJSONArray(String key, JSONArray defaultValue) {
        Object object = opt(key);
        return object instanceof JSONArray ? (JSONArray) object : defaultValue;
    }

    // ---- mutation ---------------------------------------------------------------------------

    public JSONObject put(String key, boolean value) { return put(key, value ? Boolean.TRUE : Boolean.FALSE); }
    public JSONObject put(String key, Collection<?> value) { return put(key, (Object) new JSONArray(value)); }
    public JSONObject put(String key, double value) { return put(key, (Object) Double.valueOf(value)); }
    public JSONObject put(String key, float value) { return put(key, (Object) Float.valueOf(value)); }
    public JSONObject put(String key, int value) { return put(key, (Object) Integer.valueOf(value)); }
    public JSONObject put(String key, long value) { return put(key, (Object) Long.valueOf(value)); }
    public JSONObject put(String key, Map<?, ?> value) { return put(key, (Object) new JSONObject(value)); }

    public JSONObject put(String key, Object value) throws JSONException {
        if (key == null) throw new NullPointerException("Null key.");
        if (value != null) {
            testValidity(value);
            map.put(key, value);
        } else {
            remove(key);
        }
        return this;
    }

    public JSONObject putOnce(String key, Object value) throws JSONException {
        if (key != null && value != null) {
            if (opt(key) != null) throw new JSONException("Duplicate key \"" + key + "\"");
            return put(key, value);
        }
        return this;
    }

    public JSONObject putOpt(String key, Object value) throws JSONException {
        if (key != null && value != null) return put(key, value);
        return this;
    }

    public JSONObject accumulate(String key, Object value) throws JSONException {
        testValidity(value);
        Object object = opt(key);
        if (object == null) {
            put(key, value instanceof JSONArray ? new JSONArray().put(value) : value);
        } else if (object instanceof JSONArray) {
            ((JSONArray) object).put(value);
        } else {
            put(key, new JSONArray().put(object).put(value));
        }
        return this;
    }

    public JSONObject append(String key, Object value) throws JSONException {
        testValidity(value);
        Object object = opt(key);
        if (object == null) put(key, new JSONArray().put(value));
        else if (object instanceof JSONArray) put(key, ((JSONArray) object).put(value));
        else throw wrongValueFormatException(key, "JSONArray", null, null);
        return this;
    }

    public JSONObject increment(String key) throws JSONException {
        Object value = opt(key);
        if (value == null) put(key, 1);
        else if (value instanceof Integer) put(key, (Integer) value + 1);
        else if (value instanceof Long) put(key, (Long) value + 1L);
        else if (value instanceof BigInteger) put(key, ((BigInteger) value).add(BigInteger.ONE));
        else if (value instanceof Float) put(key, (Float) value + 1.0f);
        else if (value instanceof Double) put(key, (Double) value + 1.0d);
        else if (value instanceof BigDecimal) put(key, ((BigDecimal) value).add(BigDecimal.ONE));
        else throw new JSONException("Unable to increment [" + quote(key) + "].");
        return this;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> results = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Object value;
            if (entry.getValue() == null || NULL.equals(entry.getValue())) value = null;
            else if (entry.getValue() instanceof JSONObject) value = ((JSONObject) entry.getValue()).toMap();
            else if (entry.getValue() instanceof JSONArray) value = ((JSONArray) entry.getValue()).toList();
            else value = entry.getValue();
            results.put(entry.getKey(), value);
        }
        return results;
    }

    public JSONArray toJSONArray(JSONArray names) throws JSONException {
        if (names == null || names.isEmpty()) return null;
        JSONArray ja = new JSONArray();
        for (int i = 0; i < names.length(); i += 1) ja.put(opt(names.getString(i)));
        return ja;
    }

    public boolean similar(Object other) {
        if (!(other instanceof JSONObject)) return false;
        JSONObject o = (JSONObject) other;
        if (!keySet().equals(o.keySet())) return false;
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            Object a = entry.getValue();
            Object b = o.get(entry.getKey());
            if (a == b) continue;
            if (a == null) return false;
            if (a instanceof JSONObject) { if (!((JSONObject) a).similar(b)) return false; }
            else if (a instanceof JSONArray) { if (!((JSONArray) a).similar(b)) return false; }
            else if (a instanceof Number && b instanceof Number) {
                if (new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString())) != 0) return false;
            } else if (!a.equals(b)) return false;
        }
        return true;
    }

    // ---- statics ------------------------------------------------------------------------------

    public static void testValidity(Object o) throws JSONException {
        if (o instanceof Double) {
            if (((Double) o).isInfinite() || ((Double) o).isNaN()) throw new JSONException("JSON does not allow non-finite numbers.");
        } else if (o instanceof Float) {
            if (((Float) o).isInfinite() || ((Float) o).isNaN()) throw new JSONException("JSON does not allow non-finite numbers.");
        }
    }

    public static String numberToString(Number number) throws JSONException {
        if (number == null) throw new JSONException("Null pointer");
        testValidity(number);
        String string = number.toString();
        if (string.indexOf('.') > 0 && string.indexOf('e') < 0 && string.indexOf('E') < 0) {
            while (string.endsWith("0")) string = string.substring(0, string.length() - 1);
            if (string.endsWith(".")) string = string.substring(0, string.length() - 1);
        }
        return string;
    }

    public static String doubleToString(double d) {
        if (Double.isInfinite(d) || Double.isNaN(d)) return "null";
        return numberToString(d);
    }

    static boolean isDecimalNotation(String val) {
        return val.indexOf('.') > -1 || val.indexOf('e') > -1 || val.indexOf('E') > -1 || "-0".equals(val);
    }

    static Number stringToNumber(String val) throws NumberFormatException {
        char initial = val.charAt(0);
        if ((initial >= '0' && initial <= '9') || initial == '-') {
            if (isDecimalNotation(val)) {
                try {
                    BigDecimal bd = new BigDecimal(val);
                    if (initial == '-' && BigDecimal.ZERO.compareTo(bd) == 0) return Double.valueOf(-0.0);
                    return bd;
                } catch (NumberFormatException retryAsDouble) {
                    try {
                        Double d = Double.valueOf(val);
                        if (d.isNaN() || d.isInfinite()) throw new NumberFormatException("val [" + val + "] is not a valid number.");
                        return d;
                    } catch (NumberFormatException ignore) {
                        throw new NumberFormatException("val [" + val + "] is not a valid number.");
                    }
                }
            }
            if (initial == '0' && val.length() > 1) {
                char at1 = val.charAt(1);
                if (at1 >= '0' && at1 <= '9') throw new NumberFormatException("val [" + val + "] is not a valid number.");
            } else if (initial == '-' && val.length() > 2) {
                char at1 = val.charAt(1);
                char at2 = val.charAt(2);
                if (at1 == '0' && at2 >= '0' && at2 <= '9') throw new NumberFormatException("val [" + val + "] is not a valid number.");
            }
            BigInteger bi = new BigInteger(val);
            if (bi.bitLength() <= 31) return Integer.valueOf(bi.intValue());
            if (bi.bitLength() <= 63) return Long.valueOf(bi.longValue());
            return bi;
        }
        throw new NumberFormatException("val [" + val + "] is not a valid number.");
    }

    public static Object stringToValue(String string) {
        if ("".equals(string)) return string;
        if ("true".equalsIgnoreCase(string)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(string)) return Boolean.FALSE;
        if ("null".equalsIgnoreCase(string)) return JSONObject.NULL;
        char initial = string.charAt(0);
        if ((initial >= '0' && initial <= '9') || initial == '-') {
            try { return stringToNumber(string); } catch (Exception ignore) { }
        }
        return string;
    }

    public static Object wrap(Object object) {
        if (object == null) return NULL;
        if (object instanceof JSONObject || object instanceof JSONArray || NULL.equals(object)
            || object instanceof Byte || object instanceof Character || object instanceof Short
            || object instanceof Integer || object instanceof Long || object instanceof Boolean
            || object instanceof Float || object instanceof Double || object instanceof String
            || object instanceof BigInteger || object instanceof BigDecimal || object instanceof Enum) {
            return object;
        }
        if (object instanceof Collection) return new JSONArray((Collection<?>) object);
        if (object.getClass().isArray()) return new JSONArray(object);
        if (object instanceof Map) return new JSONObject((Map<?, ?>) object);
        return object.toString();
    }

    public static String quote(String string) {
        StringWriter sw = new StringWriter();
        try { return quote(string, sw).toString(); } catch (IOException ignored) { return ""; }
    }

    public static Writer quote(String string, Writer w) throws IOException {
        if (string == null || string.isEmpty()) {
            w.write("\"\"");
            return w;
        }
        char b;
        char c = 0;
        String hhhh;
        int len = string.length();
        w.write('"');
        for (int i = 0; i < len; i += 1) {
            b = c;
            c = string.charAt(i);
            switch (c) {
                case '\\':
                case '"':
                    w.write('\\');
                    w.write(c);
                    break;
                case '/':
                    if (b == '<') w.write('\\');
                    w.write(c);
                    break;
                case '\b': w.write("\\b"); break;
                case '\t': w.write("\\t"); break;
                case '\n': w.write("\\n"); break;
                case '\f': w.write("\\f"); break;
                case '\r': w.write("\\r"); break;
                default:
                    if (c < ' ' || (c >= '\u0080' && c < ' ') || (c >= ' ' && c < '℀')) {
                        w.write("\\u");
                        hhhh = Integer.toHexString(c);
                        w.write("0000", 0, 4 - hhhh.length());
                        w.write(hhhh);
                    } else {
                        w.write(c);
                    }
            }
        }
        w.write('"');
        return w;
    }

    // ---- writing ------------------------------------------------------------------------------

    static Writer writeValue(Writer writer, Object value, int indentFactor, int indent) throws JSONException, IOException {
        if (value == null || NULL.equals(value)) {
            writer.write("null");
        } else if (value instanceof Number) {
            String numberAsString = numberToString((Number) value);
            if (NUMBER_PATTERN.matcher(numberAsString).matches()) writer.write(numberAsString);
            else quote(numberAsString, writer);
        } else if (value instanceof Boolean) {
            writer.write(value.toString());
        } else if (value instanceof Enum<?>) {
            writer.write(quote(((Enum<?>) value).name()));
        } else if (value instanceof JSONObject) {
            ((JSONObject) value).write(writer, indentFactor, indent);
        } else if (value instanceof JSONArray) {
            ((JSONArray) value).write(writer, indentFactor, indent);
        } else if (value instanceof Map) {
            new JSONObject((Map<?, ?>) value).write(writer, indentFactor, indent);
        } else if (value instanceof Collection) {
            new JSONArray((Collection<?>) value).write(writer, indentFactor, indent);
        } else if (value.getClass().isArray()) {
            new JSONArray(value).write(writer, indentFactor, indent);
        } else {
            quote(value.toString(), writer);
        }
        return writer;
    }

    static String writeValueToString(Object value) throws JSONException {
        try { return writeValue(new StringWriter(), value, 0, 0).toString(); }
        catch (IOException e) { throw new JSONException(e); }
    }

    private static final java.util.regex.Pattern NUMBER_PATTERN =
        java.util.regex.Pattern.compile("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?");

    static void indent(Writer writer, int indent) throws IOException {
        for (int i = 0; i < indent; i += 1) writer.write(' ');
    }

    public Writer write(Writer writer, int indentFactor, int indent) throws JSONException {
        try {
            boolean needsComma = false;
            final int length = length();
            writer.write('{');
            if (length == 1) {
                final Map.Entry<String, ?> entry = map.entrySet().iterator().next();
                writer.write(quote(entry.getKey()));
                writer.write(':');
                if (indentFactor > 0) writer.write(' ');
                writeValue(writer, entry.getValue(), indentFactor, indent);
            } else if (length != 0) {
                final int newIndent = indent + indentFactor;
                for (final Map.Entry<String, ?> entry : map.entrySet()) {
                    if (needsComma) writer.write(',');
                    if (indentFactor > 0) writer.write('\n');
                    indent(writer, newIndent);
                    writer.write(quote(entry.getKey()));
                    writer.write(':');
                    if (indentFactor > 0) writer.write(' ');
                    writeValue(writer, entry.getValue(), indentFactor, newIndent);
                    needsComma = true;
                }
                if (indentFactor > 0) writer.write('\n');
                indent(writer, indent);
            }
            writer.write('}');
            return writer;
        } catch (IOException exception) {
            throw new JSONException(exception);
        }
    }

    @Override public String toString() {
        try { return toString(0); } catch (Exception e) { return null; }
    }

    public String toString(int indentFactor) throws JSONException {
        StringWriter w = new StringWriter();
        return write(w, indentFactor, 0).toString();
    }
}
