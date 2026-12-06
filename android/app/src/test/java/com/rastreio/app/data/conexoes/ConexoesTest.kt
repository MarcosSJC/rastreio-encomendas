package com.rastreio.app.data.conexoes

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

/** Leitura das páginas das lojas com exemplos do formato que elas mostram (sem abrir o site). */
class ConexoesTest {
    private val hoje = LocalDate.of(2026, 12, 6) // domingo

    @Test
    fun previsaoPorExtenso() {
        assertEquals(hoje to hoje, Datas.previsao("Chegará hoje", hoje))
        assertEquals(hoje.plusDays(1) to hoje.plusDays(1), Datas.previsao("Chegará amanhã", hoje))
        val sexta = LocalDate.of(2026, 12, 11)
        assertEquals(sexta to sexta, Datas.previsao("Chegará na sexta-feira", hoje))
        assertEquals(LocalDate.of(2026, 12, 8) to LocalDate.of(2026, 12, 9), Datas.previsao("Chegará entre 8 e 9 de dezembro", hoje))
        assertEquals(
            LocalDate.of(2026, 12, 30) to LocalDate.of(2027, 1, 2),
            Datas.previsao("Chegará entre 30 de dezembro e 2 de janeiro", hoje),
        )
        assertEquals(null to null, Datas.previsao("Em preparação", hoje))
    }

    @Test
    fun dataDaAmazonEDoMercadoLivre() {
        assertEquals(LocalDate.of(2026, 12, 3), Datas.data("3 de dezembro de 2026", hoje))
        assertEquals(LocalDate.of(2026, 12, 4), Datas.data("quinta-feira, 4 de dezembro", hoje))
        assertEquals(hoje.minusDays(1), Datas.data("ontem", hoje))
        assertEquals(
            LocalDate.of(2025, 12, 28),
            Datas.dataCompraMl("Detalhe da compra\nCompra feita em 28 de dezembro", LocalDate.of(2026, 1, 3)),
        )
        assertEquals(LocalDateTime.of(2026, 12, 5, 10, 31, 37), Datas.dataHora("05/12/2026 10:31:37"))
    }

    @Test
    fun comprasDoMercadoLivreDentroDoScript() {
        val ctx = """
            {"uiType":"page","children":[
              {"uiType":"list","id":"in-progress-list","children":[
                {"uiType":"list-item","id":"x1","data":{"srLabel":"Fone Bluetooth, A caminho"},
                 "children":[{"id":"list-item-pill-1","data":{"text":"A caminho"}},
                             {"id":"paragraph-1","data":{"text":"Chegará amanhã"}},
                             {"action":{"redirectUrl":"https://myaccount.mercadolivre.com.br/my_purchases/123/status"}},
                             {"pack_id":"2000001"}]}]},
              {"uiType":"list","id":"past-list","children":[
                {"uiType":"list-item","data":{"srLabel":"Antiga, Entregue"}}]}]}
        """.trimIndent()
        val compras = MercadoLivre.extrair("""window._n={};_n.ctx.r=$ctx;_n.outra={"a":"}"};""")
        assertEquals(1, compras.size)
        val c = compras[0]
        assertEquals("2000001", c.id)
        assertEquals("Fone Bluetooth", c.titulo)
        assertEquals("A caminho", c.status)
        assertEquals("Chegará amanhã", c.previsao)
        assertEquals("https://myaccount.mercadolivre.com.br/my_purchases/123/status", c.link)
    }

    @Test
    fun tabelaDaPortaria() {
        val json = """[{"recebido":"05/12/2026\n10:31:37\nJOÃO PORTEIRO","descricao":"Caixa  Mercado Livre","destinatario":"MARCO\nAP 12",
            "retirado":"Não","baixa":"","retiradoPor":""},
            {"recebido":"04/12/2026 09:00","descricao":"Envelope","destinatario":"","retirado":"Sim","baixa":"04/12/2026\n18:20:00","retiradoPor":"MARCO"},
            {"recebido":"sem data","descricao":"x"}]"""
        val lista = Cpro.interpretar(json)
        assertEquals(2, lista.size)
        val a = lista[0]
        assertEquals(LocalDateTime.of(2026, 12, 5, 10, 31, 37), a.recebidoEm)
        assertEquals("JOÃO PORTEIRO", a.porteiro)
        assertEquals("Caixa Mercado Livre", a.descricao)
        assertEquals("MARCO", a.destinatario)
        assertFalse(a.retirado)
        assertEquals("20261205103137|Caixa Mercado Livre", a.chave)
        val b = lista[1]
        assertTrue(b.retirado)
        assertEquals(LocalDateTime.of(2026, 12, 4, 18, 20), b.baixaEm)
        assertEquals("MARCO", b.retiradoPor)
        // Guardada e lida de novo: mesma encomenda.
        val s = Json.encodeToString(EncomendaPortaria.serializer(), a)
        assertEquals(a, Json.decodeFromString(EncomendaPortaria.serializer(), s))
    }

    @Test
    fun textosDasLojas() {
        assertEquals("Em separação", Ultrafarma.etapa("separacao"))
        assertEquals("Em transporte", Ultrafarma.etapa("TRANSPORTE"))
        assertTrue(Ultrafarma.final("Entregue"))
        assertEquals("Em trânsito", Rastreae.textoSituacao("EmTransito"))
        assertEquals("Aguardando pagamento", Rastreae.textoSituacao("AguardandoPagamento"))
        assertTrue(Rastreae.entregue("DevolvidaParaRemetente"))
        assertTrue(Amazon.final("Entregue em 3 de dezembro"))
        assertFalse(Amazon.final("Chegará amanhã"))
    }

    @Test
    fun pedidoDaContaSamsung() {
        val lista = Json.parseToJsonElement(
            """{"orderId":"v123-01","creationDate":"2026-12-01T13:00:00Z","status":"invoiced","statusDescription":"Faturado",
                "ShippingEstimatedDateMax":"2026-12-10T00:00:00Z","lastChange":"2026-12-02T10:00:00Z"}""",
        )
        val detalhe = Json.parseToJsonElement(
            """{"items":[{"name":"Galaxy Buds"},{"name":"Capa"}],"packageAttachment":{"packages":[{"trackingNumber":"AB123456789BR",
                "trackingUrl":"https://plusla.samsungscl.com/x?TRACKING_NO=999","courierStatus":{"finished":false,
                "data":[{"createDate":"2026-12-03T15:21:00Z","description":"Objeto postado","city":"Campinas","state":"SP"}]}}]}}""",
        )
        val p = SamsungConta.interpretar(lista, detalhe)
        assertEquals("v123-01", p.pedido)
        assertEquals("Faturado", p.status)
        assertEquals("Galaxy Buds (+1)", p.titulo)
        assertEquals("AB123456789BR", p.rastreio)
        assertEquals("Objeto postado - Campinas SP", p.eventos.single().descricao)
        assertFalse(p.entregue)
        assertFalse(p.cancelado)
        assertNull(SamsungConta.interpretar(lista, null).rastreio)
    }
}
