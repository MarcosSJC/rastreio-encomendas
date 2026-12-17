package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.ConsultaException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.ZoneId

/** Uma compra da conta da Shopee com código de rastreio e o histórico mostrado no pedido. */
data class CompraShopee(
    val pedido: String,
    val codigo: String,
    val titulo: String?,
    val dataCompra: LocalDate?,
    val eventos: List<Evento>,
    val finalizado: Boolean,
)

/**
 * Lê "Minhas compras" da conta da Shopee com o login guardado pelo navegador interno. O app abre a página do
 * próprio site, escondida, e lê as respostas que ela recebe (como o ShopeeConta.cs do PC).
 */
object ShopeeConta {
    const val PAGINA_COMPRAS = "https://shopee.com.br/user/purchase"
    private const val API_LISTA = "/api/v4/order/get_all_order_and_checkout_list"
    private const val API_DETALHE = "/api/v4/order/get_order_detail"

    /**
     * Está na hora de abrir a conta? Cada leitura abre o site inteiro com o login da pessoa; de 15 em 15 minutos a
     * Shopee passa a pedir verificação e login de novo. A conta só serve para achar compra nova (o andamento vem do
     * rastreio público da SPX), então basta de vez em quando. Com verificação pendente não insiste: espera a pessoa.
     */
    fun horaDeLer(lidaEm: Long, agora: Long, manual: Boolean, verificar: Boolean): Boolean {
        if (verificar) return false
        return lidaEm > agora || agora - lidaEm >= if (manual) MANUAL else AUTOMATICO
    }

    private const val AUTOMATICO = 4 * 3_600_000L
    private const val MANUAL = 10 * 60_000L

    /** A página foi para a tela de login, mas o cookie do login continua aqui. */
    class PediuLogin : ConsultaException("A Shopee pediu o login — confiro de novo na próxima leitura.")

    fun ehListaDePedidos(url: String) = url.contains(API_LISTA, ignoreCase = true)

    /** Chave guardada no pacote para saber de que pedido ele veio. */
    fun chave(pedido: String) = "shopee:$pedido"

    fun linkDoPedido(pedido: String) = "https://shopee.com.br/user/purchase/order/$pedido"

    private fun caiuNoLogin(nav: Navegador): Boolean {
        val caminho = nav.url?.path.orEmpty()
        return caminho.contains("login", true) || caminho.contains("signup", true)
    }

    /**
     * A resposta sem pedidos é de quem não está logado: erro 19 da API ou sem o cookie SPC_U com o número
     * da conta (o site põe "-" ou apaga quando sai).
     */
    private fun semLogin(resposta: String): Boolean {
        val erro = runCatching { (caminho(Json.parseToJsonElement(resposta), "error") as? JsonPrimitive)?.content }.getOrNull()
        return erro == "19" || semCookie()
    }

    private fun semCookie(): Boolean {
        val cookies = android.webkit.CookieManager.getInstance().getCookie("https://shopee.com.br").orEmpty()
        val usuario = Regex("(?:^|;\\s*)SPC_U=([^;]*)").find(cookies)?.groupValues?.get(1)
        return usuario.isNullOrBlank() || usuario == "-"
    }

    private fun nasCompras(nav: Navegador): Boolean {
        val u = nav.url ?: return false
        return u.host.orEmpty().endsWith("shopee.com.br", true) && u.path.orEmpty().startsWith("/user/purchase", true)
    }

    /**
     * Compras com código de rastreio, ou null se o login expirou. [pular] diz que pedidos não precisam ser
     * abertos de novo (já finalizados no app ou excluídos).
     */
    suspend fun lerCompras(nav: Navegador, pular: (String) -> Boolean): List<CompraShopee>? {
        val lista = capturar(nav, PAGINA_COMPRAS, API_LISTA)
        if (nav.url != null && !nasCompras(nav)) {
            // Só a página de login quer dizer que o login acabou. A Shopee também manda leituras automáticas
            // para uma verificação anti-robô (/verify/…): aí o login continua valendo, só tenta de novo depois.
            if (caiuNoLogin(nav)) {
                if (semCookie()) return null
                throw PediuLogin()
            }
            Navegador.verificacao("A Shopee pediu uma verificação — abra a Shopee em Lojas e faça a verificação.")
        }
        if (lista == null) {
            if (!nav.temCaptura) throw ConsultaException("Atualize o \"Android System WebView\" na Play Store para ler as compras da Shopee.")
            Navegador.naoRespondeu("A Shopee")
        }
        if (!lista.contains("order_or_checkout_data")) {
            // Sem login a API responde, mas sem a lista de pedidos. Outra recusa (limite de acessos) é passageira.
            if (semLogin(lista)) return null
            Navegador.erro("A Shopee não mostrou as compras agora — tento de novo na próxima atualização.")
        }

        // Pedidos da primeira página de "Minhas compras" (os mais recentes).
        val pedidos = mutableListOf<String>()
        val limite = System.currentTimeMillis() - 30L * 24 * 3600 * 1000
        val dados = caminho(Json.parseToJsonElement(lista), "new_data", "order_or_checkout_data") as? JsonArray
        dados.orEmpty().forEach { d ->
            val det = caminho(d, "order_list_detail") ?: return@forEach
            val id = caminho(det, "info_card", "order_id") as? JsonPrimitive ?: return@forEach
            // Último movimento há mais de um mês: compra antiga, não precisa abrir.
            val ct = (caminho(det, "shipping", "tracking_info", "ctime") as? JsonPrimitive)?.content?.toLongOrNull()
            if (ct != null && ct > 0 && ct * 1000 < limite) return@forEach
            // Cancelado: não tem o que rastrear.
            val st = (caminho(det, "status", "list_view_status_label", "text") as? JsonPrimitive)?.content
            if (st != null && st.contains("cancel", true)) return@forEach
            val pedido = id.content
            if (!pular(pedido)) pedidos += pedido
        }

        val compras = mutableListOf<CompraShopee>()
        for (pedido in pedidos) {
            val json = capturar(nav, linkDoPedido(pedido), API_DETALHE, pedido) ?: continue
            val data = caminho(Json.parseToJsonElement(json), "data") ?: continue
            ler(data, pedido)?.let { compras += it }
        }
        return compras
    }

