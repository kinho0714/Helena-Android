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
internal open class ApiFailure(
    message: String, val issue: ApiIssue = ApiIssue.UNKNOWN, val retryAfter: Long? = null,
    val modelReview: Boolean = false, val httpStatus:Int? = null
) : Exception(message)

internal class ApiRequest(val endpoint: String, val headers: Map<String, String> = emptyMap(), val body: JSONObject? = null)

internal object HelenaApi {
    fun planImageVideo(
        engine: Engine, connection: ApiConnection, prompt: String, tabs: List<AccountTab>, wan: Boolean, allowPaid: Boolean, genesis:String = ""
    ): ImageVideoPlan {
        val instructions = genesis + mediaInstructions(tabs, wan)
        val apiRequest = structuredRequest(engine, connection, instructions, prompt, allowPaid)
        val response = send(engine, apiRequest)
        if (incomplete(engine, response)) throw ApiFailure("O provedor interrompeu o plano antes de concluir.", ApiIssue.INVALID_RESPONSE)
        return validateMediaAction(responseText(engine, response), tabs.map { it.id }, wan)
    }

    fun mediaInstructions(tabs: List<AccountTab>, wan: Boolean): String {
        val labels = JSONArray(tabs.mapIndexed { index, tab ->
            JSONObject().put("number", index + 1).put("label", tab.label)
        })
        val destination = if (wan) "O Wan recebe a imagem automaticamente. Use destination: 0."
            else "Escolha uma segunda aba distinta autorizada para o vídeo em destination. Se a ferramenta ou aba de destino for ambígua, use manual."
        return """
            Escolha em source o número da aba que gera a imagem, respeitando a conta citada pelo usuário.
            $destination
            Em image, descreva somente a arte estática. Não inclua passos de vídeo, download, transferência ou aplicativos.
            Em video, descreva somente o movimento e o visual desejados a partir da imagem, preservando as restrições do usuário.
            Responda somente JSON. Use action image_to_video somente se o pedido pedir gerar imagem e depois vídeo.
            Use action manual, índices 0 e textos vazios se faltarem dados, houver ambiguidade ou outra ação.
            Não proponha links, código, comandos, credenciais ou ações externas ao fluxo.
            Use reason vazio em planos executáveis. Os números das abas são os indicados abaixo.
            Abas disponíveis: $labels
        """.trimIndent()
    }

    internal fun structuredRequest(
        engine: Engine, connection: ApiConnection, instructions: String, prompt: String, allowPaid: Boolean
    ): ApiRequest {
        val apiRequest = request(engine, connection, instructions, listOf(ModelMessage(true, prompt)), allowPaid)
        val body = checkNotNull(apiRequest.body)
        when (engine) {
            Engine.GEMINI -> body.getJSONObject("generationConfig")
                .put("responseMimeType", "application/json").put("responseJsonSchema", mediaActionSchema())
            Engine.OPENROUTER -> body.put("response_format", JSONObject().put("type", "json_schema")
                .put("json_schema", JSONObject().put("name", "helena_action").put("strict", true)
                    .put("schema", mediaActionSchema())))
            else -> throw ApiFailure("Este provedor ainda não oferece planejamento na Helena.", ApiIssue.CONFIGURATION)
        }
        return apiRequest
    }

    fun testConnection(engine: Engine, connection: ApiConnection, allowPaid: Boolean) {
        if (!validModel(engine, connection.model)) throw ApiFailure("Modelo inválido.", ApiIssue.CONFIGURATION)
        when (engine) {
            Engine.GEMINI -> {
                requireReviewedGemini(connection.model)
                val obj = send(engine, ApiRequest("https://generativelanguage.googleapis.com/v1beta/models/${connection.model}",
                    mapOf("x-goog-api-key" to connection.secret)))
                if ("generateContent" !in obj.optJSONArray("supportedGenerationMethods").strings())
                    throw ApiFailure("O modelo não oferece geração de texto.", ApiIssue.MODEL, modelReview = true)
            }
            Engine.OPENROUTER -> {
                val obj = send(engine, ApiRequest("https://openrouter.ai/api/v1/key",
                    mapOf("Authorization" to "Bearer ${connection.secret}")))
                if (obj.optJSONObject("data") == null) throw ApiFailure("A API não confirmou a chave.", ApiIssue.INVALID_RESPONSE)
                val catalog = models(engine, connection, allowPaid)
                if (connection.model !in catalog) throw ApiFailure("Modelo ausente no catálogo autorizado.", ApiIssue.MODEL)
            }
            else -> throw ApiFailure("Teste sem geração disponível para Gemini e OpenRouter nesta versão.", ApiIssue.CONFIGURATION)
        }
    }

