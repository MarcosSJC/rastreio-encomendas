package com.rastreio.app.modelo

import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.ui.comum.CodigoLido
import com.rastreio.app.ui.comum.Formatos
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class SituacaoTest {
    private fun p(ultimo: String?, finalizado: Boolean = false) =
        PacoteEntity(codigo = "X", transportadora = "Shopee", ultimoEvento = ultimo, finalizado = finalizado)

    private fun millis(d: LocalDate) = d.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun etapaDoCartao() {
        assertEquals(Etapa.ENTREGUE, p("Pedido entregue").etapa)
        assertEquals(Etapa.SAIU, p("Pedido saiu para entrega").etapa)
        assertEquals(Etapa.SAIU, p("Objeto saiu para entrega ao destinatário").etapa)
        assertEquals(Etapa.RETIRAR, p("Objeto aguardando retirada no endereço indicado").etapa)
        assertEquals(Etapa.TRANSITO, p("Objeto em transferência - por favor aguarde").etapa)
        assertEquals(Etapa.PREPARANDO, p("Faturado").etapa)
        assertEquals(Etapa.PREPARANDO, p("Em separação").etapa)
        assertEquals(Etapa.PROBLEMA, p("Cancelado pelo vendedor").etapa)
        assertEquals(Etapa.PROBLEMA, p("Devolvida ao remetente").etapa)
        assertEquals(Etapa.CONSULTANDO, p(null).etapa)
    }

    @Test
    fun nivelDeAvisos() {
        val imp = com.rastreio.app.data.NivelAvisos.IMPORTANTES
        assertTrue(imp.inclui(p("Pedido saiu para entrega")))
        assertTrue(imp.inclui(p("Pedido entregue")))
        assertTrue(imp.inclui(p("Devolvida ao remetente")))
        assertFalse(imp.inclui(p("Objeto em transferência - por favor aguarde")))
        assertFalse(imp.inclui(p("Faturado")))
        assertFalse(com.rastreio.app.data.NivelAvisos.ENTREGAS.inclui(p("Pedido saiu para entrega")))
        assertTrue(com.rastreio.app.data.NivelAvisos.TODAS.inclui(p("Faturado")))
    }

    @Test
    fun regrasDeEntregueEArquivar() {
        assertTrue(p("Pedido entregue").entregue)
        assertTrue(p("Entregue ao destinatário").entregue)
        assertTrue(p("qualquer", finalizado = true).entregue)
        assertFalse(p("Saiu para entrega").entregue)
        assertTrue(p("Faturado").podeArquivar)
        assertFalse(p("Em trânsito").podeArquivar)
        assertTrue(p("Cancelado pelo vendedor").cancelado)
        assertEquals("🚚", p("Em trânsito").icone)
        assertEquals("Consultando…", p(null).textoStatus)
    }

    @Test
    fun previsaoETempo() {
        val ini = LocalDate.of(2026, 12, 10)
        val base = p("Em trânsito").copy(previsaoInicio = millis(ini), previsaoFim = millis(ini.plusDays(3)))
        assertEquals("10 a 13/12/2026", Formatos.previsao(base))
        assertEquals("amanhã", Formatos.previsao(p("x").copy(previsao = "Chegará amanhã")))
        val compra = p("Pedido entregue").copy(
            dataCompra = millis(LocalDate.of(2026, 12, 1)),
            ultimoEventoEm = millis(LocalDate.of(2026, 12, 6)),
        )
        assertEquals("5 dias", Formatos.diasPassados(compra))
        assertEquals("", Formatos.previsao(compra))
    }

    @Test
    fun codigoLidoDaEtiqueta() {
        assertEquals("QB987654321BR", CodigoLido.extrair("12345|qb987654321br|800"))
        assertEquals("BR123456789012A", CodigoLido.extrair("br123456789012a"))
    }
}
