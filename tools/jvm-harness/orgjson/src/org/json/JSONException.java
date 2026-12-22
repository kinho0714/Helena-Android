package org.json;

/** Test-only reimplementation compatible with org.json:json:20240303 (JSON-java). Not shipped in the app. */
public class JSONException extends RuntimeException {
    public JSONException(String message) { super(message); }
    public JSONException(String message, Throwable cause) { super(message, cause); }
    public JSONException(Throwable cause) { super(cause.getMessage(), cause); }
}
