package org.json;

import java.io.IOException;
import java.io.StringWriter;
import java.io.Writer;
import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.util.*;

/** Test-only reimplementation compatible with org.json:json:20240303 (JSON-java). Not shipped in the app. */
public class JSONArray implements Iterable<Object> {
    private final ArrayList<Object> myArrayList;

    public JSONArray() { this.myArrayList = new ArrayList<>(); }

    public JSONArray(JSONTokener x) throws JSONException {
        this();
        if (x.nextClean() != '[') throw x.syntaxError("A JSONArray text must start with '['");
        char nextChar = x.nextClean();
        if (nextChar == 0) throw x.syntaxError("Expected a ',' or ']'");
        if (nextChar != ']') {
            x.back();
            for (;;) {
                if (x.nextClean() == ',') {
                    x.back();
                    myArrayList.add(JSONObject.NULL);
                } else {
                    x.back();
                    myArrayList.add(x.nextValue());
                }
                switch (x.nextClean()) {
                    case 0:
                        throw x.syntaxError("Expected a ',' or ']'");
                    case ',':
                        nextChar = x.nextClean();
                        if (nextChar == 0) throw x.syntaxError("Expected a ',' or ']'");
                        if (nextChar == ']') return;
                        x.back();
                        break;
                    case ']':
                        return;
                    default:
                        throw x.syntaxError("Expected a ',' or ']'");
                }
            }
        }
    }

    public JSONArray(String source) throws JSONException { this(new JSONTokener(source)); }

    public JSONArray(Collection<?> collection) {
        this();
        if (collection != null) for (Object o : collection) myArrayList.add(JSONObject.wrap(o));
    }

    public JSONArray(Iterable<?> iter) {
        this();
        if (iter != null) for (Object o : iter) myArrayList.add(JSONObject.wrap(o));
    }

    public JSONArray(JSONArray array) {
        this();
        if (array != null) myArrayList.addAll(array.myArrayList);
    }

    public JSONArray(Object array) throws JSONException {
        this();
        if (array != null && array.getClass().isArray()) {
            int length = Array.getLength(array);
            for (int i = 0; i < length; i += 1) myArrayList.add(JSONObject.wrap(Array.get(array, i)));
        } else if (array instanceof Collection) {
            for (Object o : (Collection<?>) array) myArrayList.add(JSONObject.wrap(o));
        } else if (array instanceof Iterable) {
            for (Object o : (Iterable<?>) array) myArrayList.add(JSONObject.wrap(o));
        } else if (array instanceof JSONArray) {
            myArrayList.addAll(((JSONArray) array).myArrayList);
        } else {
            throw new JSONException("JSONArray initial value should be a string or collection or array.");
        }
    }

    public JSONArray(int initialCapacity) { this.myArrayList = new ArrayList<>(Math.max(initialCapacity, 0)); }

    @Override public Iterator<Object> iterator() { return myArrayList.iterator(); }

    public Object opt(int index) { return (index < 0 || index >= length()) ? null : myArrayList.get(index); }

    public Object get(int index) throws JSONException {
        Object object = opt(index);
        if (object == null) throw new JSONException("JSONArray[" + index + "] not found.");
        return object;
    }

    private static JSONException wrongValueFormatException(int idx, String valueType, Object value, Throwable cause) {
        if (value == null) return new JSONException("JSONArray[" + idx + "] is not a " + valueType + " (null).", cause);
        return new JSONException("JSONArray[" + idx + "] is not a " + valueType + " (" + value.getClass() + " : " + value + ").", cause);
    }

    public boolean getBoolean(int index) throws JSONException {
        Object object = get(index);
        if (Boolean.FALSE.equals(object) || (object instanceof String && ((String) object).equalsIgnoreCase("false"))) return false;
        if (Boolean.TRUE.equals(object) || (object instanceof String && ((String) object).equalsIgnoreCase("true"))) return true;
        throw wrongValueFormatException(index, "boolean", object, null);
    }

