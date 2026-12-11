package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.ConsultaException
import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.lerDataIso
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.net.URLEncoder
import java.util.Locale

/** Uma encomenda da conta do Rastreaê. */
data class EncomendaRastreae(
    val codigo: String,
    val titulo: String?,
    val loja: String?,
    val situacao: String?,
    val previsao: Long?,
    val eventos: List<Evento>,
)

/**
 * Lê as encomendas da conta do Rastreaê (Mandaê) com o login guardado pelo navegador interno. O app abre as
 * páginas do próprio site, escondidas, e lê as respostas que a página recebe (lista em /me/encomendas,
 * histórico em /rastreamentos/<código>). Não chama o servidor por fora.
 */
object Rastreae {
    const val TRANSPORTADORA = "Rastreaê"
    const val PAGINA_ENCOMENDAS = "https://rastreae.com.br/minhas-encomendas"
    private const val API = "rastreae.api.mandae.com.br/v2/"

    fun paginaResultado(codigo: String) = "https://rastreae.com.br/resultado/" + URLEncoder.encode(codigo, "UTF-8")

    fun ehListaDeEncomendas(url: String) = url.contains(API + "me/encomendas", ignoreCase = true)

    /** Situações da aba "Finalizadas" do Rastreaê (entregue, cancelada, devolvida…). */
    private val FINAIS = setOf("entregue", "extraviada", "cancelada", "devolvida", "devolvidapararemetente", "bloqueada")

    fun entregue(situacao: String?) = situacao != null && situacao.lowercase() in FINAIS

    /** Situação do Rastreaê ("EmTransito") em texto ("Em trânsito"). */
    fun textoSituacao(situacao: String?): String = when (situacao) {
        null, "" -> ""
        "EmTransito" -> "Em trânsito"
        "SaiuParaEntrega" -> "Saiu para entrega"
        "AguardandoRetiradaDestinatario" -> "Aguardando retirada"
        "DevolvidaParaRemetente" -> "Devolvida ao remetente"
        "EmDevolucao" -> "Em devolução"
        "NaoColetada" -> "Não coletada"
        else -> {
            val t = situacao.replace(Regex("(?<=[a-zà-ú])(?=[A-Z])"), " ")
            if (t.length > 1) t.take(1) + t.substring(1).lowercase(Locale.forLanguageTag("pt-BR")) else situacao
        }
    }

    /** Encomendas da conta, ou null se o login expirou. */
    /** [pular]: encomendas já finalizadas no app, com histórico; não precisa abrir de novo. */
    suspend fun lerEncomendas(nav: Navegador, pular: (String) -> Boolean = { false }): List<EncomendaRastreae>? {
        if (!nav.temCaptura) throw ConsultaException("Atualize o \"Android System WebView\" na Play Store para ler o Rastreaê.")
        val listas = capturarListas(nav)
        if (listas.isEmpty()) {
            // Sem a lista: ou caiu na tela de login, ou o site não respondeu.
            if (nav.url?.host?.endsWith("rastreae.com.br", true) == false) return null
            if (nav.url?.path.orEmpty().contains("login", true)) return null
            Navegador.naoRespondeu("O Rastreaê")
        }

        val itens = mutableListOf<EncomendaRastreae>()
        for (lista in listas) {
            val encomendas = (Json.parseToJsonElement(lista) as? JsonObject)?.get("encomendas") as? JsonArray ?: continue
            for (o in encomendas) {
                val codigo = codigo(o) ?: continue
                if (itens.any { it.codigo == codigo }) continue
                itens += EncomendaRastreae(
                    codigo,
                    primeiro(o, "apelido", "nomeEncomenda", "descricao", "titulo", "nome"),
                    loja(o),
                    primeiro(o, "situacao", "status"),
                    data(primeiro(o, "previsaoEntrega", "dataPrevisaoEntrega", "previsao", "dataPrevista")),
                    emptyList(),
                )
            }
        }

        // Histórico de cada uma: a página de resultado do próprio site.
        for (i in itens.indices) {
            if (pular(itens[i].codigo) && entregue(itens[i].situacao)) continue
            comHistorico(nav, itens[i])?.let { itens[i] = it }
        }
        return itens
    }

    /** Histórico de encomendas pelo código: a página de resultado abre sem login. As que o site não mostrar ficam de fora. */
    suspend fun lerPorCodigo(nav: Navegador, codigos: List<String>): List<EncomendaRastreae> {
        if (!nav.temCaptura) throw ConsultaException("Atualize o \"Android System WebView\" na Play Store para ler o Rastreaê.")
        return codigos.mapNotNull { comHistorico(nav, EncomendaRastreae(it, null, null, null, null, emptyList())) }
            .filter { it.eventos.isNotEmpty() }
    }

