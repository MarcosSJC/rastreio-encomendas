package com.rastreio.app.modelo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime
import java.time.LocalTime

class LembretesTest {
    private val segASab = listOf(1, 2, 3, 4, 5, 6)

    // 07/12/2026 é uma segunda-feira.
    private fun t(d: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, d, h, m)

    @Test fun textoDosDias() {
        assertEquals("Seg a Sáb", Lembretes.textoDias(segASab))
        assertEquals("todos os dias", Lembretes.textoDias(listOf(0, 1, 2, 3, 4, 5, 6)))
        assertEquals("Dom", Lembretes.textoDias(listOf(0)))
        assertEquals("Seg, Qua, Sex", Lembretes.textoDias(listOf(5, 1, 3)))
        assertEquals("Sáb, Dom", Lembretes.textoDias(listOf(6, 0)))
    }

    @Test fun mesmaHoraJuntaOsDias() {
        var l = Lembretes.incluir(emptyList(), "08:00", listOf(1, 2))
        l = Lembretes.incluir(l, "08:00", listOf(2, 0))
        l = Lembretes.incluir(l, "10:00", listOf(0))
        assertEquals(listOf(LembreteRetirada("08:00", listOf(0, 1, 2)), LembreteRetirada("10:00", listOf(0))), l)
    }

    @Test fun proximoHorario() {
        val l = listOf(LembreteRetirada("08:00", segASab), LembreteRetirada("15:00", segASab), LembreteRetirada("10:00", listOf(0)))
        assertEquals(t(7, 8), Lembretes.proximo(l, t(7, 7, 59)))
        assertEquals(t(7, 15), Lembretes.proximo(l, t(7, 8))) // na hora exata já vale o seguinte
        assertEquals(t(13, 10), Lembretes.proximo(l, t(12, 16))) // sábado à tarde → domingo 10h
        assertNull(Lembretes.proximo(emptyList(), t(7, 8)))
    }

    @Test fun horarioVencidoSoNaMeiaHora() {
        val l = listOf(LembreteRetirada("08:00", segASab))
        assertEquals(t(7, 8), Lembretes.vencido(l, t(7, 8, 0)))
        assertEquals(t(7, 8), Lembretes.vencido(l, t(7, 8, 20)))
        assertNull(Lembretes.vencido(l, t(7, 8, 31)))
        assertNull(Lembretes.vencido(l, t(13, 8, 1))) // domingo não está marcado
    }

    @Test fun textoDoAviso() {
        val h = LocalTime.of(15, 0)
        assertNull(Lembretes.textoAviso(emptyList(), true, h))
        assertEquals("A portaria está entregando agora (15:00).", Lembretes.textoAviso(emptyList(), false, h))
        assertEquals("Para retirar: Caixa Amazon", Lembretes.textoAviso(listOf("Caixa Amazon"), true, h))
        assertEquals("2 encomendas para retirar: A · B", Lembretes.textoAviso(listOf("A", "B"), true, h))
    }
}
