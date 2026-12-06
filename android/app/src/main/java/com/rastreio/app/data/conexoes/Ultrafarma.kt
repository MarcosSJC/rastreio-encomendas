package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.texto
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime

/** Uma linha de "Meus pedidos" da Ultrafarma. */
data class PedidoUltrafarma(val numero: String, val status: String, val data: LocalDateTime?, val link: String)

/** Detalhe de um pedido: etapas com data/hora, produtos e o link de rastreio da transportadora. */
data class DetalheUltrafarma(val eventos: List<Evento>, val titulo: String, val rastrear: String?)

/**
 * Lê os pedidos da Ultrafarma na "Central do Cliente" com o login guardado pelo navegador interno: lista
 * "Meus pedidos" e, para cada pedido, as etapas (aprovado, separação, faturado, transporte, entregue).
 * O rastreio da transportadora (Packslog) tem verificação anti-robô, então fica só como link para abrir.
 */
object Ultrafarma {
    const val TRANSPORTADORA = "Ultrafarma"
    const val PAGINA_PEDIDOS = "https://www.ultrafarma.com.br/central-do-cliente/pedidos"

    fun final(status: String): Boolean =
        Regex("^(Entregue|Cancelad|Devolvid)", RegexOption.IGNORE_CASE).containsMatchIn(status)

    /** Pedidos de "Meus pedidos", ou null se o login expirou. */
    suspend fun lerPedidos(nav: Navegador): List<PedidoUltrafarma>? {
        if (!nav.navegar(PAGINA_PEDIDOS)) Navegador.naoRespondeu("A Ultrafarma")
        val u = nav.url ?: return null
        if (!u.host.orEmpty().endsWith("ultrafarma.com.br", true) || !u.path.orEmpty().startsWith("/central-do-cliente", true)) {
            return null
        }
        // A tabela é montada depois do carregamento: espera as linhas aparecerem.
        var json = "[]"
        for (i in 0 until 20) {
            json = nav.js(SCRIPT_LISTA) ?: "[]"
            if (json != "[]") break
            delay(500)
        }
        return (Json.parseToJsonElement(json) as? JsonArray).orEmpty().mapNotNull { e ->
            val numero = Datas.limpar(e.texto("numero"))
            if (numero.isEmpty()) return@mapNotNull null
            PedidoUltrafarma(numero, etapa(e.texto("status")), Datas.dataHora(e.texto("data")), e.texto("link")?.ifEmpty { null } ?: PAGINA_PEDIDOS)
        }
    }

    suspend fun detalhar(nav: Navegador, link: String): DetalheUltrafarma? {
        if (!nav.navegar(link)) return null
        var json: String? = null
        for (i in 0 until 20) {
            json = nav.js(SCRIPT_DETALHE)
            if (!json.isNullOrEmpty()) break
            delay(500)
        }
        if (json.isNullOrEmpty()) return null
        val r = Json.parseToJsonElement(json) as? JsonObject ?: return null
        val eventos = (r["etapas"] as? JsonArray).orEmpty().mapNotNull { e ->
            val quando = Datas.dataHora("${e.texto("data").orEmpty()} ${e.texto("hora").orEmpty()}") ?: return@mapNotNull null
            Evento(Datas.millis(quando), etapa(e.texto("nome")))
        }
        val produtos = (r["produtos"] as? JsonArray).orEmpty()
            .map { Datas.limpar((it as? JsonPrimitive)?.content) }.filter { it.isNotEmpty() }
        val titulo = when (produtos.size) {
            0 -> ""
            1 -> produtos[0]
            else -> "${produtos[0]} (+${produtos.size - 1})"
        }
        return DetalheUltrafarma(eventos.sortedByDescending { it.quando }, titulo, r.texto("rastrear")?.ifEmpty { null })
    }

    /** Nome da etapa como o site escreve ("separacao", "TRANSPORTE") → texto da lista. */
    internal fun etapa(nome: String?): String {
        val t = Datas.limpar(nome)
        return when (t.lowercase()) {
            "aprovado" -> "Pagamento aprovado"
            "separacao", "separação" -> "Em separação"
            "faturado" -> "Faturado (nota fiscal emitida)"
            "transporte" -> "Em transporte"
            "entregue" -> "Entregue"
            "cancelado" -> "Cancelado"
            "" -> ""
            else -> t.first().uppercase() + t.substring(1).lowercase()
        }
    }

    private val SCRIPT_LISTA = """
        (() => {
          const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
          return JSON.stringify([...document.querySelectorAll('.orders .table-body .table-item')].map(l => {
            const ps = [...l.querySelectorAll(':scope > p')];
            const a = l.querySelector('a[href*="/pedido/"]');
            return { numero: txt(ps[0]), status: txt(ps[1]), data: txt(l.querySelector('.order-date')), link: a ? a.href : '' };
          }));
        })()
    """.trimIndent()

    private val SCRIPT_DETALHE = """
        (() => {
          const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
          const passos = [...document.querySelectorAll('.order-progress .step.selected .step-info')];
          if (!document.querySelector('.order-details') ) return '';
          const etapas = passos.map(s => {
            const ps = [...s.querySelectorAll('p')];
            const dt = [...s.querySelectorAll('.step-info-datetime')].map(txt);
            return { nome: txt(ps.find(p => !p.classList.contains('step-info-datetime'))), data: dt[0] || '', hora: dt[1] || '' };
          });
          const produtos = [...document.querySelectorAll('.order-product-item > span')].map(txt);
          const r = [...document.querySelectorAll('a[href]')].find(a => /sigaentrega|packslog|rastre/i.test(a.href) && /rastrear/i.test(txt(a)));
          return JSON.stringify({ etapas, produtos, rastrear: r ? r.href : '' });
        })()
    """.trimIndent()
}
