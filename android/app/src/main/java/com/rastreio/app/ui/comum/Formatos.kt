package com.rastreio.app.ui.comum

import com.rastreio.app.data.Ordem
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.cancelado
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.nome
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

object Formatos {
    private val zona: ZoneId get() = ZoneId.systemDefault()
    private val dataHora = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")
    private val curto = DateTimeFormatter.ofPattern("dd/MM HH:mm")
    private val data = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val diaMes = DateTimeFormatter.ofPattern("dd/MM")
    private val dia = DateTimeFormatter.ofPattern("dd")
    private val hora = DateTimeFormatter.ofPattern("HH:mm")

    private fun dia(millis: Long): LocalDate = Instant.ofEpochMilli(millis).atZone(zona).toLocalDate()

    fun dataHora(millis: Long): String = dataHora.format(Instant.ofEpochMilli(millis).atZone(zona))
    fun curto(millis: Long): String = curto.format(Instant.ofEpochMilli(millis).atZone(zona))
    fun data(millis: Long): String = data.format(dia(millis))
    fun hora(millis: Long): String = hora.format(Instant.ofEpochMilli(millis).atZone(zona))

    /** Texto da "Previsão de entrega" (igual ao TextoPrevisao do PC). */
    fun previsao(p: PacoteEntity): String {
        if (p.entregue) return ""
        val ini = p.previsaoInicio
        if (ini != null) {
            val i = dia(ini)
            val f = p.previsaoFim?.let(::dia)
            return if (f != null && f != i) {
                if (i.month == f.month && i.year == f.year) "${dia.format(i)} a ${data.format(f)}" else "${diaMes.format(i)} a ${data.format(f)}"
            } else {
                data.format(i)
            }
        }
        val t = p.previsao?.trim().orEmpty()
        return if (t.startsWith("Chegará ", ignoreCase = true)) t.substring(8) else t
    }

    /** Dias da compra até a entrega (ou até hoje). */
    fun diasPassados(p: PacoteEntity): String {
        val n = dias(p) ?: return ""
        return when {
            n <= 0 -> "hoje"
            n == 1L -> "1 dia"
            else -> "$n dias"
        }
    }

    private fun dias(p: PacoteEntity): Long? {
        val compra = p.dataCompra ?: return null
        if (p.cancelado) return null
        val fim = if (p.entregue && p.ultimoEventoEm != null) dia(p.ultimoEventoEm) else LocalDate.now(zona)
        return ChronoUnit.DAYS.between(dia(compra), fim)
    }

    /** Valor para ordenar a lista pela "coluna" escolhida. */
    fun comparador(ordem: Ordem): Comparator<PacoteEntity> = when (ordem) {
        Ordem.ATUALIZACAO -> compareBy { it.ultimoEventoEm ?: Long.MIN_VALUE }
        Ordem.COMPRA -> compareBy { it.dataCompra ?: Long.MIN_VALUE }
        Ordem.PREVISAO -> compareBy { if (it.entregue) Long.MAX_VALUE else it.previsaoInicio ?: Long.MAX_VALUE }
        Ordem.TEMPO -> compareBy { dias(it) ?: -1 }
        Ordem.APELIDO -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.nome }
        Ordem.LOJA -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.transportadora }
    }
}

/** Código de rastreio dentro do que a câmera leu (Correios, Shopee) ou o texto todo. */
object CodigoLido {
    private val CORREIOS = Regex("[A-Z]{2}\\d{9}[A-Z]{2}")
    private val SHOPEE = Regex("BR\\d{12,14}[A-Z]?")

    fun extrair(lido: String): String {
        val t = lido.trim()
        if (t.startsWith("http", ignoreCase = true)) return t
        val u = t.uppercase()
        return CORREIOS.find(u)?.value ?: SHOPEE.find(u)?.value ?: u.filter { it.isLetterOrDigit() }
    }
}
