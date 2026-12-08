package com.rastreio.app.data.conexoes

import android.net.Uri
import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.texto
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import java.net.URI
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Um envio de um pedido da Amazon (um pedido pode ter vários envios). */
data class EnvioAmazon(val codigo: String, val titulo: String, val status: String, val link: String?, val dataCompra: LocalDate?)

/** Histórico e previsão lidos da página "Rastrear pacote". */
data class RastreioAmazon(val eventos: List<Evento>, val status: String?, val previsao: String?, val transportadora: String?)

/**
 * Lê os pedidos da Amazon Brasil com o login guardado pelo navegador interno: página "Seus pedidos" e,
 * para cada envio, a página "Rastrear pacote". Só lê o que a página mostra (como o Amazon.cs do PC).
 */
object Amazon {
    const val TRANSPORTADORA = "Amazon"
    const val PAGINA_PEDIDOS = "https://www.amazon.com.br/gp/css/order-history"

    fun naPaginaDePedidos(u: Uri): Boolean =
        u.host.orEmpty().endsWith("amazon.com.br", true) &&
            (u.path.orEmpty().contains("order-history", true) || u.path.orEmpty().contains("your-orders", true))

    /** Entregue / Devolvido / Cancelado: não precisa mais consultar. */
    fun final(status: String): Boolean =
        Regex("^(Entregue|Devolvid|Reembolsad|Cancelad|Pedido cancelad)", RegexOption.IGNORE_CASE).containsMatchIn(status)

    /** Envios da primeira página de pedidos, ou null se o login expirou. */
    suspend fun lerEnvios(nav: Navegador): List<EnvioAmazon>? {
        if (!nav.navegar(PAGINA_PEDIDOS)) Navegador.naoRespondeu("A Amazon")
        val u = nav.url ?: return null
        if (u.path.orEmpty().contains("validateCaptcha", true)) {
            Navegador.verificacao("A Amazon pediu uma verificação — abra a Amazon em Lojas e faça a verificação.")
        }
        if (!naPaginaDePedidos(u)) return null
        val json = nav.js(SCRIPT_PEDIDOS) ?: "[]"
        val base = URI(u.toString())
        return (Json.parseToJsonElement(json) as? JsonArray).orEmpty().map { e ->
            val pedido = e.texto("pedido").orEmpty()
            val n = e.texto("n")?.toIntOrNull() ?: 0
            EnvioAmazon(
                if (n > 0) "AMZ $pedido (${n + 1})" else "AMZ $pedido",
                Datas.limpar(e.texto("titulo")),
                Datas.limpar(e.texto("status")),
                e.texto("link")?.takeIf { it.isNotEmpty() }?.let { base.resolve(it).toString() },
                Datas.data(e.texto("data")),
            )
        }
    }

    suspend fun rastrear(nav: Navegador, link: String): RastreioAmazon? {
        if (!nav.navegar(link)) return null
        delay(800)
        val json = nav.js(SCRIPT_RASTREIO)?.takeIf { it.isNotEmpty() } ?: return null
        return interpretarRastreio(Json.parseToJsonElement(json))
    }

    /** Eventos: cabeçalho de dia ("quinta-feira, 4 de dezembro") seguido de hora + mensagem + local. */
    internal fun interpretarRastreio(r: JsonElement, hoje: LocalDate = LocalDate.now()): RastreioAmazon {
        val eventos = mutableListOf<Evento>()
        var dia: LocalDate? = null
        (r as? kotlinx.serialization.json.JsonObject)?.get("eventos").let { it as? JsonArray }.orEmpty().forEach { e ->
            val texto = Datas.limpar(e.texto("v"))
            when (e.texto("t")) {
                "dia" -> dia = Datas.data(texto, hoje) ?: dia
                "ev" -> {
                    val d = dia
                    if (d != null && texto.isNotEmpty()) {
                        val hora = hora(Datas.limpar(e.texto("h")))
                        val local = Datas.limpar(e.texto("l"))
                        eventos += Evento(
                            Datas.millis(if (hora != null) d.atTime(hora) else d.atStartOfDay()),
                            if (local.isNotEmpty()) "$texto - $local" else texto,
                        )
                    }
                }
            }
        }
        return RastreioAmazon(
            eventos.sortedByDescending { it.quando },
            Datas.limpar(r.texto("status")).ifEmpty { null },
            Datas.limpar(r.texto("previsao")).ifEmpty { null },
            Datas.limpar(r.texto("transportadora")).ifEmpty { null },
        )
    }

