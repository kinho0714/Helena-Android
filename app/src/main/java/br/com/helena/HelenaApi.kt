package br.com.helena

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class ModelMessage(val fromUser: Boolean, val text: String)
internal class ApiFailure(message: String) : Exception(message)

internal class ApiRequest(val endpoint: String, val headers: Map<String, String>, val body: JSONObject)

internal object HelenaApi {
    fun planImageVideo(connection: ApiConnection, prompt: String, tabs: List<AccountTab>): ImageVideoPlan {
        val labels = JSONArray(tabs.mapIndexed { index, tab ->
            JSONObject().put("number", index + 1).put("label", tab.label)
        })
        val instructions = """
            Interprete o pedido Imagem → Vídeo. Escolha a aba que gera a imagem (source) e a que faz o vídeo
            (destination) usando números distintos da lista. Use a primeira e segunda se não forem informadas.
            Escreva pedidos concretos em português: image para gerar a imagem e video para gerar o vídeo
            a partir da imagem anexada. Preserve duração, tema e outras restrições do usuário.
            Responda somente JSON com source e destination inteiros e image e video como texto.
            Abas disponíveis: $labels
        """.trimIndent()
        val apiRequest = request(Engine.GEMINI, connection, instructions, listOf(ModelMessage(true, prompt)))
        apiRequest.body.getJSONObject("generationConfig").put("responseMimeType", "application/json")
        return imageVideoPlan(responseText(Engine.GEMINI, send(Engine.GEMINI, apiRequest)), tabs.map { it.id })
    }

    fun complete(engine: Engine, connection: ApiConnection, instructions: String, messages: List<ModelMessage>): String {
        val request = request(engine, connection, instructions, messages)
        val response = send(engine, request)
        val text = try {
            responseText(engine, response).trim()
        } catch (_: JSONException) {
            throw ApiFailure("A resposta de ${engine.title} veio em um formato inesperado.")
        }
        if (text.isBlank()) throw ApiFailure("${engine.title} retornou uma resposta sem texto.")
        val hitLimit = when (engine) {
            Engine.OPENAI -> response.optJSONObject("incomplete_details")?.optString("reason") == "max_output_tokens"
            Engine.CLAUDE -> response.optString("stop_reason") == "max_tokens"
            Engine.GEMINI -> response.optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason") == "MAX_TOKENS"
        }
        return if (hitLimit) "$text\n\n[Resposta interrompida no limite de saída. Peça para continuar.]" else text
    }

    fun request(engine: Engine, access: ApiConnection, instructions: String, messages: List<ModelMessage>): ApiRequest {
        require(ModelId.matches(access.model))
        val body = JSONObject()
        val contents = JSONArray()
        val endpoint: String
        val headers: Map<String, String>
        when (engine) {
            Engine.OPENAI -> {
                endpoint = "https://api.openai.com/v1/responses"
                headers = mapOf("Authorization" to "Bearer ${access.secret}")
                messages.forEach { contents.put(message(it)) }
                body.put("model", access.model).put("instructions", instructions).put("input", contents)
                    .put("store", false).put("max_output_tokens", OutputLimit)
            }
            Engine.CLAUDE -> {
                endpoint = "https://api.anthropic.com/v1/messages"
                headers = mapOf("x-api-key" to access.secret, "anthropic-version" to "2026-10-21")
                messages.forEach { contents.put(message(it)) }
                body.put("model", access.model).put("system", instructions).put("messages", contents)
                    .put("max_tokens", OutputLimit)
            }
            Engine.GEMINI -> {
                endpoint = "https://generativelanguage.googleapis.com/v1beta/models/${access.model}:generateContent"
                headers = mapOf("x-goog-api-key" to access.secret)
                messages.forEach { content ->
                    contents.put(JSONObject().put("role", if (content.fromUser) "user" else "model")
                        .put("parts", parts(content.text)))
                }
                body.put("systemInstruction", JSONObject().put("parts", parts(instructions)))
                    .put("generationConfig", JSONObject().put("maxOutputTokens", OutputLimit))
                    .put("contents", contents)
            }
        }
        return ApiRequest(endpoint, headers, body)
    }

