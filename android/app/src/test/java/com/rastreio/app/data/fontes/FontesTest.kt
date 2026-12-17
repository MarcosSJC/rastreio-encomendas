package com.rastreio.app.data.fontes

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.OffsetDateTime

class FontesTest {
    private fun json(s: String) = Json.parseToJsonElement(s)

    @Test
    fun correiosPeloPacoteVicio() {
        val r = Correios.interpretar(
            Http.json.parseToJsonElement(
                """{"status":"in_transit","delivered_at":null,"events":[
                  {"timestamp":"2026-12-02T13:00:00Z","description":"Objeto postado","location":{"city":"Curitiba","state":"PR"}},
                  {"timestamp":"2026-12-04T18:30:00Z","description":"Objeto em transferência - de Curitiba PR para São José dos Campos SP","location":null},
                  {"timestamp":"2026-12-04T18:31:00Z","description":"Rastreio fornecido por PacoteVicio.dev"},
                  {"timestamp":null,"description":"sem data"}
                ]}""",
            ),
        )
        assertEquals(3, r.eventos.size)
        assertEquals("Rastreio fornecido por PacoteVicio.dev", r.eventos[0].descricao)
        assertTrue(r.eventos[1].descricao.startsWith("Objeto em transferência"))
        assertEquals("Objeto postado - Curitiba PR", r.eventos[2].descricao)
        assertEquals(OffsetDateTime.parse("2026-12-04T18:30:00Z").toInstant().toEpochMilli(), r.eventos[1].quando)
        assertFalse(r.entregue)
        assertTrue(Correios.interpretar(Http.json.parseToJsonElement("""{"status":"delivered","events":[]}""")).entregue)
        assertTrue(Correios.interpretar(Http.json.parseToJsonElement("""{"delivered_at":"2026-12-05T10:00:00Z"}""")).entregue)
        assertEquals("quota_exceeded", Correios.codigoDoErro("""{"error":{"code":"quota_exceeded","message":"x"}}"""))
        assertEquals("Acabaram as consultas do mês no PacoteVício.", Correios.mensagem("quota_exceeded"))
        assertNull(Correios.mensagem("erro_qualquer"))
        assertTrue(Correios.ehCodigo("AB123456789BR"))
        assertFalse(Correios.ehCodigo("BR123456789012A"))
    }

    @Test
    fun shopeeMostraSoOQueOCompradorVe() {
        val eventos = Shopee.interpretar(
            json(
                """[
                  {"actual_time":1764950400,"buyer_description":"Pedido entregue","display_flag":1},
                  {"actual_time":1764940000,"description":"internal sorting","display_flag":0,"display_flag_v2":0},
                  {"actual_time":1764930000,"buyer_description":"Saiu para entrega","display_flag":0,"display_flag_v2":9},
                  {"actual_time":1764920000,"buyer_description":"Saiu para entrega","display_flag":1},
                  {"actual_time":1764900000,"buyer_description":"Pedido  chegou no centro de : Cajamar","display_flag":1}
                ]""",
            ) as JsonArray,
        )
        assertEquals(listOf("Pedido entregue", "Saiu para entrega", "Pedido chegou no centro de Cajamar"), eventos.map { it.descricao })
        assertEquals(1764950400_000L, eventos[0].quando)
    }

    @Test
    fun samsungLinkEConsulta() {
        val link = "https://plusla.samsungscl.com/cello/tms/html/tms/prime/ext/TmsTrackAndTraceBrExt.html?TRACKING_NO=ABC%2B123&x=1"
        assertEquals("ABC+123", Samsung.chaveDoLink("Acompanhe seu pedido: $link"))
        assertNull(Samsung.chaveDoLink("https://example.com/?TRACKING_NO=1"))
        // Chave base64: o link leva a chave crua (a página não decodifica) e a leitura mantém "+", "/" e "=".
        val chave = "aB+c/9xyz=="
        val novo = Samsung.linkDaChave(chave)
        assertEquals("https://plusla.samsungscl.com/cello/tms/html/tms/prime/ext/TmsTrackAndTraceBrExt.html?TRACKING_NO=aB+c/9xyz==", novo)
        assertEquals(chave, Samsung.chaveDoLink(novo))
        assertEquals(chave, Samsung.chaveDoLink(novo.replace("+", "%2B").replace("/", "%2F").replace("=", "%3D").replace("NO%3D", "NO=")))

        val r = Samsung.interpretar(
            json(
                """{
                  "errorcode":"0","trackingNumber":"","orderNumber":"#BR2026001",
                  "labelStatusOrderDate":"11/12/2026",
                  "itens":[{"desc":"Galaxy S26 Ultra - 1 Unidade"}],
                  "events":[
                    {"label":"Pedido aprovado","date":"01/12/2026 at 10:00","events":[]},
                    {"label":"Transporte","date":"03/12/2026","events":[
                      {"label":"CHEGADA UNIDADE ENTREGADORA - GRU Guarulhos SP","date":"04/12/2026 às 15:21"}
                    ]},
                    {"label":"Entregue","date":""}
                  ]}""",
            ),
        )
        assertEquals("BR2026001", r.codigo)
        assertEquals("Galaxy S26 Ultra", r.produto)
        assertEquals("Chegada unidade entregadora - GRU Guarulhos SP", r.eventos[0].descricao)
        assertEquals(3, r.eventos.size)
        assertFalse(r.entregue)
        assertTrue(r.previsao != null)
    }

    @Test
    fun samsungErro() {
        try {
            Samsung.interpretar(json("""{"errorcode":"E01","errormsg":"Pedido não encontrado"}"""))
            fail()
        } catch (e: ConsultaException) {
            assertEquals("Pedido não encontrado", e.message)
        }
    }
}
