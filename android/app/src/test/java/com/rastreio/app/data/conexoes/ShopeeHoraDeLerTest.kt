package com.rastreio.app.data.conexoes

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShopeeHoraDeLerTest {
    private val agora = 1_800_000_000_000L
    private fun ler(minutos: Long, manual: Boolean = false, verificar: Boolean = false) =
        ShopeeConta.horaDeLer(agora - minutos * 60_000, agora, manual, verificar)

    @Test fun `automatica so de quatro em quatro horas`() {
        assertFalse(ler(15))
        assertFalse(ler(239))
        assertTrue(ler(240))
    }

    @Test fun `quem toca em atualizar nao espera as quatro horas`() {
        assertFalse(ler(9, manual = true))
        assertTrue(ler(10, manual = true))
    }

    @Test fun `recem conectada le na hora`() = assertTrue(ShopeeConta.horaDeLer(0, agora, manual = false, verificar = false))

    @Test fun `com verificacao pendente nao insiste`() {
        assertFalse(ler(600, verificar = true))
        assertFalse(ler(600, manual = true, verificar = true))
    }

    @Test fun `relogio que voltou nao trava a leitura`() = assertTrue(ler(-60))
}