    /** Abre a página de resultado da encomenda e completa com o que ela recebe, ou null se não vier nada. */
    private suspend fun comHistorico(nav: Navegador, e: EncomendaRastreae): EncomendaRastreae? {
        nav.limparRespostas()
        nav.navegar(paginaResultado(e.codigo))
        val json = nav.esperarResposta(40_000) { it.contains(API + "rastreamentos/", true) }?.corpo ?: return null
        val raiz = runCatching { Json.parseToJsonElement(json) }.getOrNull() ?: return null
        return e.copy(
            eventos = historico(raiz),
            previsao = e.previsao ?: data(primeiro(raiz, "dataChegadaVendida", "previsaoEntrega")),
            situacao = e.situacao ?: primeiro(raiz, "situacaoEncomenda", "situacao"),
            // O Rastreaê não diz a loja; mostra a transportadora (ex.: "Dias_hub" → "Dias hub").
            titulo = e.titulo ?: primeiro(raiz, "transportadora")?.replace('_', ' '),
        )
    }

    /**
     * Abre "Minhas encomendas" e junta as listas das duas abas. Com "Em trânsito" vazia a própria página
     * troca para "Finalizadas"; se não trocar, o app toca na aba "Finalizadas".
     */
    private suspend fun capturarListas(nav: Navegador): List<String> {
        val listas = mutableListOf<String>()
        nav.limparRespostas()
        nav.navegar(PAGINA_ENCOMENDAS)
        val primeira = nav.esperarResposta(40_000, ::ehListaDeEncomendas) ?: return listas
        listas += primeira.corpo
        // A página pode trocar sozinha de aba logo em seguida.
        nav.esperarResposta(4_000, ::ehListaDeEncomendas)?.let { listas += it.corpo }
        if (listas.size < 2) {
            nav.js(
                "(() => { const b = [...document.querySelectorAll('button,[role=tab],a,li,div,span')]" +
                    ".find(e => e.children.length <= 2 && (e.textContent || '').trim().startsWith('Finalizadas')); if (b) b.click(); return null; })()",
            )
            nav.esperarResposta(15_000, ::ehListaDeEncomendas)?.let { listas += it.corpo }
        }
        return listas
    }

    private fun historico(raiz: JsonElement): List<Evento> {
        val h = (raiz as? JsonObject)?.get("historico") as? JsonArray ?: return emptyList()
        val eventos = mutableListOf<Evento>()
        for (e in h) {
            val quando = data(primeiro(e, "dataHora", "data")) ?: continue
            var texto = primeiro(e, "descricao", "mensagem", "titulo").orEmpty()
            val local = primeiro(e, "complemento", "local", "cidade")
            if (!local.isNullOrEmpty() && !texto.contains(local, ignoreCase = true)) {
                texto = if (texto.isNotEmpty()) "$texto - $local" else local
            }
            if (texto.isNotEmpty()) eventos += Evento(quando, texto)
        }
        return eventos.sortedByDescending { it.quando }
    }

    private fun codigo(o: JsonElement) = primeiro(o, "codigoRastreamento", "codigoRastreio", "trackingCode", "codigo")

    private fun loja(o: JsonElement): String? {
        val obj = o as? JsonObject ?: return null
        for (nome in listOf("loja", "remetente", "embarcador", "vendedor", "nomeLoja", "nomeRemetente")) {
            val v = obj.entries.firstOrNull { it.key.equals(nome, true) }?.value ?: continue
            if (v is JsonPrimitive && v.isString && v.content.isNotEmpty()) return v.content
            if (v is JsonObject) primeiro(v, "nome", "nomeFantasia", "razaoSocial")?.let { return it }
        }
        return null
    }

    /** Primeira propriedade (sem diferenciar maiúsculas) com texto ou número. */
    private fun primeiro(o: JsonElement, vararg nomes: String): String? {
        val obj = o as? JsonObject ?: return null
        for (nome in nomes) {
            for ((k, v) in obj) {
                if (!k.equals(nome, true) || v !is JsonPrimitive) continue
                if (!v.isString && v.content.toDoubleOrNull() == null) continue
                val t = v.content.trim()
                if (t.isNotEmpty()) return t
            }
        }
        return null
    }

    /** Data com fuso, sem fuso (horário local) ou "dd/MM/yyyy [HH:mm]". */
    private fun data(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        runCatching { java.time.OffsetDateTime.parse(s).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
        runCatching { Datas.millis(java.time.LocalDateTime.parse(s)) }.getOrNull()?.let { return it }
        return Datas.dataHora(s)?.let { Datas.millis(it) } ?: lerDataIso(s)
    }
}
