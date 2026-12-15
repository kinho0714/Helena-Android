package br.com.helena

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.Strictness
import org.json.JSONObject

private val strictJson = GsonBuilder().setStrictness(Strictness.STRICT).create()

internal fun strictJsonObject(text: String): JSONObject {
    require(text.length <= 16_000)
    // Require the root to be an object and reject duplicate names before Android's parser.
    val reader = strictJson.newJsonReader(text.reader())
    val keys = mutableSetOf<String>()
    reader.use {
        it.beginObject()
        while (it.hasNext()) {
            require(keys.add(it.nextName()))
            it.skipValue()
        }
        it.endObject()
        require(it.peek() == com.google.gson.stream.JsonToken.END_DOCUMENT)
    }
    return JSONObject(strictJson.fromJson(text, JsonObject::class.java).toString())
}
