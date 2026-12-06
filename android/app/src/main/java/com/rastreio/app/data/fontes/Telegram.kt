package com.rastreio.app.data.fontes

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Manda os avisos por um bot do Telegram que a própria pessoa cria no @BotFather (gratuito e oficial).
 * O app só precisa do token do bot e do número da conversa com ela.
 */
object Telegram {
    const val BOT_FATHER = "https://t.me/BotFather"

    /** Um envio de cada vez, na ordem dos avisos. */
    private val fila = Mutex()

    private fun api(token: String, metodo: String) = "https://api.telegram.org/bot${token.trim()}/$metodo"

    private fun ok(raiz: kotlinx.serialization.json.JsonElement) =
        (raiz as? JsonObject)?.get("ok")?.jsonPrimitive?.booleanOrNull == true

    /** Nome do bot (ex.: "MeusPacotesBot"), ou null se o token não vale. */
    suspend fun nomeDoBot(token: String): String? = runCatching {
        val raiz = Http.jsonDe(Request.Builder().url(api(token, "getMe")).build())
        if (ok(raiz)) raiz.obj("result").texto("username") else null
    }.getOrNull()

    /** Conversa de quem mandou a última mensagem para o bot (ex.: /start), se houver. */
    suspend fun ultimaConversa(token: String): Pair<Long, String>? = runCatching {
        val raiz = Http.jsonDe(Request.Builder().url(api(token, "getUpdates")).build())
        if (!ok(raiz)) return@runCatching null
        var achada: Pair<Long, String>? = null
        raiz.lista("result")?.forEach { u ->
            val chat = u.obj("message").obj("chat")
            if (chat.texto("type") == "private") {
                val id = chat.inteiro("id")
                if (id != null) achada = id to (chat.texto("first_name") ?: "")
            }
        }
        achada
    }.getOrNull()

    suspend fun enviar(token: String, chat: Long, texto: String): Boolean = runCatching {
        val corpo = buildJsonObject {
            put("chat_id", chat)
            put("text", texto)
        }.toString()
        Http.texto(
            Request.Builder()
                .url(api(token, "sendMessage"))
                .post(corpo.toRequestBody("application/json".toMediaType()))
                .build(),
        )
        true
    }.getOrDefault(false)

    /** Envia na ordem, com uma pausa entre as mensagens (se falhar, o aviso continua no histórico do app). */
    suspend fun enviarNaFila(token: String, chat: Long, texto: String) {
        fila.withLock {
            enviar(token, chat, texto)
            delay(1_000)
        }
    }
}
