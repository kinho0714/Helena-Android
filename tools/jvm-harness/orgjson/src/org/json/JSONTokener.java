package org.json;

/** Test-only reimplementation compatible with org.json:json:20240303 (JSON-java). */
public class JSONTokener {
    private final String source;
    private int index;
    private boolean eof;
    private boolean usePrevious;
    private char previous;

    public JSONTokener(String s) {
        this.source = s == null ? "" : s;
        this.index = 0;
        this.eof = false;
        this.usePrevious = false;
        this.previous = 0;
    }

    public void back() throws JSONException {
        if (usePrevious || index <= 0) throw new JSONException("Stepping back two steps is not supported");
        index--;
        usePrevious = true;
        eof = false;
    }

    public boolean end() { return eof && !usePrevious; }

    public boolean more() throws JSONException {
        if (usePrevious) return true;
        return index < source.length();
    }

    public char next() throws JSONException {
        char c;
        if (usePrevious) {
            usePrevious = false;
            c = previous;
            index++;
            return c;
        }
        if (index >= source.length()) {
            eof = true;
            previous = 0;
            return 0;
        }
        c = source.charAt(index);
        index++;
        previous = c;
        return c;
    }

    public char next(char c) throws JSONException {
        char n = next();
        if (n != c) {
            if (n > 0) throw syntaxError("Expected '" + c + "' and instead saw '" + n + "'");
            throw syntaxError("Expected '" + c + "' and instead saw ''");
        }
        return n;
    }

    public String next(int n) throws JSONException {
        if (n == 0) return "";
        char[] chars = new char[n];
        for (int pos = 0; pos < n; pos++) {
            chars[pos] = next();
            if (end()) throw syntaxError("Substring bounds error");
        }
        return new String(chars);
    }

    public char nextClean() throws JSONException {
        for (;;) {
            char c = next();
            if (c == 0 || c > ' ') return c;
        }
    }

    public String nextString(char quote) throws JSONException {
        StringBuilder sb = new StringBuilder();
        for (;;) {
            char c = next();
            switch (c) {
                case 0:
                case '\n':
                case '\r':
                    throw syntaxError("Unterminated string");
                case '\\':
                    c = next();
                    switch (c) {
                        case 'b': sb.append('\b'); break;
                        case 't': sb.append('\t'); break;
                        case 'n': sb.append('\n'); break;
                        case 'f': sb.append('\f'); break;
                        case 'r': sb.append('\r'); break;
                        case 'u':
                            String hex = next(4);
                            try { sb.append((char) Integer.parseInt(hex, 16)); }
                            catch (NumberFormatException e) { throw syntaxError("Illegal escape.", e); }
                            break;
                        case '"': case '\'': case '\\': case '/': sb.append(c); break;
                        default: throw syntaxError("Illegal escape.");
                    }
                    break;
                default:
                    if (c == quote) return sb.toString();
                    sb.append(c);
            }
        }
    }

    public Object nextValue() throws JSONException {
        char c = nextClean();
        switch (c) {
            case '{':
                back();
                return new JSONObject(this);
            case '[':
                back();
                return new JSONArray(this);
            default:
                break;
        }
        return nextSimpleValue(c);
    }

    Object nextSimpleValue(char c) {
        if (c == '"' || c == '\'') return nextString(c);
        StringBuilder sb = new StringBuilder();
        while (c >= ' ' && ",:]}/\\\"[{;=#".indexOf(c) < 0) {
            sb.append(c);
            c = next();
        }
        if (!eof) back();
        String string = sb.toString().trim();
        if ("".equals(string)) throw syntaxError("Missing value");
        return JSONObject.stringToValue(string);
    }

    public JSONException syntaxError(String message) { return new JSONException(message + this); }
    public JSONException syntaxError(String message, Throwable cause) { return new JSONException(message + this, cause); }

    @Override public String toString() { return " at " + index + " [character " + (index + 1) + " line 1]"; }
}