    fun models(engine: Engine, connection: ApiConnection, allowPaid: Boolean): List<String> = when (engine) {
        Engine.GEMINI -> send(engine, ApiRequest("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100",
                mapOf("x-goog-api-key" to connection.secret)))
            .optJSONArray("models").objects()
            .filter { "generateContent" in it.optJSONArray("supportedGenerationMethods").strings() }
            .map { it.optString("name").removePrefix("models/") }
            .filter { geminiModelReview(it) == null && (allowPaid || geminiFreeTextModel(it)) }
            .distinct().sorted()
        Engine.OPENROUTER -> {
            val catalog = send(engine, ApiRequest("https://openrouter.ai/api/v1/models")).optJSONArray("data")
            catalog.objects().filter { model ->
                val id = model.optString("id")
                validModel(engine, id) &&
                    (id == "openrouter/free" || "structured_outputs" in model.optJSONArray("supported_parameters").strings()) &&
                    (allowPaid || isOpenRouterFreeId(id) && (id == "openrouter/free" || zeroTextPrice(model.optJSONObject("pricing"))))
            }.map { it.optString("id") }.sorted()
        }
        else -> emptyList()
    }

    private fun JSONArray?.strings(): List<String> =
        if (this == null) emptyList() else List(length()) { optString(it) }

    internal fun zeroTextPrice(price: JSONObject?): Boolean {
        if (price == null) return false
        return listOf("prompt", "completion", "request").all { key ->
            if (key == "request" && !price.has(key)) true
            else price.optString(key).toBigDecimalOrNull()?.signum() == 0
        }
    }

    fun complete(
        engine: Engine, connection: ApiConnection, instructions: String, messages: List<ModelMessage>,
        allowPaid: Boolean = false, onResponse: ((ReportedTokens) -> Unit)? = null
    ): String {
        val request = request(engine, connection, instructions, messages, allowPaid)
        val response = send(engine, request)
        onResponse?.invoke(reportedTokens(engine, response))
        val text = try {
            responseText(engine, response).trim()
        } catch (_: JSONException) {
            throw ApiFailure("A resposta de ${engine.title} veio em um formato inesperado.", ApiIssue.INVALID_RESPONSE)
        }
        if (text.isBlank()) throw ApiFailure("${engine.title} retornou uma resposta sem texto.", ApiIssue.INVALID_RESPONSE)
        return if (incomplete(engine, response)) "$text\n\n[Resposta interrompida no limite de saída. Peça para continuar.]" else text
    }

    private fun incomplete(engine: Engine, response: JSONObject): Boolean = when (engine) {
        Engine.OPENAI -> response.optJSONObject("incomplete_details")?.optString("reason") == "max_output_tokens"
        Engine.CLAUDE -> response.optString("stop_reason") == "max_tokens"
        Engine.GEMINI -> response.optJSONArray("candidates")?.optJSONObject(0)?.optString("finishReason") == "MAX_TOKENS"
        Engine.OPENROUTER -> response.optJSONArray("choices")?.optJSONObject(0)?.optString("finish_reason") == "length"
    }

