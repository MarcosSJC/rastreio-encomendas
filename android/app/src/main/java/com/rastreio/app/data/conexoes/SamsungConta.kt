package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.lerDataIso
import com.rastreio.app.data.fontes.lista
import com.rastreio.app.data.fontes.obj
import com.rastreio.app.data.fontes.texto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.net.URLEncoder

/** Um pedido da conta na loja Samsung (com o rastreio da transportadora, quando já tem). */
data class PedidoSamsung(
    val pedido: String,
    val data: Long?,
    val status: String,
    val cancelado: Boolean,
    val titulo: String,
    val rastreio: String?,
    val linkRastreio: String?,
    val eventos: List<Evento>,
    val entregue: Boolean,
    val previsao: Long?,
)

/**
 * Lê os pedidos da loja Samsung (plataforma VTEX) com o login guardado pelo navegador interno: a página da
 * conta consulta /api/oms/user/orders (lista) e /api/oms/user/orders/{pedido} (detalhe); o app faz as mesmas
 * consultas de dentro da página.
 */
object SamsungConta {
    private const val BASE = "https://shop.samsung.com/br"
    const val PAGINA_PEDIDOS = "https://shop.samsung.com/br/account#/orders"
    const val PAGINA_LOGIN = "https://shop.samsung.com/br/login?returnUrl=%2Fbr%2Faccount%23%2Forders"

    /** Pedidos dos últimos [dias] dias (e os que [manter] pedir); null se o login expirou. */
    suspend fun ler(nav: Navegador, dias: Int, manter: Set<String>): List<PedidoSamsung>? {
        // A loja troca de página pela própria página: só importa ter terminado.
        if (!nav.navegar("$BASE/account")) Navegador.naoRespondeu("A Samsung")
        val lista = buscar(nav, "/api/oms/user/orders/?page=1&per_page=20") ?: return null
        val itens = Json.parseToJsonElement(lista).lista("list") ?: return null
        val limite = System.currentTimeMillis() - dias * 24L * 3600 * 1000
        val pedidos = mutableListOf<PedidoSamsung>()
        for (o in itens) {
            val id = o.texto("orderId").orEmpty()
            val data = lerDataIso(o.texto("creationDate"))
            if (id.isEmpty() || (data != null && data < limite && id !in manter)) continue
            val detalhe = buscar(nav, "/api/oms/user/orders/" + URLEncoder.encode(id, "UTF-8"))
            pedidos += interpretar(o, detalhe?.let { Json.parseToJsonElement(it) })
        }
        return pedidos
    }

    internal fun interpretar(o: JsonElement, detalhe: JsonElement?): PedidoSamsung {
        val id = o.texto("orderId").orEmpty()
        val status = o.texto("statusDescription")?.ifEmpty { null } ?: o.texto("status").orEmpty()
        val cancelado = o.texto("status").orEmpty().contains("cancel", true)
        var entregue = (o as? JsonObject)?.get("isAllDelivered")?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
        val previsao = lerDataIso(o.texto("ShippingEstimatedDateMax"))
        var titulo = ""
        var rastreio: String? = null
        var link: String? = null
        val eventos = mutableListOf<Evento>()

        if (detalhe != null) {
            val nomes = detalhe.lista("items")?.mapNotNull { it.texto("name")?.ifEmpty { null } }?.distinct().orEmpty()
            titulo = when (nomes.size) {
                0 -> ""
                1 -> nomes[0]
                else -> "${nomes[0]} (+${nomes.size - 1})"
            }
            detalhe.obj("packageAttachment").lista("packages")?.forEach { p ->
                if (rastreio == null) rastreio = p.texto("trackingNumber")?.ifEmpty { null }
                if (link == null) link = p.texto("trackingUrl")?.ifEmpty { null }
                val cs = p.obj("courierStatus") ?: return@forEach
                if ((cs["finished"] as? JsonPrimitive)?.booleanOrNull == true) entregue = true
                cs.lista("data")?.forEach { e ->
                    val quando = lerDataIso(e.texto("createDate"))
                    val desc = e.texto("description")
                    if (quando != null && !desc.isNullOrEmpty()) {
                        val local = listOfNotNull(e.texto("city"), e.texto("state")).filter { it.isNotEmpty() }.joinToString(" ")
                        eventos += Evento(quando, if (local.isNotEmpty()) "$desc - $local" else desc)
                    }
                }
            }
        }
        if (eventos.isEmpty() && status.isNotEmpty()) {
            eventos += Evento(lerDataIso(o.texto("lastChange")) ?: System.currentTimeMillis(), if (entregue) "Entregue" else status)
        }
        return PedidoSamsung(
            id, lerDataIso(o.texto("creationDate")), status, cancelado, titulo, rastreio, link,
            eventos.sortedByDescending { it.quando }, entregue, previsao,
        )
    }

    /** GET de dentro da página; null se o login expirou (401/403). */
    private suspend fun buscar(nav: Navegador, caminho: String): String? {
        val r = nav.buscar(BASE + caminho)
        if (r.startsWith("ERRO ")) {
            if (r == "ERRO 401" || r == "ERRO 403") return null
            throw java.io.IOException("A Samsung respondeu ${r.substring(5)}")
        }
        return r.takeIf { it.trimStart().startsWith("{") }
    }
}
