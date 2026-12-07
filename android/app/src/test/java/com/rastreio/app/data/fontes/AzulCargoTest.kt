package com.rastreio.app.data.fontes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AzulCargoTest {
    private val pedido = """
        <div>AWB: 577-12345678</div>
        <table>
          <tr><th>C&#243;digo</th><th>Descri&#231;&#227;o</th></tr>
          <tr><td>BKD</td><td>Booked</td><td>04/12/2026</td><td>VCPSG</td><td>Cajamar</td><td>SP</td></tr>
          <tr><td>142</td><td>Embarque no ve&#237;culo para transfer&#234;ncia</td><td>07/12/2026</td><td>GRU</td><td>Guarulhos</td><td>SP</td></tr>
          <tr><td>137</td><td>Chegada do voo</td><td>07/12/2026</td><td>JAC02</td><td>Jacarei</td><td>SP</td></tr>
        </table>"""

    private val smartKargo = """
        <input type="hidden" name="__VIEWSTATE" id="__VIEWSTATE" value="abc&amp;123" />
        <input type="hidden" name="__EVENTTARGET" value="" />
        <table id="GridViewAwbTracking">
          <tr class="newstyle-tr"><td>GRU</td><td>Departed</td><td>1</td><td>0.48 Kgs</td><td>AD3228T</td><td>07/12/2026 07:00</td><td>GRU</td><td>JAC02</td><td>BULK</td></tr>
          <tr class="newstyle-tr"><td>JAC02</td><td>Arrived</td><td>1</td><td>0.48 Kgs</td><td>AD3228T</td><td>07/12/2026 08:30</td><td>GRU</td><td>JAC02</td><td>x</td></tr>
          <tr class="newstyle-tr"><td>VCP</td><td>Departed</td><td>1</td><td>1 Kgs</td><td>AD4512</td><td>06/12/2026 22:10</td><td>VCP</td><td>GRU</td><td>x</td></tr>
        </table>"""

    @Test fun numeroSoDeDigitos() {
        assertTrue(AzulCargo.podeSer("7377402034"))
        assertFalse(AzulCargo.podeSer("12345"))
        assertFalse(AzulCargo.podeSer("BR263819274402Q"))
    }

    @Test fun eventosDoPedidoSemHora() {
        val (awb, eventos, cidades) = AzulCargo.lerPedido(pedido)
        assertEquals("577-12345678", awb)
        assertEquals(
            listOf(
                "Reserva feita (Booked) - Cajamar SP",
                "Embarque no veículo para transferência - Guarulhos SP",
                "Chegada do voo - Jacarei SP",
            ),
            eventos.map { it.descricao },
        )
        assertTrue(eventos.all { it.semHora })
        // Mesmo dia: a ordem da página se mantém (a mais de baixo é a mais nova).
        assertTrue(eventos[2].quando > eventos[1].quando)
        assertEquals("Jacarei SP", cidades["JAC02"])
    }

    @Test fun pedidoQueNaoExiste() {
        val e = runCatching { AzulCargo.lerPedido("<p>Nenhum resultado encontrado</p>") }.exceptionOrNull()
        assertEquals("Pedido não encontrado na Azul Cargo.", e?.message)
    }

    @Test fun horariosDoTransporte() {
        assertEquals(listOf("__VIEWSTATE" to "abc&123", "__EVENTTARGET" to ""), AzulCargo.camposEscondidos(smartKargo))
        val (_, _, cidades) = AzulCargo.lerPedido(pedido)
        val t = AzulCargo.lerTransportes(smartKargo, cidades)
        assertEquals(
            listOf(
                "Saiu de Guarulhos SP (caminhão AD3228T, horário programado)",
                "Chegou em Jacarei SP (caminhão AD3228T, horário programado)",
                "Saiu de VCP (voo AD4512, horário programado)",
            ),
            t.map { it.descricao },
        )
        assertTrue(t.none { it.semHora })
    }

    @Test fun entregue() {
        assertTrue(AzulCargo.entregue("Entregue - Jacarei SP"))
        assertTrue(AzulCargo.entregue("Delivered"))
        assertFalse(AzulCargo.entregue("Saida Do Veiculo - Guarulhos SP"))
        assertNull(null)
    }
}
