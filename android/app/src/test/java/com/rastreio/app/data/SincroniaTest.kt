package com.rastreio.app.data

import com.rastreio.app.data.Sincronia.Acao
import com.rastreio.app.data.Sincronia.Bloco
import com.rastreio.app.data.Sincronia.Compra
import com.rastreio.app.data.Sincronia.EventoBloco
import com.rastreio.app.data.Sincronia.Marca
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteEntity
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SincroniaTest {
    private val agora = 1_000_000L
    private fun p(id: Long, codigo: String, apelido: String = "", arquivado: Boolean = false, consultado: Long? = 500, erro: String? = null) =
        PacoteEntity(id = id, codigo = codigo, transportadora = "Correios", apelido = apelido, arquivado = arquivado, consultadoEm = consultado, erro = erro)
    private val semEventos: suspend (PacoteEntity) -> List<EventoEntity> = { emptyList() }

    @Test
    fun primeiraVezANomeDaContaValeMais() = runBlocking {
        val e = Sincronia.montarEnvio(listOf(p(1, "AA1BR", "Livro")), emptyMap(), primeira = true, agora = agora, eventos = semEventos)
        assertEquals(1L, e.compras.single().editadoEm)
        assertEquals("Correios|AA1BR", e.compras.single().chave)
    }

    @Test
    fun mandaSoOQueMudouEAsExcluidas() = runBlocking {
        val marcas = mapOf(
            "Correios|A" to Marca("x", rastreadoEm = 500, editadoEm = 7),
            "Correios|B" to Marca("", rastreadoEm = 500),
            "Correios|C" to Marca(""),
            "Correios|D" to Marca("", rastreadoEm = 400),
        )
        val locais = listOf(p(1, "A", "x"), p(2, "B", "novo nome"), p(4, "D", consultado = 900, erro = "captcha"))
        val e = Sincronia.montarEnvio(locais, marcas, primeira = false, agora = agora, eventos = semEventos)
        val porChave = e.compras.associateBy { it.chave }
        assertEquals(setOf("Correios|B", "Correios|C"), porChave.keys) // A sem mudança; D com erro não vale
        assertEquals(agora, porChave["Correios|B"]!!.editadoEm)
        assertNull(porChave["Correios|B"]!!.rastreio)
        assertTrue(porChave["Correios|C"]!!.apagado)
    }

    @Test
    fun aplicaOQueVeioDoOutroAparelho() {
        val bloco = Bloco("Correios", "N1", eventos = listOf(EventoBloco(20, "Em trânsito"), EventoBloco(10, "Postado")))
        val atuais = listOf(p(1, "A", "velho"), p(2, "B"), p(3, "C", "mexi agora"))
        val marcas = mapOf("Correios|A" to Marca("velho"), "Correios|B" to Marca(""), "Correios|C" to Marca("antes"))
        val remotas = listOf(
            Compra("Correios|A", "novo", editadoEm = 5, rastreio = bloco.copy(codigo = "A"), rastreadoEm = 900),
            Compra("Correios|B", apagado = true, editadoEm = 5),
            Compra("Correios|C", "do outro", editadoEm = 5),
            Compra("Correios|N1", "Nova", arquivado = true, editadoEm = 5, rastreio = bloco, rastreadoEm = 800),
            Compra("Correios|SEM", "sem rastreio", editadoEm = 5),
        )
        val fotos = mapOf("Correios|A" to ("velho" to false), "Correios|B" to ("" to false), "Correios|C" to ("antes" to false))
        val r = Sincronia.aplicar(remotas, atuais, marcas, fotos, fotos.keys)
        val gravadas = r.acoes.filterIsInstance<Acao.Gravar>().associateBy { it.p.codigo }
        assertEquals("novo", gravadas["A"]!!.p.apelido)
        assertEquals(900L, gravadas["A"]!!.p.consultadoEm)
        assertEquals("Em trânsito", gravadas["A"]!!.p.ultimoEvento)
        assertEquals(2, gravadas["A"]!!.eventos!!.size)
        assertEquals(Acao.Excluir(atuais[1]), r.acoes.filterIsInstance<Acao.Excluir>().single())
        assertTrue("mudança feita durante a rodada fica", "C" !in gravadas)
        val nova = gravadas["N1"]!!
        assertEquals(0L, nova.p.id)
        assertTrue(nova.p.arquivado && nova.p.apelido == "Nova")
        assertTrue("sem rastreio não cria nem fica marcada", "Correios|SEM" !in r.marcas)
        assertEquals("do outro", r.marcas["Correios|C"]!!.apelido)
    }

    @Test
    fun leituraComErroNaoApagaALeituraDoOutro() {
        val r = Sincronia.aplicar(
            listOf(Compra("Correios|A", rastreio = Bloco("Correios", "A"), rastreadoEm = 300)),
            listOf(p(1, "A", consultado = 400)), emptyMap(), mapOf("Correios|A" to ("" to false)), setOf("Correios|A"),
        )
        assertTrue("leitura daqui é mais nova", r.acoes.isEmpty())
    }

    @Test
    fun entendeOFormatoDoPc() {
        // Como o Sincronia.cs manda (JsonSerializerDefaults.Web), com o campo só do PC.
        val json = """{"chave":"Mercado Livre|123","apelido":"Fone","arquivado":false,"apagado":false,"editadoEm":5,"rastreadoEm":9,
            "rastreio":{"transportadora":"Mercado Livre","codigo":"123","linkEnvio":"https://x","finalizado":true,"aoVivo":false,
            "eventos":[{"quando":1765000000000,"descricao":"Entregue","semHora":false}]}}"""
        val c = Json { ignoreUnknownKeys = true }.decodeFromString(Compra.serializer(), json)
        assertEquals("Entregue", c.rastreio!!.eventos.single().descricao)
        assertTrue(c.rastreio!!.finalizado)
    }

    @Test
    fun intervaloVaiQuandoMudaENaPrimeiraVezPerdeParaOdaConta() {
        val locais = mapOf("intervalo" to "30")
        assertEquals(listOf(Sincronia.Ajuste("intervalo", "30", 1)), Sincronia.ajustesParaEnviar(locais, emptyMap(), 999))
        assertEquals(listOf(Sincronia.Ajuste("intervalo", "30", 999)), Sincronia.ajustesParaEnviar(locais, mapOf("intervalo" to "60"), 999))
        assertTrue(Sincronia.ajustesParaEnviar(locais, mapOf("intervalo" to "30"), 999).isEmpty())
    }

    @Test
    fun intervaloDoOutroSoEntraSeNaoMudouAquiNoMeioTempo() {
        val remotos = listOf(Sincronia.Ajuste("intervalo", "120", 5))
        assertEquals(mapOf("intervalo" to "120"), Sincronia.ajustesRemotos(remotos, mapOf("intervalo" to "30"), mapOf("intervalo" to "30")))
        assertTrue(Sincronia.ajustesRemotos(remotos, mapOf("intervalo" to "30"), mapOf("intervalo" to "60")).isEmpty())
        assertTrue(Sincronia.ajustesRemotos(remotos, mapOf("intervalo" to "120"), mapOf("intervalo" to "120")).isEmpty())
    }

    @Test
    fun leituraDoOutroNaoApagaOPassoQueSoEsteTem() {
        // O PC não tem o status da lista de compras que o celular guardou: ao chegar a leitura do PC, ele fica.
        val daqui = listOf(
            EventoEntity(pacoteId = 1, posicao = 0, quando = 500, descricao = "Em preparação — Chegará entre 15 e 16 de dezembro"),
            EventoEntity(pacoteId = 1, posicao = 1, quando = 100, descricao = "Em preparação — O vendedor está preparando seu pacote"),
        )
        val r = Sincronia.aplicar(
            listOf(Compra("Correios|A", rastreio = Bloco("Correios", "A", eventos = listOf(EventoBloco(100, "Em preparação — O vendedor está preparando seu pacote"))), rastreadoEm = 900)),
            listOf(p(1, "A", consultado = 400)), emptyMap(), mapOf("Correios|A" to ("" to false)), setOf("Correios|A"),
            mapOf(1L to daqui),
        )
        val g = r.acoes.single() as Sincronia.Acao.Gravar
        assertEquals(listOf(500L, 100L), g.eventos!!.map { it.quando })
        assertEquals("Em preparação — Chegará entre 15 e 16 de dezembro", g.p.ultimoEvento)
    }
}