    private fun message(content: ModelMessage): JSONObject =
        JSONObject().put("role", if (content.fromUser) "user" else "assistant").put("content", content.text)

    private fun parts(text: String): JSONArray = JSONArray().put(JSONObject().put("text", text))

    fun responseText(engine: Engine, response: JSONObject): String = when (engine) {
        Engine.OPENAI -> response.optJSONArray("output").objects().filter { it.optString("type") == "message" }
            .flatMap { it.optJSONArray("content").objects() }
            .filter { it.optString("type") in setOf("output_text", "refusal") }
            .joinToString("\n") { it.optString("text", it.optString("refusal")) }
        Engine.CLAUDE -> response.optJSONArray("content").objects().filter { it.optString("type") == "text" }
            .joinToString("\n") { it.optString("text") }
        Engine.GEMINI -> response.optJSONArray("candidates")?.optJSONObject(0)
            ?.optJSONObject("content")?.optJSONArray("parts").objects()
            .filterNot { it.optBoolean("thought") }
            .joinToString("\n") { it.optString("text") }
    }

    private fun JSONArray?.objects(): List<JSONObject> =
        if (this == null) emptyList() else List(length()) { optJSONObject(it) }.filterNotNull()

    private fun send(engine: Engine, request: ApiRequest): JSONObject {
        val client = URL(request.endpoint).openConnection() as HttpsURLConnection
        return try {
            client.requestMethod = "POST"
            client.doOutput = true
            client.useCaches = false
            client.instanceFollowRedirects = false
            client.connectTimeout = 15_000
            client.readTimeout = 90_000
            client.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            client.setRequestProperty("Accept", "application/json")
            request.headers.forEach(client::setRequestProperty)
            val bytes = request.body.toString().toByteArray(Charsets.UTF_8)
            client.setFixedLengthStreamingMode(bytes.size)
            client.outputStream.use { it.write(bytes) }
            val code = client.responseCode
            if (code !in 200..299) throw ApiFailure(httpMessage(engine, code))
            JSONObject(client.inputStream.use(::readBody))
        } catch (_: SocketTimeoutException) {
            throw ApiFailure("${engine.title} demorou para responder. Confira a conexão e tente novamente se necessário.")
        } catch (_: IOException) {
            throw ApiFailure("Não foi possível concluir o pedido com ${engine.title}. Confira a conexão.")
        } catch (_: JSONException) {
            throw ApiFailure("A resposta de ${engine.title} veio em um formato inesperado.")
        } finally {
            client.disconnect()
        }
    }

    private fun readBody(input: InputStream): String {
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return result.toString("UTF-8")
            if (result.size() + count > 1024 * 1024) throw ApiFailure("A resposta excedeu o tamanho suportado.")
            result.write(buffer, 0, count)
        }
    }

    private fun httpMessage(engine: Engine, code: Int): String = when (code) {
        400 -> "${engine.title} recusou o pedido. Confira a chave, o modelo e o tamanho da mensagem."
        401, 403 -> "${engine.title} recusou o acesso. Confira a chave e as permissões na plataforma da API."
        402 -> "A API de ${engine.title} exige saldo ou faturamento ativo."
        404 -> "O modelo de ${engine.title} está indisponível para esta chave. Altere o modelo em Conexões."
        429 -> "${engine.title} atingiu um limite. Confira a cota e o saldo da API."
        in 500..599 -> "${engine.title} está temporariamente indisponível (HTTP $code)."
        else -> "${engine.title} recusou a solicitação (HTTP $code)."
    }

    val ModelId = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,99}")
    private const val OutputLimit = 4096
}
