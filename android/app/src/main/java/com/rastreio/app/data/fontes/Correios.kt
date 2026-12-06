package com.rastreio.app.data.fontes

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * Correios pelo código de rastreio (ex.: AB123456789BR). O site dos Correios pede verificação anti-robô a cada
 * consulta; quem consulta aqui é o Melhor Rastreio (o mesmo serviço público que o site deles usa), sem chave.
 */
object Correios {
    private const val API = "https://api.melhorrastreio.com.br/graphql"

    private val CONSULTA = """
        mutation searchParcel (${'$'}tracker: TrackerSearchInput!) {
          result: searchParcel (tracker: ${'$'}tracker) {
            trackingEvents { createdAt title description to from location { city state } }
          }
        }
    """.trimIndent()

    private val CODIGO = Regex("^[A-Z]{2}\\d{9}[A-Z]{2}$")
    private val ENTREGUE = Regex("^(Objeto entregue|Entregue)", RegexOption.IGNORE_CASE)

    /** Código no padrão dos Correios: 2 letras, 9 números, 2 letras. */
    fun ehCodigo(codigo: String): Boolean = CODIGO.matches(codigo)

    fun entregue(descricao: String): Boolean = ENTREGUE.containsMatchIn(descricao)

    suspend fun consultar(codigo: String): List<Evento> {
        val corpo = buildJsonObject {
            put("query", CONSULTA)
            putJsonObject("variables") {
                putJsonObject("tracker") {
                    put("trackingCode", codigo)
                    put("type", "correios")
                }
            }
        }.toString()
        val raiz = Http.jsonDe(
            Request.Builder()
                .url(API)
                .post(corpo.toRequestBody("application/json".toMediaType()))
                .build(),
        )
        val resultado = raiz.obj("data").obj("result")
            ?: throw ConsultaException("Código não encontrado nos Correios.")
        return interpretar(resultado.lista("trackingEvents").orEmpty())
    }

    internal fun interpretar(eventos: List<kotlinx.serialization.json.JsonElement>): List<Evento> =
        eventos.mapNotNull { e ->
            val quando = lerDataIso(e.texto("createdAt")) ?: return@mapNotNull null
            val titulo = e.texto("title").orEmpty()
            val detalhe = e.texto("description").orEmpty()
            var texto = titulo.ifEmpty { detalhe }
            if (detalhe.isNotEmpty() && !detalhe.equals(titulo, ignoreCase = true) && texto != detalhe) {
                texto += " — $detalhe"
            }
            val l = e.obj("location")
            val local = listOfNotNull(l.texto("city"), l.texto("state")).filter { it.isNotEmpty() }.joinToString(" ")
            if (local.isNotEmpty() && !texto.contains(local, ignoreCase = true)) texto += " - $local"
            if (texto.isEmpty()) null else Evento(quando, texto)
        }.sortedByDescending { it.quando }

}
