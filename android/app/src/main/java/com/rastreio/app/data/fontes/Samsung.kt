package com.rastreio.app.data.fontes

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URLDecoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Resultado de uma consulta na loja Samsung. */
data class ConsultaSamsung(
    val eventos: List<Evento>,
    val codigo: String?,
    val produto: String?,
    val entregue: Boolean,
    val previsao: Long?,
)

/**
 * Rastreio dos pedidos da loja Samsung (link "Acompanhe seu pedido" do e-mail, em plusla.samsungscl.com).
 * O link traz o pedido no parâmetro TRACKING_NO; a página consulta a mesma API usada aqui.
 */
object Samsung {
    private const val API = "https://plusla.samsungscl.com/cello/tms/integration/json/TMS_PEXT_EX_0029"
    private const val PAGINA =
        "https://plusla.samsungscl.com/cello/tms/html/tms/prime/ext/TmsTrackAndTraceBrExt.html?TRACKING_NO="

    private val TRACKING_NO = Regex("TRACKING_NO=([^&\\s#]+)", RegexOption.IGNORE_CASE)
    private val ENTREGUE = Regex("(?<!não )\\bentregue\\b|entrega realizada", RegexOption.IGNORE_CASE)
    private val UNIDADES = Regex("\\s*-\\s*\\d+\\s+Unidades?\\.?\\s*$", RegexOption.IGNORE_CASE)
    private val ptBR = Locale.forLanguageTag("pt-BR")

    /** Tira a chave do pedido de um link de rastreio da Samsung, ou null se não for um. */
    fun chaveDoLink(texto: String): String? {
        if (!texto.contains("samsungscl.com", ignoreCase = true)) return null
        // Só desfaz os "%XX" (como o Uri.UnescapeDataString do PC): o "+" é parte da chave, não espaço.
        return TRACKING_NO.find(texto)?.groupValues?.get(1)?.let { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }
    }

    /**
     * Link da página de rastreio com a chave crua, sem escapar: o script da página pega tudo depois do primeiro "="
     * do endereço como está e manda para a API. Escapada, a chave base64 ("...=" → "...%3D") não acha o pedido.
     */
    fun linkDaChave(chave: String): String = PAGINA + chave

    suspend fun consultar(chave: String): ConsultaSamsung {
        val corpo = buildJsonObject {
            put("shprOrderNo", chave)
            put("lssId", "815G")
        }.toString()
        // A API recusa "application/json; charset=utf-8": manda o tipo sem charset (ByteArray não acrescenta).
        val raiz = Http.jsonDe(
            Request.Builder()
                .url(API)
                .header("User-Agent", Http.NAVEGADOR)
                .post(corpo.toByteArray().toRequestBody("application/json".toMediaType()))
                .build(),
        )
        return interpretar(raiz)
    }

    internal fun interpretar(raiz: JsonElement): ConsultaSamsung {
        val erro = raiz.texto("errorcode")
        if (erro != null && erro != "0") {
            throw ConsultaException(raiz.texto("errormsg") ?: "A Samsung não encontrou esse pedido.")
        }

        // Cada etapa (separação, nota fiscal, coleta…) pode ter eventos detalhados dentro dela.
        val brutos = mutableListOf<Evento>()
        raiz.lista("events")?.forEach { etapa ->
            adicionar(brutos, etapa)
            etapa.lista("events")?.forEach { adicionar(brutos, it) }
        }
        if (brutos.isEmpty()) throw ConsultaException("A Samsung ainda não tem rastreio para esse pedido.")
        val eventos = brutos.distinctBy { it.quando to it.descricao }.sortedByDescending { it.quando }
        val entregue = ENTREGUE.containsMatchIn(eventos.first().descricao)

        // "Previsão de Entrega" + "11/12/2026".
        val previsao = runCatching {
            LocalDate.parse(raiz.texto("labelStatusOrderDate"), DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }.getOrNull()

        val produto = raiz.lista("itens")
            ?.mapNotNull { it.texto("desc") }
            ?.firstOrNull { it.isNotBlank() }
            ?.replace(UNIDADES, "")?.trim()

        val codigo = raiz.texto("trackingNumber")?.takeIf { it.isNotEmpty() }
            ?: raiz.texto("orderNumber")?.trimStart('#')
        return ConsultaSamsung(eventos, codigo, produto, entregue, previsao)
    }

    private fun adicionar(eventos: MutableList<Evento>, e: JsonElement) {
        val texto = e.texto("label")?.trim()
        if (texto.isNullOrEmpty()) return
        val quando = lerData(e.texto("date")) ?: return // etapas futuras vêm sem data
        eventos += Evento(quando, limpar(texto))
    }

    /** "03/12/2026 at 15:21" (às vezes só a data). */
    private fun lerData(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val v = s.replace(" at ", " ").replace(" às ", " ").trim()
        val zona = ZoneId.systemDefault()
        for (padrao in listOf("dd/MM/yyyy HH:mm", "dd/MM/yyyy HH:mm:ss")) {
            try {
                return LocalDateTime.parse(v, DateTimeFormatter.ofPattern(padrao)).atZone(zona).toInstant().toEpochMilli()
            } catch (_: java.time.format.DateTimeParseException) {
                // tenta o próximo formato
            }
        }
        return runCatching {
            LocalDate.parse(v, DateTimeFormatter.ofPattern("dd/MM/yyyy")).atStartOfDay(zona).toInstant().toEpochMilli()
        }.getOrNull()
    }

    /** Alguns status vêm em MAIÚSCULAS ("CHEGADA UNIDADE ENTREGADORA - GRU Guarulhos SP"). */
    private fun limpar(s: String): String {
        val partes = s.split(" - ", limit = 2).toMutableList()
        val p0 = partes[0]
        if (p0.length > 3 && p0 == p0.uppercase(ptBR)) {
            partes[0] = p0.first().uppercase(ptBR) + p0.substring(1).lowercase(ptBR)
        }
        return partes.joinToString(" - ")
    }
}