    /** "10:12 AM" / "3:47 PM" (às vezes "14:32"; alguns eventos vêm sem hora). */
    private fun hora(texto: String): LocalTime? {
        val t = texto.replace(' ', ' ').replace(' ', ' ').uppercase(Locale.ROOT)
        for (p in listOf("h:mm a", "hh:mm a", "H:mm", "HH:mm")) {
            runCatching { LocalTime.parse(t, DateTimeFormatter.ofPattern(p, Locale.US)) }.getOrNull()?.let { return it }
        }
        return null
    }

    /** Lê os cartões de pedido da página "Seus pedidos" (um item por envio). */
    private val SCRIPT_PEDIDOS = """
        (() => {
          const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
          const cards = [...document.querySelectorAll('.order-card, .js-order-card, .a-box-group.order')];
          const out = [];
          for (const c of cards) {
            const t = txt(c);
            const pedido = (t.match(/\d{3}-\d{7}-\d{7}/) || [''])[0];
            if (!pedido) continue;
            const data = (t.match(/PEDIDO (?:REALIZADO|FEITO)\s*\n?\s*([^\n]+)/i) || ['', ''])[1];
            let envios = [...c.querySelectorAll('.delivery-box, .shipment')];
            if (envios.length === 0) envios = [c];
            envios.forEach((s, n) => {
              const status = txt(s.querySelector('.delivery-box__primary-text, .yohtmlc-shipment-status-primaryText, .js-shipment-info-container .a-text-bold'))
                || ((txt(s).match(/^(Entregue[^\n]*|Chegar[^\n]*|Chega[^\n]*|A caminho[^\n]*|Enviado[^\n]*|Pedido [^\n]*|Saiu para entrega[^\n]*|Devolvido[^\n]*|Reembolsado[^\n]*|Cancelado[^\n]*)$/im) || ['', ''])[1]);
              const titulos = [...s.querySelectorAll('.yohtmlc-product-title, .yohtmlc-item a.a-link-normal, a[href*="/dp/"], a[href*="/gp/product/"]')]
                .map(txt).filter(x => x.length > 3);
              const link = [...s.querySelectorAll('a[href]')].map(a => a.getAttribute('href'))
                .find(h => /progress-tracker|ship-track|track-package/i.test(h)) || '';
              out.push({ pedido, n, data, status, titulo: titulos.length > 1 ? titulos[0] + ' (+' + (titulos.length - 1) + ')' : (titulos[0] || ''), link });
            });
          }
          return JSON.stringify(out);
        })()
    """.trimIndent()

    /** Lê status, previsão, transportadora e eventos da página "Rastrear pacote". */
    private val SCRIPT_RASTREIO = """
        (() => {
          const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
          const status = txt(document.querySelector('#primaryStatus, .pt-status-main-status, .milestone-primaryMessage'));
          const previsao = txt(document.querySelector('#promiseMessage, .pt-promise-main-slot, #secondaryStatus'));
          const transportadora = txt(document.querySelector('#carrierRelatedInfo-container, .carrierRelatedInfo-mfn-providerTitle, .pt-delivery-card-trackingId'));
          const eventos = [];
          for (const e of document.querySelectorAll('.tracking-event-date-header, .tracking-event-message')) {
            if (e.classList.contains('tracking-event-date-header')) { eventos.push({ t: 'dia', v: txt(e.querySelector('.tracking-event-date') || e), h: '', l: '' }); continue; }
            const msg = txt(e);
            if (!msg) continue;
            let linha = e.parentElement;
            while (linha && !linha.querySelector('.tracking-event-time') && !linha.classList.contains('tracking-events-modal-inner')) linha = linha.parentElement;
            const local = txt(e.parentElement && e.parentElement.querySelector('.tracking-event-location'));
            eventos.push({ t: 'ev', v: msg, h: txt(linha && linha.querySelector('.tracking-event-time')), l: local });
          }
          return JSON.stringify({ status, previsao, transportadora, eventos });
        })()
    """.trimIndent()
}
