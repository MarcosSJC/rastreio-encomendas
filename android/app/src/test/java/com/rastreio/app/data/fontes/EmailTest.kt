package com.rastreio.app.data.fontes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class EmailTest {
    @Test fun servidorPeloDominio() {
        assertEquals("smtp.gmail.com", Email.servidor("voce@gmail.com"))
        assertEquals("smtp-mail.outlook.com", Email.servidor("Voce@Hotmail.com.br"))
        assertEquals("smtp.mail.yahoo.com", Email.servidor("x@yahoo.com.br"))
        assertEquals("smtps.uol.com.br", Email.servidor("x@uol.com.br"))
        assertEquals("smtp.empresa.com.br", Email.servidor("x@empresa.com.br"))
    }

    @Test fun mensagemComAcentosEEmoji() {
        val m = Email.mensagem("de@gmail.com", "para@gmail.com", "⏰ Hora de retirar na portaria", "Para retirar: Caixa\ncom ç")
        val (cab, corpo) = m.split("\r\n\r\n", limit = 2)
        assertTrue(cab.contains("To: <para@gmail.com>"))
        val assunto = Regex("Subject: =\\?UTF-8\\?B\\?(.+)\\?=").find(cab)!!.groupValues[1]
        assertEquals("⏰ Hora de retirar na portaria", String(Base64.getDecoder().decode(assunto)))
        assertEquals("Para retirar: Caixa\r\ncom ç", String(Base64.getMimeDecoder().decode(corpo)))
        // Nenhuma linha pode começar com "." (fim da mensagem no SMTP) nem passar de 998 letras.
        assertTrue(m.split("\r\n").none { it.startsWith(".") || it.length > 998 })
    }
}
