package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.Evento
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** Etapas do envio e se o entregador já saiu (mapa ao vivo). */
data class EnvioMl(val etapas: List<Evento>, val aoVivo: Boolean)

/** Uma compra em andamento lida da página "Minhas compras" do Mercado Livre. */
data class CompraMl(val id: String, val titulo: String, val status: String, val previsao: String, val link: String?)

/**
 * Lê as compras em andamento do Mercado Livre com o login guardado pelo navegador interno.
 * A página "Minhas compras" já vem com os dados dentro dela (script __NORDIC_RENDERING_CTX__).
 */
object MercadoLivre {
    const val TRANSPORTADORA = "Mercado Livre"
    const val PAGINA_COMPRAS = "https://myaccount.mercadolivre.com.br/my_purchases/list"

    /** Compras em andamento, ou null se o login expirou. */
    suspend fun lerCompras(nav: Navegador): List<CompraMl>? {
        if (!nav.navegar(PAGINA_COMPRAS)) Navegador.naoRespondeu("O Mercado Livre")
        val u = nav.url ?: return null
        if (!u.host.orEmpty().startsWith("myaccount.", true) || !u.path.orEmpty().contains("my_purchases", true)) {
            return null // caiu na tela de login
        }
        repeat(10) {
            val script = nav.js("(() => { const e = document.getElementById('__NORDIC_RENDERING_CTX__'); return e ? e.textContent : null; })()")
            if (!script.isNullOrEmpty()) return extrair(script)
            delay(500)
        }
        Navegador.erro("Não reconheci a página de compras do Mercado Livre.")
    }

    /** Texto visível de uma página do Mercado Livre (para achar a data da compra). */
    suspend fun textoDaPagina(nav: Navegador, url: String): String? {
        if (!nav.navegar(url)) return null
        delay(1500) // a página termina de montar
        return nav.js("document.body ? document.body.innerText : null")
    }

    /**
     * Etapas do envio com data e hora reais, lidas da página "detalhe do envio" (bloco "story" dentro da página),
     * como no app do PC. O link da compra (/status) é aberto e, se ele não trouxer as etapas, segue para a página
     * do envio. Também diz se o entregador já saiu (aí a página da compra mostra o mapa ao vivo).
     */
    suspend fun envio(nav: Navegador, link: String): EnvioMl {
        val compra = html(nav, link)
        var html = compra
        if (html != null && !html.contains("\"story\":[")) {
            val m = Regex("""shipments(?:\\u002F|/)(?:v2(?:\\u002F|/))?(\d{6,})(?:\\u002F|/)""").find(html)
            if (m != null) html = html(nav, "https://myaccount.mercadolivre.com.br/shipments/${m.groupValues[1]}/detail")
        }
        return EnvioMl(html?.let(::lerEtapas).orEmpty(), saiuParaEntrega(compra) || saiuParaEntrega(html))
    }

    /** O envio está com o entregador ("shipment_substatus":"out_for_delivery"), com ou sem aspas escapadas. */
    internal fun saiuParaEntrega(html: String?): Boolean =
        html != null && Regex("""shipment_substatus\\?"\s*:\s*\\?"out_for_delivery""").containsMatchIn(html)

    private suspend fun html(nav: Navegador, url: String): String? {
        if (!nav.navegar(url)) return null
        return nav.js("document.documentElement.outerHTML")
    }

    /** As etapas ("message" de cada etapa + "submilestones" com data), da mais nova para a mais antiga. */
    internal fun lerEtapas(html: String): List<Evento> {
        val i = html.indexOf("\"story\":[")
        if (i < 0) return emptyList()
        val inicio = i + 8
        val historia = runCatching { Json.parseToJsonElement(html.substring(inicio, fimDoJson(html, inicio))) }.getOrNull() as? JsonArray
            ?: return emptyList()
        val eventos = mutableListOf<Evento>()
        for (etapa in historia) {
            val nome = texto(etapa, "message").orEmpty().trim()
            val subs = (etapa as? JsonObject)?.get("submilestones") as? JsonArray ?: continue
            for (s in subs) {
                val quando = texto(s, "date")?.let { d ->
                    runCatching { java.time.OffsetDateTime.parse(d).toInstant().toEpochMilli() }.getOrNull()
                } ?: continue
                val msg = texto(s, "message").orEmpty().replace(Regex("\\s+"), " ").trim().trimEnd('.')
                val descricao = when {
                    nome.isEmpty() -> msg
                    msg.isEmpty() || msg.equals(nome, ignoreCase = true) -> nome
                    else -> "$nome — $msg"
                }
                if (descricao.isNotEmpty()) eventos += Evento(quando, descricao)
            }
        }
        return eventos.sortedByDescending { it.quando }
    }