    internal fun ler(data: JsonElement, pedido: String): CompraShopee? {
        // Um pedido pode ter mais de um pacote; o app usa o primeiro com código.
        val envios = caminho(data, "pc_shipping", "forder_shipping_info_list") as? JsonArray ?: return null
        for (envio in envios) {
            val codigo = (caminho(envio, "tracking_number") as? JsonPrimitive)?.content?.trim()
            if (codigo.isNullOrEmpty() || codigo == "null") continue
            val eventos = mutableListOf<Evento>()
            (caminho(envio, "tracking_info_list") as? JsonArray).orEmpty().forEach { e ->
                val texto = (caminho(e, "description") as? JsonPrimitive)?.content?.trim()
                val quando = segundos(caminho(e, "ctime"))
                if (texto.isNullOrEmpty() || quando == null) return@forEach
                if (eventos.isEmpty() || eventos.last().descricao != texto) eventos += Evento(quando, texto)
            }
            eventos.sortByDescending { it.quando }

            var titulo: String? = null
            (caminho(data, "info_card", "parcel_cards") as? JsonArray).orEmpty().forEach { c ->
                (caminho(c, "product_info", "item_groups") as? JsonArray).orEmpty().forEach { g ->
                    (caminho(g, "items") as? JsonArray).orEmpty().forEach { i ->
                        if (titulo == null) titulo = (caminho(i, "name") as? JsonPrimitive)?.content
                    }
                }
            }

            val info = caminho(data, "pc_processing_info")
            val entregue = jaFoi(segundos(info?.let { caminho(it, "delivery_time") }), eventos) ||
                jaFoi(segundos(info?.let { caminho(it, "complete_time") }), eventos) ||
                (eventos.isNotEmpty() && Regex("(?<!não )\\bentregue\\b|cancelad|devolvid", RegexOption.IGNORE_CASE)
                    .containsMatchIn(eventos[0].descricao))
            val criado = segundos(info?.let { caminho(it, "create_time") })
            return CompraShopee(
                pedido, codigo, titulo,
                criado?.let { java.time.Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate() },
                eventos, entregue,
            )
        }
        return null
    }

    /**
     * A hora de entrega/conclusão do pedido vale só se já passou e nada andou depois dela: em 14/12/2026 um pedido
     * "em separação no centro logístico" veio com ela preenchida e o app o deu como entregue.
     */
    internal fun jaFoi(hora: Long?, eventos: List<Evento>, agora: Long = System.currentTimeMillis()): Boolean =
        hora != null && hora <= agora && (eventos.isEmpty() || eventos[0].quando <= hora + 3_600_000L)

    /** Segundos desde 1970 → milissegundos (só datas de verdade). */
    private fun segundos(e: JsonElement?): Long? =
        (e as? JsonPrimitive)?.content?.toLongOrNull()?.takeIf { it > 1_000_000_000 }?.times(1000)

    private fun caminho(e: JsonElement?, vararg nomes: String): JsonElement? {
        var atual = e
        for (n in nomes) atual = (atual as? JsonObject)?.get(n) ?: return null
        return atual
    }

    /**
     * Abre a página e pega a resposta da API que a própria página chama assim que ela chega (como o PC, sem
     * esperar a página inteira). Se cair no login, a resposta nunca vem: desiste logo depois que a página carregar.
     */
    private suspend fun capturar(nav: Navegador, url: String, api: String, pedido: String? = null): String? =
        // Caiu no login ou na verificação anti-robô (/verify/captcha): a resposta nunca vem, desiste logo que a
        // página carregar (quem chamou explica qual dos dois foi).
        nav.abrirECapturar(url, 20_000, desistir = { nav.url?.path.orEmpty().let { it.contains("login", true) || it.contains("/verify/", true) } }) {
            // Sem esperar a página, uma resposta atrasada do pedido anterior não pode ser lida como a deste.
            it.contains(api, true) && (pedido == null || !it.contains("order_id=") || it.contains("order_id=$pedido"))
        }?.corpo
}
