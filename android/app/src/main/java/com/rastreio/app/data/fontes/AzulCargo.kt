package com.rastreio.app.data.fontes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import java.io.IOException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** AWB e eventos (mais novo primeiro) de um pedido levado pela Azul Cargo. */
data class ConsultaAzul(val awb: String?, val eventos: List<Evento>)

/**
 * Azul Cargo Express pelo número do pedido da loja (ex.: pedido da Samsung levado pela Azul), como o AzulCargo.cs
 * do PC. A página pública edi.onlineapp.com.br/Rastreio?pedido=… (sistema da própria Azul) traz o AWB e os
 * eventos, só com o dia; os horários (programados) de saída e chegada vêm do SmartKargo, pelo AWB.
 */
object AzulCargo {
    const val TRANSPORTADORA = "Azul Cargo"
    private const val SMART_KARGO = "https://azulcargoexpress.smartkargo.com/FrmAWBTracking.aspx"
    private const val AGENTE = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"

    private val zona = ZoneId.systemDefault()
    private val DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val DIA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    private val SO_DIGITOS = Regex("^\\d{6,14}$")
    private val ENTREGUE = Regex("^(Entregue|Entrega realizada|Delivered)", RegexOption.IGNORE_CASE)
    private val LINHA = Regex("<tr>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
    private val LINHA_SK = Regex("<tr[^>]*newstyle-tr[^>]*>(.*?)</tr>", RegexOption.DOT_MATCHES_ALL)
    private val CELULA = Regex("<td[^>]*>(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
    private val AWB = Regex("AWB:\\s*([\\d-]+)")

    fun pagina(pedido: String) = "https://edi.onlineapp.com.br/Rastreio?pedido=" + java.net.URLEncoder.encode(pedido, "UTF-8")

    /** Número que pode ser pedido levado pela Azul (só dígitos). */
    fun podeSer(codigo: String) = SO_DIGITOS.matches(codigo)

    fun entregue(descricao: String) = ENTREGUE.containsMatchIn(descricao)

    suspend fun consultar(pedido: String): ConsultaAzul {
        val html = Http.texto(Request.Builder().url(pagina(pedido)).header("User-Agent", AGENTE).build())
        val (awb, eventos, cidades) = lerPedido(html)
        // Saídas e chegadas do transporte (caminhão ou avião) com hora, pelo sistema de carga da Azul.
        val transportes = awb?.let { runCatching { transportes(it, cidades) }.getOrNull() }.orEmpty()
        return ConsultaAzul(awb, (eventos + transportes).sortedByDescending { it.quando })
    }

    /** Página do pedido: AWB, eventos (sem hora) e o mapa Unidade → "Cidade UF". */
    internal fun lerPedido(html: String): Triple<String?, List<Evento>, Map<String, String>> {
        if (html.contains("Nenhum resultado encontrado", ignoreCase = true)) throw ConsultaException("Pedido não encontrado na Azul Cargo.")
        val awb = AWB.find(html)?.groupValues?.get(1)
        val eventos = mutableListOf<Evento>()
        val cidades = mutableMapOf<String, String>()
        var n = 0L
        for (linha in LINHA.findAll(html)) {
            // Código, Descrição, Data, Unidade, Cidade, Estado
            val cel = CELULA.findAll(linha.groupValues[1]).map { limpar(it.groupValues[1]) }.toList()
            if (cel.size < 6) continue
            val dia = runCatching { LocalDate.parse(cel[2], DIA) }.getOrNull() ?: continue
            val desc = traduzir(cel[0], cel[1])
            val local = listOf(cel[4], cel[5]).filter { it.isNotEmpty() }.joinToString(" ")
            if (cel[3].isNotEmpty() && local.isNotEmpty()) cidades[cel[3].uppercase()] = local
            // Sem hora: alguns segundos só para manter a ordem da página dentro do mesmo dia (não aparecem).
            val quando = dia.atStartOfDay(zona).toInstant().toEpochMilli() + 1000 * n++
            eventos += Evento(quando, if (local.isNotEmpty()) "$desc - $local" else desc, semHora = true)
        }
        return Triple(awb, eventos, cidades)
    }

    /**
     * "Status History" do SmartKargo pelo AWB (577-XXXXXXXX): Departed/Arrived com o número do transporte e a hora
     * da programação dele. Número terminado em "T" é caminhão (a Azul numera caminhões como voos).
     */
    private suspend fun transportes(awb: String, cidades: Map<String, String>): List<Evento> {
        val partes = awb.split('-')
        if (partes.size != 2) return emptyList()
        val (pagina, cookies) = baixar(Request.Builder().url(SMART_KARGO).header("User-Agent", AGENTE).build())
        val form = FormBody.Builder()
        for ((nome, valor) in camposEscondidos(pagina)) form.add(nome, valor)
        form.add("txtPrefix", partes[0]).add("TextBoxAWBno", partes[1]).add("ButtonGO", "Track")
        // A sessão do ASP.NET liga o GET ao POST: devolve os cookies recebidos (só nome=valor, desta consulta).
        val post = Request.Builder().url(SMART_KARGO).header("User-Agent", AGENTE).post(form.build())
        if (cookies.isNotEmpty()) post.header("Cookie", cookies)
        return lerTransportes(baixar(post.build()).first, cidades)
    }

    /** Página e os cookies que ela mandou ("a=1; b=2"). */
    private suspend fun baixar(r: Request): Pair<String, String> = withContext(Dispatchers.IO) {
        Http.cliente.newCall(r).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            resp.body.string() to resp.headers("Set-Cookie").joinToString("; ") { it.substringBefore(';').trim() }
        }
    }

    /** Todos os <input type="hidden"> (o ASP.NET exige o __VIEWSTATE de volta). */
    internal fun camposEscondidos(html: String): List<Pair<String, String>> =
        Regex("<input[^>]*type=\"hidden\"[^>]*>", RegexOption.IGNORE_CASE).findAll(html).mapNotNull { m ->
            val nome = Regex("name=\"([^\"]+)\"").find(m.value)?.groupValues?.get(1) ?: return@mapNotNull null
            nome to decodificar(Regex("value=\"([^\"]*)\"").find(m.value)?.groupValues?.get(1).orEmpty())
        }.toList()

    internal fun lerTransportes(html: String, cidades: Map<String, String>): List<Evento> {
        val tabela = Regex("id=\"GridViewAwbTracking\".*?</table>", RegexOption.DOT_MATCHES_ALL).find(html)?.value ?: return emptyList()
        return LINHA_SK.findAll(tabela).mapNotNull { linha ->
            // Station, Milestone, Pcs, Weight, Flight#, Flight Date, Org, Dest, ULD
            val cel = CELULA.findAll(linha.groupValues[1]).map { limpar(it.groupValues[1]) }.toList()
            if (cel.size < 6) return@mapNotNull null
            val quando = runCatching { LocalDateTime.parse(cel[5], DIA_HORA) }.getOrNull() ?: return@mapNotNull null
            val lugar = cidades[cel[0].uppercase()] ?: cel[0]
            val tipo = if (cel[4].endsWith("T")) "caminhão" else "voo"
            val texto = when (cel[1].lowercase()) {
                "departed" -> "Saiu de $lugar"
                "arrived" -> "Chegou em $lugar"
                else -> "${cel[1]} - $lugar"
            }
            Evento(quando.atZone(zona).toInstant().toEpochMilli(), "$texto ($tipo ${cel[4]}, horário programado)")
        }.toList()
    }

    /** Códigos em inglês da aviação → português (os numerados já vêm em português). */
    private fun traduzir(codigo: String, descricao: String) = when (codigo.uppercase()) {
        "BKD" -> "Reserva feita (Booked)"
        "ATM" -> "Incluído no manifesto de carga"
        "DLV" -> "Entregue"
        else -> descricao
    }

    private fun limpar(s: String) = decodificar(s.replace(Regex("<[^>]+>"), " ")).replace(Regex("\\s+"), " ").trim()

    private val NOMEADAS = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "aacute" to "á", "agrave" to "à", "acirc" to "â", "atilde" to "ã", "eacute" to "é", "ecirc" to "ê",
        "iacute" to "í", "oacute" to "ó", "ocirc" to "ô", "otilde" to "õ", "uacute" to "ú", "ccedil" to "ç",
        "Aacute" to "Á", "Atilde" to "Ã", "Eacute" to "É", "Oacute" to "Ó", "Ccedil" to "Ç",
    )

    /** Entidades HTML (&#231;, &#xE7;, &ccedil;…) → letras. */
    internal fun decodificar(s: String): String = Regex("&(#x?[0-9a-fA-F]+|[a-zA-Z]+);").replace(s) { m ->
        val e = m.groupValues[1]
        when {
            e.startsWith("#x") || e.startsWith("#X") -> e.drop(2).toIntOrNull(16)?.let { String(Character.toChars(it)) }
            e.startsWith("#") -> e.drop(1).toIntOrNull()?.let { String(Character.toChars(it)) }
            else -> NOMEADAS[e]
        } ?: m.value
    }
}
