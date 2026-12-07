package com.rastreio.app.modelo

import androidx.compose.ui.graphics.Color

/** Lojas e transportadoras, com o selo (cores da marca e sigla) usado na lista. */
object Lojas {
    const val CORREIOS = "Correios"
    const val SHOPEE = "Shopee"
    const val SAMSUNG = "Samsung"

    data class Selo(val fundo: Color, val texto: Color, val sigla: String)

    private val selos = mapOf(
        SHOPEE to Selo(Color(0xFFEE4D2D), Color.White, "S"),
        "Mercado Livre" to Selo(Color(0xFFFFE600), Color(0xFF2D3277), "ML"),
        "Rastreaê" to Selo(Color(0xFFF26522), Color.White, "R"),
        SAMSUNG to Selo(Color(0xFF1428A0), Color.White, "S"),
        CORREIOS to Selo(Color(0xFFFFD400), Color(0xFF004B8D), "C"),
        "AliExpress" to Selo(Color(0xFFE62E04), Color.White, "A"),
        "Amazon" to Selo(Color(0xFF232F3E), Color(0xFFFF9900), "a"),
        "Ultrafarma" to Selo(Color(0xFF004B9B), Color(0xFFFFD100), "U"),
        "Azul Cargo" to Selo(Color(0xFF0B3C8C), Color.White, "AZ"),
    )

    /** Site de cada loja, de onde vem o ícone dela (ver Icones). */
    val sites = mapOf(
        SHOPEE to "shopee.com.br",
        "Mercado Livre" to "mercadolivre.com.br",
        "Rastreaê" to "rastreae.com.br",
        SAMSUNG to "samsung.com",
        CORREIOS to "correios.com.br",
        "AliExpress" to "aliexpress.com",
        "Amazon" to "amazon.com.br",
        "Ultrafarma" to "ultrafarma.com.br",
        "Azul Cargo" to "app.azullogistica.com.br",
    )

    /** Nome da loja como está em [sites] (ou null se não tem site conhecido). */
    fun chave(loja: String): String? = sites.keys.firstOrNull { it.equals(loja, ignoreCase = true) }

    fun selo(loja: String): Selo = selos.entries.firstOrNull { it.key.equals(loja, ignoreCase = true) }?.value
        ?: Selo(Color(0xFF6200EE), Color.White, loja.take(1).uppercase().ifEmpty { "?" })
}
