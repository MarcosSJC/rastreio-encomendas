package com.rastreio.app.modelo

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Um horário em que a portaria entrega encomendas (o LembreteRetirada do PC): [hora] "HH:mm" e os [dias] da
 * semana, 0 = domingo … 6 = sábado (mesma numeração do PC).
 */
@Serializable
data class LembreteRetirada(val hora: String, val dias: List<Int>) {
    val horario: LocalTime? get() = runCatching { LocalTime.parse(hora) }.getOrNull()
}

object Lembretes {
    /** Nomes na ordem da tela (segunda primeiro). */
    val NOMES = listOf("Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom")

    /** Coluna da tela → número guardado (0 = domingo). */
    val DIA_DA_COLUNA = listOf(1, 2, 3, 4, 5, 6, 0)

    /** Número guardado de uma data (0 = domingo … 6 = sábado). */
    fun dia(d: LocalDate): Int = d.dayOfWeek.value % 7

    /** "Seg a Sáb", "todos os dias", "Dom" ou "Seg, Qua, Sex" (como no PC). */
    fun textoDias(dias: Collection<Int>): String {
        val cols = NOMES.indices.filter { DIA_DA_COLUNA[it] in dias }
        if (cols.size == NOMES.size) return "todos os dias"
        if (cols.size > 2 && cols.last() - cols.first() == cols.size - 1) return "${NOMES[cols.first()]} a ${NOMES[cols.last()]}"
        return cols.joinToString(", ") { NOMES[it] }
    }

    /** Inclui um horário; se a hora já existe, junta os dias nela em vez de duplicar. */
    fun incluir(lista: List<LembreteRetirada>, hora: String, dias: Collection<Int>): List<LembreteRetirada> {
        val existente = lista.firstOrNull { it.hora == hora }
            ?: return lista + LembreteRetirada(hora, dias.distinct().sorted())
        return lista.map { if (it === existente) it.copy(dias = (it.dias + dias).distinct().sorted()) else it }
    }

    /** O próximo horário salvo depois de [agora] (no dia da semana certo), ou null se não há nenhum. */
    fun proximo(lista: List<LembreteRetirada>, agora: LocalDateTime): LocalDateTime? {
        for (d in 0L..7L) {
            val data = agora.toLocalDate().plusDays(d)
            val hoje = dia(data)
            lista.filter { hoje in it.dias }.mapNotNull { it.horario }.sorted()
                .map { data.atTime(it) }
                .firstOrNull { it.isAfter(agora) }
                ?.let { return it }
        }
        return null
    }

    /** O horário de hoje que acabou de passar (até 30 min atrás, como no PC), para o alarme conferir. */
    fun vencido(lista: List<LembreteRetirada>, agora: LocalDateTime): LocalDateTime? {
        val hoje = dia(agora.toLocalDate())
        return lista.filter { hoje in it.dias }.mapNotNull { it.horario }
            .map { agora.toLocalDate().atTime(it) }
            .filter { !it.isAfter(agora) && it.isAfter(agora.minusMinutes(30)) }
            .maxOrNull()
    }

    const val TITULO = "⏰ Hora de retirar na portaria"

    /** Texto do aviso; null quando não deve avisar (só com encomenda e nada esperando). */
    fun textoAviso(esperando: List<String>, soComEncomenda: Boolean, hora: LocalTime): String? = when {
        esperando.isEmpty() && soComEncomenda -> null
        esperando.isEmpty() -> "A portaria está entregando agora (%02d:%02d).".format(hora.hour, hora.minute)
        esperando.size == 1 -> "Para retirar: ${esperando[0]}"
        else -> "${esperando.size} encomendas para retirar: " + esperando.joinToString(" · ")
    }
}