    fun request(
        engine: Engine, access: ApiConnection, instructions: String, messages: List<ModelMessage>, allowPaid: Boolean = false
    ): ApiRequest {
        require(validModel(engine, access.model))
        val body = JSONObject()
        val contents = JSONArray()
        val endpoint: String
        val headers: Map<String, String>
        when (engine) {
            Engine.OPENROUTER -> {
                if (!allowPaid && !isOpenRouterFreeId(access.model)) {
                    throw ApiFailure("Escolha um modelo gratuito do OpenRouter ou autorize chamadas pagas.", ApiIssue.BILLING)
                }
                endpoint = "https://openrouter.ai/api/v1/chat/completions"
                headers = mapOf("Authorization" to "Bearer ${access.secret}")
                contents.put(JSONObject().put("role", "system").put("content", instructions))
                messages.forEach { contents.put(message(it)) }
                val provider = JSONObject().put("require_parameters", true)
                if (!allowPaid || isOpenRouterFreeId(access.model)) {
                    provider.put("max_price", JSONObject().put("prompt", 0).put("completion", 0).put("request", 0).put("image", 0))
                }
                body.put("model", access.model).put("messages", contents).put("provider", provider)
                    .put("max_tokens", OutputLimit)
            }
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
                requireReviewedGemini(access.model)
                if (!allowPaid && !geminiFreeTextModel(access.model))
                    throw ApiFailure("Este modelo Gemini exige autorização explícita de custos na laCreme.", ApiIssue.BILLING)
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
        requireSafePrompt(body)
        if (access.secret.length >= 8 && body.toString().contains(access.secret))
            throw ApiFailure("Envio bloqueado por conter chave configurada.", ApiIssue.CONFIGURATION)
        return ApiRequest(endpoint, headers, body)
    }

    private fun message(content: ModelMessage): JSONObject =
        JSONObject().put("role", if (content.fromUser) "user" else "assistant").put("content", content.text)

    private fun parts(text: String): JSONArray = JSONArray().put(JSONObject().put("text", text))

    fun responseText(engine: Engine, response: JSONObject): String = when (engine) {
        Engine.OPENROUTER -> response.optJSONArray("choices")?.optJSONObject(0)
            ?.optJSONObject("message")?.optString("content").orEmpty()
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
        request.body?.let(::requireSafePrompt)
        val client = URL(request.endpoint).openConnection() as HttpsURLConnection
        return try {
            val body = request.body
            client.requestMethod = if (body == null) "GET" else "POST"
            client.doOutput = body != null
            client.useCaches = false
            client.instanceFollowRedirects = false
            client.connectTimeout = 15_000
            client.readTimeout = 90_000
            client.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            client.setRequestProperty("Accept", "application/json")
            request.headers.forEach(client::setRequestProperty)
            if (body != null) {
                val bytes = body.toString().toByteArray(Charsets.UTF_8)
                client.setFixedLengthStreamingMode(bytes.size)
                client.outputStream.use { it.write(bytes) }
            }
            val code = client.responseCode
            val cooldown = retryAt(client.getHeaderField("Retry-After"), System.currentTimeMillis())
            if (code !in 200..299) {
                val window = if (code == 429) runCatching {
                    rateWindow(client.errorStream?.use { JSONObject(readBody(it, 64 * 1024)) })
                }.getOrDefault(RateWindow.UNKNOWN) else RateWindow.UNKNOWN
                throw statusFailure(engine, code, cooldown, window)
            }
            val response = JSONObject(client.inputStream.use { readBody(it, if (body == null) 8 * 1024 * 1024 else 1024 * 1024) })
            response.optJSONObject("error")?.let { error ->
                val errorCode = error.optInt("code").takeIf { it in 400..599 }
                throw errorCode?.let { statusFailure(engine, it, cooldown) }
                    ?: ApiFailure("O provedor devolveu um erro sem código reconhecido.", ApiIssue.INVALID_RESPONSE)
            }
            response
        } catch (_: SocketTimeoutException) {
            throw ApiFailure("${engine.title} demorou para responder. Confira a conexão e tente novamente se necessário.", ApiIssue.TIMEOUT)
        } catch (_: IOException) {
            throw ApiFailure("Não foi possível concluir o pedido com ${engine.title}. Confira a conexão.", ApiIssue.OFFLINE)
        } catch (_: JSONException) {
            throw ApiFailure("A resposta de ${engine.title} veio em um formato inesperado.", ApiIssue.INVALID_RESPONSE)
        } finally {
            client.disconnect()
        }
    }

    private fun readBody(input: InputStream, limit: Int): String {
        val result = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) return result.toString("UTF-8")
            if (result.size() + count > limit) throw ApiFailure("A resposta excedeu o tamanho suportado.")
            result.write(buffer, 0, count)
        }
    }

    internal fun statusFailure(
        engine: Engine, code: Int, retryAfter: Long? = null, window: RateWindow = RateWindow.UNKNOWN
    ): ApiFailure =
        ApiFailure(if (code == 429 && window != RateWindow.UNKNOWN) {
            val label = if (window == RateWindow.DAY) "diário" else "por minuto"
            "${engine.title} informou que o limite $label foi atingido (HTTP 429)."
        } else httpMessage(engine, code), when (code) {
            401, 403 -> ApiIssue.AUTH
            402 -> ApiIssue.BILLING
            404, 410 -> ApiIssue.MODEL
            408, 504 -> ApiIssue.TIMEOUT
            429 -> ApiIssue.RATE
            in 500..599 -> ApiIssue.SERVER
            else -> ApiIssue.CONFIGURATION
        }, retryAfter ?: if (code == 429 && window == RateWindow.DAY && engine == Engine.GEMINI)
            geminiDailyReset(System.currentTimeMillis()) else null,
            modelReview = engine == Engine.GEMINI && code in setOf(404, 410), httpStatus=code)

    internal fun httpMessage(engine: Engine, code: Int): String = when (code) {
        400 -> "${engine.title} recusou o pedido. Confira a chave, o modelo e o tamanho da mensagem."
        401, 403 -> "${engine.title} recusou o acesso. Confira a chave e as permissões na plataforma da API."
        402 -> "A API de ${engine.title} exige saldo ou faturamento ativo."
        404, 410 -> "O modelo de ${engine.title} está indisponível para esta chave. Altere o modelo em Conexões."
        503 -> "${engine.title} indisponível (HTTP 503). Aguarde antes de retomar."
        408, 504 -> "Timeout HTTP $code em ${engine.title}. Confira se a operação terminou antes de repetir."
        429 -> "${engine.title} atingiu um limite (HTTP 429). Confira a cota e o saldo da API."
        in 500..599 -> "${engine.title} está temporariamente indisponível (HTTP $code)."
        else -> "${engine.title} recusou a solicitação (HTTP $code)."
    }

    val ModelId = Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,99}")
    private const val OutputLimit = 4096
}
