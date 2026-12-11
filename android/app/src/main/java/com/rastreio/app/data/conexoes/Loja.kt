package com.rastreio.app.data.conexoes

import android.net.Uri

/**
 * As contas que dá para conectar (os botões "Conectar" do PC): página que abre na tela de login e como
 * saber que o login deu certo (a página de pedidos abriu, em vez da tela de login).
 */
enum class Loja(
    val nome: String,
    val grupo: String,
    val pagina: String,
    /**
     * O login é detectado pela lista de pedidos que a página recebe, não pelo endereço: a Shopee mostra
     * "Minhas compras" por um instante antes de mandar para o login; o Rastreaê não muda de endereço.
     */
    val porResposta: Boolean = false,
) {
    SHOPEE("Shopee", "Marketplaces", ShopeeConta.PAGINA_COMPRAS, porResposta = true),
    AMAZON("Amazon", "Marketplaces", Amazon.PAGINA_PEDIDOS),
    MERCADO_LIVRE("Mercado Livre", "Marketplaces", MercadoLivre.PAGINA_COMPRAS),
    SAMSUNG("Samsung", "Marketplaces", SamsungConta.PAGINA_LOGIN),
    ULTRAFARMA("Ultrafarma", "Farmácias", Ultrafarma.PAGINA_PEDIDOS),
    RASTREAE("Rastreaê", "Transportadoras", Rastreae.PAGINA_ENCOMENDAS, porResposta = true),
    PORTARIA("Portaria (CPRO)", "Condomínio", Cpro.PAGINA),
    ;

    /** Logado = a página recebeu a lista de pedidos da conta. */
    fun logado(r: Resposta): Boolean = r.status == 200 && when (this) {
        SHOPEE -> ShopeeConta.ehListaDePedidos(r.url) && r.corpo.contains("order_or_checkout_data")
        RASTREAE -> Rastreae.ehListaDeEncomendas(r.url)
        else -> false
    }

    /** Logado = abriu a página de pedidos (e não a tela de login). */
    fun logado(u: Uri): Boolean {
        val host = u.host ?: return false
        val caminho = u.path ?: ""
        return when (this) {
            SHOPEE -> false
            AMAZON -> Amazon.naPaginaDePedidos(u)
            MERCADO_LIVRE -> host.startsWith("myaccount.mercadolivre", true) && caminho.contains("my_purchases", true)
            SAMSUNG -> host.equals("shop.samsung.com", true) && caminho.startsWith("/br/account", true)
            ULTRAFARMA -> host.endsWith("ultrafarma.com.br", true) && caminho.startsWith("/central-do-cliente", true)
            RASTREAE -> false
            PORTARIA -> host.endsWith("cpro.com.br", true) && caminho.contains("relatorio-encomendas", true)
        }
    }

    /** Recado antes de conectar (o Google bloqueia o login com conta Google dentro de apps). */
    val aviso: String?
        get() = when (this) {
            RASTREAE -> "Use e-mail e senha — o login com Google não funciona dentro de apps."
            else -> null
        }

    /** Sites onde fica o login da loja (para sair da conta ao desconectar). */
    val sites: List<String>
        get() = when (this) {
            SHOPEE -> listOf("https://shopee.com.br")
            AMAZON -> listOf("https://www.amazon.com.br")
            MERCADO_LIVRE -> listOf("https://www.mercadolivre.com.br", "https://myaccount.mercadolivre.com.br")
            SAMSUNG -> listOf("https://shop.samsung.com", "https://account.samsung.com")
            ULTRAFARMA -> listOf("https://www.ultrafarma.com.br")
            RASTREAE -> listOf("https://rastreae.com.br")
            PORTARIA -> listOf("https://acessar.cpro.com.br")
        }

    /** Domínio principal ("www.amazon.com.br" → "amazon.com.br"): o login pode ser em outro subdomínio. */
    val dominio: String
        get() = Uri.parse(pagina).host.orEmpty().let {
            if (it.startsWith("www.") || it.startsWith("acessar.")) it.substringAfter('.') else it
        }
}
