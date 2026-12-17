package com.rastreio.app.data.fontes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/**
 * Correios pelo código de rastreio (ex.: AB123456789BR). O site dos Correios pede verificação anti-robô a cada
 * consulta; quem consulta aqui é a API do PacoteVício, com a chave da conta da própria pessoa (como no PC). O plano
 * grátis tem 1.000 consultas por mês (por isso cada código é consultado no máximo de hora em hora) e exige mostrar o
 * crédito deles: o evento "Rastreio fornecido por…" que vem na resposta e um link abaixo do histórico.
 */
object Correios {
    const val PAGINA_CADASTRO = "https://painel.pacotevicio.dev"
    const val PAGINA_CREDITO = "https://pacotevicio.dev"

    /** Intervalo mínimo entre consultas do mesmo código. */
    const val INTERVALO = 55 * 60_000L

    /** Erro de quem ainda não colou a chave (aí não houve consulta, e a próxima atualização tenta de novo). */
    const val SEM_CHAVE = "Correios: conecte o PacoteVício em Conectar lojas → Transportadoras."

    private const val API = "https://api.pacotevicio.dev/v1/track/correios/"

    private val CODIGO = Regex("^[A-Z]{2}\\d{9}[A-Z]{2}$")
    private val ENTREGUE = Regex("^(Objeto entregue|Entregue)", RegexOption.IGNORE_CASE)

    /** Código no padrão dos Correios: 2 letras, 9 números, 2 letras. */
    fun ehCodigo(codigo: String): Boolean = CODIGO.matches(codigo)

    fun entregue(descricao: String): Boolean = ENTREGUE.containsMatchIn(descricao)

    data class Resultado(val eventos: List<Evento>, val entregue: Boolean)

    private data class Resposta(val codigo: Int, val corpo: String)

    private suspend fun pedir(chave: String, codigo: String): Resposta = withContext(Dispatchers.IO) {
        val url = API.toHttpUrl().newBuilder().addPathSegment(codigo).build()
        val pedido = try {
            Request.Builder().url(url).header("X-API-Key", chave.trim()).build()
        } catch (_: IllegalArgumentException) {
            throw ConsultaException("O PacoteVício recusou a chave.")
        }
        Http.cliente.newCall(pedido).execute().use { Resposta(it.code, it.body.string()) }
    }

    /** O "error.code" da resposta ("" se não houver). */
    internal fun codigoDoErro(corpo: String): String =
        runCatching { Http.json.parseToJsonElement(corpo).obj("error").texto("code") }.getOrNull().orEmpty()

    /** Mensagem curta para a pessoa (como no PC); null = falha de rede/servidor (tenta de novo depois). */
    internal fun mensagem(erro: String): String? = when (erro) {
        "tracking_not_found" -> "Os Correios ainda não têm informação desse código."
        "phone_verification_required" -> "PacoteVício: confirme o telefone na sua conta."
        "quota_exceeded" -> "Acabaram as consultas do mês no PacoteVício."
        "missing_api_key", "invalid_api_key" -> "O PacoteVício recusou a chave."
        else -> null
    }

    private fun falha(r: Resposta): Exception =
        mensagem(codigoDoErro(r.corpo))?.let { ConsultaException(it) } ?: java.io.IOException("PacoteVício respondeu ${r.codigo}.")

    /** Confere a chave sem gastar consulta (um código inválido não é cobrado). */
    suspend fun conferirChave(chave: String) {
        val r = pedir(chave, "X")
        val erro = codigoDoErro(r.corpo)
        if (r.codigo in 200..299 || erro == "invalid_tracking_code" || erro == "courier_not_detected") return
        throw falha(r)
    }

    suspend fun consultar(chave: String, codigo: String): Resultado {
        val r = pedir(chave, codigo)
        if (r.codigo !in 200..299) throw falha(r)
        return interpretar(Http.json.parseToJsonElement(r.corpo))
    }

    /** events[] (timestamp em UTC, description, location) e a situação: entregue = status "delivered" ou delivered_at. */
    internal fun interpretar(raiz: JsonElement): Resultado {
        val eventos = raiz.lista("events").orEmpty().mapNotNull { e ->
            val quando = lerDataIso(e.texto("timestamp")) ?: return@mapNotNull null
            var texto = e.texto("description").orEmpty()
            val l = e.obj("location")
            val local = listOfNotNull(l.texto("city"), l.texto("state")).filter { it.isNotEmpty() }.joinToString(" ")
            if (local.isNotEmpty() && !texto.contains(local, ignoreCase = true)) texto += " - $local"
            if (texto.isEmpty()) null else Evento(quando, texto)
        }.sortedByDescending { it.quando }
        val entregue = raiz.texto("status") == "delivered" || !raiz.texto("delivered_at").isNullOrEmpty()
        return Resultado(eventos, entregue)
    }
}
