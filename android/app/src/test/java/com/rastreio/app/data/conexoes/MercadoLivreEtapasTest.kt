package com.rastreio.app.data.conexoes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import com.rastreio.app.data.fontes.Evento
import org.junit.Test
import java.time.OffsetDateTime

class MercadoLivreEtapasTest {
    private val html = """
        <script>window.x={"shipment":{"id":1},"story":[
          {"message":"Em preparação","submilestones":[{"date":"2026-12-04T23:25:00.000-03:00","message":"O vendedor está preparando seu pacote."}]},
          {"message":"A caminho","submilestones":[
            {"date":"2026-12-05T12:21:00.000-03:00","message":"O vendedor enviou seu pacote"},
            {"date":"2026-12-08T02:27:00.000-03:00","message":"Saiu do centro de distribuição de Cumbica   e está em trânsito."},
            {"date":"sem data","message":"ignorada"}]},
          {"message":"Entregue","submilestones":[]}
        ],"outro":{"a":"]"}}</script>"""

    @Test fun etapasComDataEHoraReais() {
        val e = MercadoLivre.lerEtapas(html)
        assertEquals(
            listOf(
                "A caminho — Saiu do centro de distribuição de Cumbica e está em trânsito",
                "A caminho — O vendedor enviou seu pacote",
                "Em preparação — O vendedor está preparando seu pacote",
            ),
            e.map { it.descricao },
        )
        assertEquals(OffsetDateTime.parse("2026-12-08T02:27:00-03:00").toInstant().toEpochMilli(), e[0].quando)
        assertTrue(e.none { it.semHora })
    }

    @Test fun paginaSemEtapas() {
        assertEquals(emptyList<Any>(), MercadoLivre.lerEtapas("<html>nada</html>"))
    }

    @Test fun statusDaListaFicaNoHistoricoMesmoComEtapaMaisNova() {
        val reagendado = Evento(2_000, "Reagendado — Chegará hoje")
        val antes = listOf(reagendado, Evento(1_000, "A caminho — Saiu"))
        val etapas = listOf(Evento(3_000, "A caminho — Chegou"), Evento(1_000, "A caminho — Saiu"))
        val r = MercadoLivre.juntarEtapas(etapas, antes)
        assertEquals(listOf("A caminho — Chegou", "Reagendado — Chegará hoje", "A caminho — Saiu"), r.map { it.descricao })
        assertEquals(2_000L, r[1].quando) // a hora não muda: não vira novidade de novo
        assertEquals(r, MercadoLivre.juntarEtapas(etapas, r)) // a próxima atualização não muda nada
    }

    @Test fun entregadorSaiu() {
        assertTrue(MercadoLivre.saiuParaEntrega("""{"shipment_status":"shipped","shipment_substatus":"out_for_delivery"}"""))
        assertTrue(MercadoLivre.saiuParaEntrega("""x={'a':"{\"shipment_substatus\": \"out_for_delivery\"}"}"""))
        assertEquals(false, MercadoLivre.saiuParaEntrega("""{"shipment_substatus":"in_hub"}"""))
        assertEquals(false, MercadoLivre.saiuParaEntrega(null))
    }
}
