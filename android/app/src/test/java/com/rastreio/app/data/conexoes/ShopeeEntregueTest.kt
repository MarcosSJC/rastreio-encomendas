package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.Evento
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopeeEntregueTest {
    private val agora = 1_000_000_000_000L
    private val h = 3_600_000L

    @Test fun horaNoFuturoNaoEhEntrega() =
        assertFalse(ShopeeConta.jaFoi(agora + 48 * h, listOf(Evento(agora - 10 * h, "Em separação")), agora))

    @Test fun pacoteAndouDepoisDaHoraNaoEhEntrega() =
        assertFalse(ShopeeConta.jaFoi(agora - 20 * h, listOf(Evento(agora - 10 * h, "Em separação")), agora))

    @Test fun entregueDeVerdade() =
        assertTrue(ShopeeConta.jaFoi(agora - 10 * h, listOf(Evento(agora - 10 * h - 60_000, "Pedido entregue")), agora))

    @Test fun semHoraNaoEhEntrega() = assertFalse(ShopeeConta.jaFoi(null, emptyList(), agora))
}