    /**
     * Junta as etapas da página do envio com o histórico que já havia. Os status lidos da lista de compras (ex.:
     * "Reagendado — Chegará hoje"), que a página do envio não mostra, ficam no lugar, pela hora em que apareceram:
     * se fossem descartados, voltariam na próxima atualização com outra hora e avisariam de novo.
     */
    internal fun juntarEtapas(etapas: List<Evento>, antes: List<Evento>): List<Evento> {
        val nomes = etapas.map { it.descricao }.toSet()
        val outros = antes.filter { it.descricao !in nomes }.distinctBy { it.descricao }
        return (etapas + outros).sortedByDescending { it.quando }
    }

    /** Tira as compras das listas em andamento (tudo menos "past-list" e "loading-list"). */
    internal fun extrair(script: String): List<CompraMl> {
        val marca = "_n.ctx.r="
        val i = script.indexOf(marca)
        if (i < 0) Navegador.erro("Não reconheci a página de compras do Mercado Livre.")
        val inicio = i + marca.length
        val raiz = Json.parseToJsonElement(script.substring(inicio, fimDoJson(script, inicio)))

        val compras = mutableListOf<CompraMl>()
        val vistos = mutableSetOf<String>()
        for (lista in todos(raiz) { texto(it, "uiType") == "list" }) {
            val id = texto(lista, "id").orEmpty()
            if (!id.endsWith("-list") || id == "past-list" || id == "loading-list") continue
            for (item in todos(lista) { texto(it, "uiType") == "list-item" }) {
                val rotulo = texto((item as JsonObject)["data"], "srLabel")
                if (rotulo.isNullOrBlank()) continue
                val status = textoDoBloco(item, "list-item-pill").orEmpty()
                val previsao = textoDoBloco(item, "paragraph-").orEmpty()
                val link = todos(item) { texto(it, "redirectUrl")?.contains("/status") == true }
                    .firstNotNullOfOrNull { texto(it, "redirectUrl") }
                // Uma compra pode virar vários pacotes (packId); cada pacote é uma linha.
                val pacoteId = todos(item) { texto(it, "pack_id") != null }.firstNotNullOfOrNull { texto(it, "pack_id") }
                val compraId = pacoteId
                    ?: todos(item) { texto(it, "purchase_id") != null }.firstNotNullOfOrNull { texto(it, "purchase_id") }
                    ?: texto(item, "id") ?: rotulo
                if (!vistos.add(compraId)) continue

                var titulo = rotulo
                val corte = if (status.isNotEmpty()) rotulo.indexOf(", $status") else -1
                if (corte > 0) titulo = rotulo.substring(0, corte)
                compras += CompraMl(compraId, titulo.trim(), status.trim(), previsao.trim(), link)
            }
        }
        return compras
    }

    /** Onde termina o objeto JSON que começa em [inicio] (conta chaves fora das aspas). */
    private fun fimDoJson(s: String, inicio: Int): Int {
        var nivel = 0
        var aspas = false
        var escape = false
        for (k in inicio until s.length) {
            val c = s[k]
            if (aspas) {
                when {
                    escape -> escape = false
                    c == '\\' -> escape = true
                    c == '"' -> aspas = false
                }
                continue
            }
            when (c) {
                '"' -> aspas = true
                '{', '[' -> nivel++
                '}', ']' -> if (--nivel == 0) return k + 1
            }
        }
        return s.length
    }

    private fun texto(e: JsonElement?, nome: String): String? {
        val v = (e as? JsonObject)?.get(nome) as? JsonPrimitive ?: return null
        return if (v.isString || v.content.toDoubleOrNull() != null) v.content else null
    }

    private fun textoDoBloco(raiz: JsonElement, prefixoId: String): String? =
        todos(raiz) { texto(it, "id").orEmpty().startsWith(prefixoId) }
            .map { texto((it as JsonObject)["data"], "text") }
            .firstOrNull { !it.isNullOrBlank() }

    /** Todos os objetos (em profundidade, na ordem do documento) que passam no filtro. */
    private fun todos(e: JsonElement, filtro: (JsonElement) -> Boolean): Sequence<JsonElement> = sequence {
        val pilha = ArrayDeque<JsonElement>()
        pilha.addLast(e)
        while (pilha.isNotEmpty()) {
            val atual = pilha.removeLast()
            when (atual) {
                is JsonObject -> {
                    if (filtro(atual)) yield(atual)
                    atual.values.reversed().forEach { pilha.addLast(it) }
                }
                is JsonArray -> atual.reversed().forEach { pilha.addLast(it) }
                else -> Unit
            }
        }
    }
}
