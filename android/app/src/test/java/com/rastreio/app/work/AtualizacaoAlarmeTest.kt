package com.rastreio.app.work

import com.rastreio.app.data.Config
import org.junit.Assert.assertEquals
import org.junit.Test

class AtualizacaoAlarmeTest {
    private val agora = 1_000_000_000L

    @Test fun contaDaUltimaAtualizacao() {
        val c = Config(atualizadoEm = agora - 5 * 60_000L, intervaloMinutos = 15)
        assertEquals(agora + 10 * 60_000L, AtualizacaoAlarme.quando(c, agora))
    }

    @Test fun atrasadaVaiParaDaquiAUmMinuto() {
        val c = Config(atualizadoEm = agora - 60 * 60_000L, intervaloMinutos = 15)
        assertEquals(agora + 60_000L, AtualizacaoAlarme.quando(c, agora))
    }

    @Test fun nuncaMenosDe15Minutos() {
        val c = Config(atualizadoEm = agora, intervaloMinutos = 5)
        assertEquals(agora + 15 * 60_000L, AtualizacaoAlarme.quando(c, agora))
    }
}
