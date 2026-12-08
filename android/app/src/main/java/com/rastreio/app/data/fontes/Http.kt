package com.rastreio.app.data.fontes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/** Erro com mensagem curta para mostrar ao usuário. */
open class ConsultaException(message: String) : Exception(message)

/** A loja pediu uma verificação anti-robô (captcha): só a pessoa resolve, abrindo a loja no app. */
class VerificacaoException(message: String) : ConsultaException(message)

/** Um evento do histórico de rastreio. [semHora]: a transportadora só informa o dia (Azul Cargo). */
data class Evento(val quando: Long, val descricao: String, val semHora: Boolean = false)

internal object Http {
    const val NAVEGADOR = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Mobile Safari/537.36"

    val cliente: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    suspend fun texto(request: Request, http: OkHttpClient = cliente): String = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body.string()
        }
    }

    suspend fun jsonDe(request: Request): JsonElement = json.parseToJsonElement(texto(request))
}

// Leitura tolerante de JSON (a resposta das lojas muda de forma sem aviso).

internal fun JsonElement?.obj(nome: String): JsonObject? = ((this as? JsonObject)?.get(nome)) as? JsonObject

internal fun JsonElement?.lista(nome: String): JsonArray? = ((this as? JsonObject)?.get(nome)) as? JsonArray

/** Texto de uma propriedade string ou número; espaços repetidos viram um. */
internal fun JsonElement?.texto(nome: String): String? {
    val v = (this as? JsonObject)?.get(nome) ?: return null
    if (v is JsonNull || v !is JsonPrimitive) return null
    return v.content.replace(Regex("\\s+"), " ").trim()
}

internal fun JsonElement?.inteiro(nome: String): Long? =
    ((this as? JsonObject)?.get(nome) as? JsonPrimitive)?.content?.toLongOrNull()

/** Aceita data com fuso, em UTC ("…Z"), sem fuso (considera UTC) ou só a data. */
internal fun lerDataIso(texto: String?): Long? {
    val v = texto?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { OffsetDateTime.parse(v).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { Instant.parse(v).toEpochMilli() }.getOrNull()
        ?: runCatching { LocalDateTime.parse(v).toInstant(ZoneOffset.UTC).toEpochMilli() }.getOrNull()
        ?: runCatching {
            LocalDate.parse(v.take(10)).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()
}