    public double getDouble(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof Number) return ((Number) object).doubleValue();
        try { return Double.parseDouble(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(index, "double", object, e); }
    }

    public int getInt(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof Number) return ((Number) object).intValue();
        try { return Integer.parseInt(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(index, "int", object, e); }
    }

    public long getLong(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof Number) return ((Number) object).longValue();
        try { return Long.parseLong(object.toString()); }
        catch (Exception e) { throw wrongValueFormatException(index, "long", object, e); }
    }

    public String getString(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof String) return (String) object;
        throw wrongValueFormatException(index, "String", object, null);
    }

    public JSONObject getJSONObject(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof JSONObject) return (JSONObject) object;
        throw wrongValueFormatException(index, "JSONObject", object, null);
    }

    public JSONArray getJSONArray(int index) throws JSONException {
        Object object = get(index);
        if (object instanceof JSONArray) return (JSONArray) object;
        throw wrongValueFormatException(index, "JSONArray", object, null);
    }

    public boolean isNull(int index) { return JSONObject.NULL.equals(opt(index)); }

    public String join(String separator) throws JSONException {
        int len = length();
        if (len == 0) return "";
        StringBuilder sb = new StringBuilder(JSONObject.writeValueToString(myArrayList.get(0)));
        for (int i = 1; i < len; i++) sb.append(separator).append(JSONObject.writeValueToString(myArrayList.get(i)));
        return sb.toString();
    }

    public int length() { return myArrayList.size(); }
    public boolean isEmpty() { return myArrayList.isEmpty(); }
    public void clear() { myArrayList.clear(); }

    public String optString(int index) { return optString(index, ""); }
    public String optString(int index, String defaultValue) {
        Object object = opt(index);
        return JSONObject.NULL.equals(object) ? defaultValue : object.toString();
    }

    public boolean optBoolean(int index) { return optBoolean(index, false); }
    public boolean optBoolean(int index, boolean defaultValue) {
        try { return getBoolean(index); } catch (Exception e) { return defaultValue; }
    }

    public Number optNumber(int index, Number defaultValue) {
        Object val = opt(index);
        if (JSONObject.NULL.equals(val)) return defaultValue;
        if (val instanceof Number) return (Number) val;
        try { return JSONObject.stringToNumber(val.toString()); } catch (Exception e) { return defaultValue; }
    }

    public int optInt(int index) { return optInt(index, 0); }
    public int optInt(int index, int defaultValue) {
        Number val = optNumber(index, null);
        return val == null ? defaultValue : val.intValue();
    }

    public long optLong(int index) { return optLong(index, 0L); }
    public long optLong(int index, long defaultValue) {
        Number val = optNumber(index, null);
        return val == null ? defaultValue : val.longValue();
    }

    public double optDouble(int index) { return optDouble(index, Double.NaN); }
    public double optDouble(int index, double defaultValue) {
        Number val = optNumber(index, null);
        return val == null ? defaultValue : val.doubleValue();
    }

    public JSONObject optJSONObject(int index) { return optJSONObject(index, null); }
    public JSONObject optJSONObject(int index, JSONObject defaultValue) {
        Object object = opt(index);
        return object instanceof JSONObject ? (JSONObject) object : defaultValue;
    }

    public JSONArray optJSONArray(int index) { return optJSONArray(index, null); }
    public JSONArray optJSONArray(int index, JSONArray defaultValue) {
        Object object = opt(index);
        return object instanceof JSONArray ? (JSONArray) object : defaultValue;
    }

    public JSONArray put(boolean value) { return put(value ? Boolean.TRUE : Boolean.FALSE); }
    public JSONArray put(Collection<?> value) { return put((Object) new JSONArray(value)); }
    public JSONArray put(double value) throws JSONException { return put((Object) Double.valueOf(value)); }
    public JSONArray put(float value) throws JSONException { return put((Object) Float.valueOf(value)); }
    public JSONArray put(int value) { return put((Object) Integer.valueOf(value)); }
    public JSONArray put(long value) { return put((Object) Long.valueOf(value)); }
    public JSONArray put(Map<?, ?> value) { return put((Object) new JSONObject(value)); }

    public JSONArray put(Object value) {
        JSONObject.testValidity(value);
        myArrayList.add(value);
        return this;
    }

    public JSONArray put(int index, boolean value) throws JSONException { return put(index, value ? Boolean.TRUE : Boolean.FALSE); }
    public JSONArray put(int index, Collection<?> value) throws JSONException { return put(index, (Object) new JSONArray(value)); }
    public JSONArray put(int index, double value) throws JSONException { return put(index, (Object) Double.valueOf(value)); }
    public JSONArray put(int index, int value) throws JSONException { return put(index, (Object) Integer.valueOf(value)); }
    public JSONArray put(int index, long value) throws JSONException { return put(index, (Object) Long.valueOf(value)); }
    public JSONArray put(int index, Map<?, ?> value) throws JSONException { return put(index, (Object) new JSONObject(value)); }

    public JSONArray put(int index, Object value) throws JSONException {
        if (index < 0) throw new JSONException("JSONArray[" + index + "] not found.");
        if (index < length()) {
            JSONObject.testValidity(value);
            myArrayList.set(index, value);
            return this;
        }
        if (index == length()) return put(value);
        myArrayList.ensureCapacity(index + 1);
        while (index != length()) myArrayList.add(JSONObject.NULL);
        return put(value);
    }

    public JSONArray putAll(Collection<?> collection) {
        for (Object o : collection) myArrayList.add(JSONObject.wrap(o));
        return this;
    }

    public JSONArray putAll(JSONArray array) {
        myArrayList.addAll(array.myArrayList);
        return this;
    }

    public Object remove(int index) { return index >= 0 && index < length() ? myArrayList.remove(index) : null; }

    public boolean similar(Object other) {
        if (!(other instanceof JSONArray)) return false;
        JSONArray o = (JSONArray) other;
        int len = length();
        if (len != o.length()) return false;
        for (int i = 0; i < len; i += 1) {
            Object a = myArrayList.get(i);
            Object b = o.myArrayList.get(i);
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

    public JSONObject toJSONObject(JSONArray names) throws JSONException {
        if (names == null || names.isEmpty() || isEmpty()) return null;
        JSONObject jo = new JSONObject();
        for (int i = 0; i < names.length(); i += 1) jo.put(names.getString(i), opt(i));
        return jo;
    }

    public List<Object> toList() {
        List<Object> results = new ArrayList<>(myArrayList.size());
        for (Object element : myArrayList) {
            if (element == null || JSONObject.NULL.equals(element)) results.add(null);
            else if (element instanceof JSONArray) results.add(((JSONArray) element).toList());
            else if (element instanceof JSONObject) results.add(((JSONObject) element).toMap());
            else results.add(element);
        }
        return results;
    }

    @Override public String toString() {
        try { return toString(0); } catch (Exception e) { return null; }
    }

    public String toString(int indentFactor) throws JSONException {
        StringWriter sw = new StringWriter();
        return write(sw, indentFactor, 0).toString();
    }

    public Writer write(Writer writer, int indentFactor, int indent) throws JSONException {
        try {
            boolean needsComma = false;
            int length = length();
            writer.write('[');
            if (length == 1) {
                JSONObject.writeValue(writer, myArrayList.get(0), indentFactor, indent);
            } else if (length != 0) {
                final int newIndent = indent + indentFactor;
                for (int i = 0; i < length; i += 1) {
                    if (needsComma) writer.write(',');
                    if (indentFactor > 0) writer.write('\n');
                    JSONObject.indent(writer, newIndent);
                    JSONObject.writeValue(writer, myArrayList.get(i), indentFactor, newIndent);
                    needsComma = true;
                }
                if (indentFactor > 0) writer.write('\n');
                JSONObject.indent(writer, indent);
            }
            writer.write(']');
            return writer;
        } catch (IOException e) {
            throw new JSONException(e);
        }
    }
}
