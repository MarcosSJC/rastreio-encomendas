package com.rastreio.app.data.conexoes

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs

/** Datas escritas por extenso nas páginas das lojas ("5 de dezembro", "Chegará amanhã"…), como no PC. */
object Datas {
    val MESES = listOf(
        "janeiro", "fevereiro", "março", "abril", "maio", "junho",
        "julho", "agosto", "setembro", "outubro", "novembro", "dezembro",
    )
    private val MESES_RE = MESES.joinToString("|")

    /** Domingo = 0, como o DayOfWeek do .NET. */
    private val DIAS_DA_SEMANA = listOf("domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado")

    private val ptBR = Locale.forLanguageTag("pt-BR")

    fun limpar(s: String?): String = (s ?: "").replace(Regex("\\s+"), " ").trim()

    fun millis(d: LocalDate): Long = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    fun millis(d: LocalDateTime): Long = d.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** "3 de dezembro de 2026", "quinta-feira, 4 de dezembro", "hoje", "ontem" (Amazon). */
    fun data(texto: String?, hoje: LocalDate = LocalDate.now()): LocalDate? {
        if (texto.isNullOrBlank()) return null
        val t = texto.lowercase(ptBR)
        if ("hoje" in t) return hoje
        if ("ontem" in t) return hoje.minusDays(1)
        val m = Regex("\\b(\\d{1,2})(?: de)? ($MESES_RE)(?: de (\\d{4}))?").find(t) ?: return null
        val dia = m.groupValues[1].toInt()
        val mes = MESES.indexOf(m.groupValues[2]) + 1
        val temAno = m.groupValues[3].isNotEmpty()
        val ano = if (temAno) m.groupValues[3].toInt() else hoje.year
        val d = runCatching { LocalDate.of(ano, mes, dia) }.getOrNull() ?: return null
        return if (!temAno && d.isAfter(hoje.plusDays(60))) d.minusYears(1) else d
    }

    /**
     * Previsão em datas: "Chegará hoje", "amanhã", "na sexta-feira", "dia 9 de dezembro",
     * "entre 8 e 9 de dezembro", "entre 30 de dezembro e 2 de janeiro" (Mercado Livre, Amazon).
     */
    fun previsao(texto: String?, hoje: LocalDate = LocalDate.now()): Pair<LocalDate?, LocalDate?> {
        if (texto.isNullOrBlank()) return null to null
        val t = texto.lowercase(ptBR)

        Regex("\\b(\\d{1,2})(?: de ($MESES_RE))? (?:e|a) (\\d{1,2}) de ($MESES_RE)").find(t)?.let { m ->
            val fim = diaMes(m.groupValues[3].toInt(), m.groupValues[4], hoje)
            var inicio = diaMes(m.groupValues[1].toInt(), m.groupValues[2].ifEmpty { m.groupValues[4] }, hoje)
            if (inicio != null && fim != null && inicio.isAfter(fim)) {
                val antes = inicio.minusYears(1)
                if (!antes.isBefore(hoje.minusDays(7))) inicio = antes
            }
            return inicio to fim
        }
        Regex("\\b(\\d{1,2}) de ($MESES_RE)").find(t)?.let { m ->
            diaMes(m.groupValues[1].toInt(), m.groupValues[2], hoje)?.let { return it to it }
        }
        if ("hoje" in t) return hoje to hoje
        if ("amanhã" in t) return hoje.plusDays(1) to hoje.plusDays(1)
        val hojeIdx = hoje.dayOfWeek.value % 7 // domingo = 0
        for (d in 0..6) {
            if (Regex("\\b${DIAS_DA_SEMANA[d]}\\b").containsMatchIn(t)) {
                val dias = (d - hojeIdx + 7) % 7
                val data = hoje.plusDays(if (dias == 0) 7L else dias.toLong())
                return data to data
            }
        }
        return null to null
    }

    /** Dia/mês sem ano: o ano que deixa a data mais perto de hoje (previsões são sempre próximas). */
    private fun diaMes(dia: Int, mes: String, hoje: LocalDate): LocalDate? {
        val n = MESES.indexOf(mes.lowercase(ptBR)) + 1
        if (n < 1) return null
        return listOf(hoje.year - 1, hoje.year, hoje.year + 1)
            .mapNotNull { ano -> runCatching { LocalDate.of(ano, n, dia) }.getOrNull() }
            .minByOrNull { abs(ChronoUnit.DAYS.between(hoje, it)) }
    }

    /**
     * Data da compra no texto da página do pedido do Mercado Livre: a primeira data ("5 de dezembro")
     * depois de "Detalhe da compra".
     */
    fun dataCompraMl(texto: String?, hoje: LocalDate = LocalDate.now()): LocalDate? {
        if (texto.isNullOrEmpty()) return null
        val inicio = texto.indexOf("Detalhe da compra", ignoreCase = true).coerceAtLeast(0)
        val m = Regex("\\b(\\d{1,2}) de ($MESES_RE)(?: de (\\d{4}))?", RegexOption.IGNORE_CASE)
            .find(texto.substring(inicio)) ?: return null
        val dia = m.groupValues[1].toInt()
        val mes = MESES.indexOf(m.groupValues[2].lowercase(ptBR)) + 1
        val temAno = m.groupValues[3].isNotEmpty()
        val d = runCatching { LocalDate.of(if (temAno) m.groupValues[3].toInt() else hoje.year, mes, dia) }.getOrNull()
            ?: return null
        return if (!temAno && d.isAfter(hoje)) d.minusYears(1) else d // "28 de dezembro" visto em janeiro
    }

    /** "05/12/2026 10:31:37", "05/12/2026 10:31", "05/12/2026" (Ultrafarma, CPRO). */
    fun dataHora(texto: String?): LocalDateTime? {
        val t = limpar(texto)
        if (t.isEmpty()) return null
        for (p in listOf("dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm")) {
            runCatching { LocalDateTime.parse(t, DateTimeFormatter.ofPattern(p)) }.getOrNull()?.let { return it }
        }
        return runCatching { LocalDate.parse(t, DateTimeFormatter.ofPattern("dd/MM/yyyy")).atStartOfDay() }.getOrNull()
    }
}
