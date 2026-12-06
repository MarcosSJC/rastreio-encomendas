package com.rastreio.app.data.fontes

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

/** Consulta o rastreio da SPX (Shopee Xpress) Brasil pelo site público spx.com.br. */
object Shopee {
    suspend fun consultar(codigo: String): List<Evento> {
        val url = "https://spx.com.br/shipment/order/open/order/get_order_info".toHttpUrl().newBuilder()
            .addQueryParameter("spx_tn", codigo)
            .addQueryParameter("language_code", "pt")
            .build()
        val raiz = Http.jsonDe(Request.Builder().url(url).header("User-Agent", Http.NAVEGADOR).build())
        val registros = raiz.obj("data").obj("sls_tracking_info").lista("records")
            ?: throw ConsultaException("Código não encontrado na Shopee.")
        val eventos = interpretar(registros)
        if (eventos.isEmpty()) throw ConsultaException("Código não encontrado na Shopee.")
        return eventos
    }

    internal fun interpretar(registros: List<kotlinx.serialization.json.JsonElement>): List<Evento> {
        val eventos = mutableListOf<Evento>()
        for (r in registros) {
            // A SPX manda também eventos internos (em inglês ou repetidos); mostramos só os que ela exibe ao comprador.
            val flag = r.inteiro("display_flag") ?: 1
            val flag2 = r.inteiro("display_flag_v2") ?: 0
            if (flag != 1L && flag2 != 9L) continue
            val texto = limpar(r.texto("buyer_description") ?: r.texto("description") ?: "")
            val quando = (r.inteiro("actual_time") ?: continue) * 1000
            if (eventos.isNotEmpty() && eventos.last().descricao == texto) continue // repetido
            eventos += Evento(quando, texto)
        }
        return eventos // mais recente primeiro
    }

    private fun limpar(s: String): String =
        s.trim().replace("centro de :", "centro de").replace("logístico:", "logístico: ")
            .replace(Regex(" {2,}"), " ")
}
