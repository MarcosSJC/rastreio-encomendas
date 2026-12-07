package com.rastreio.app.data.fontes

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Manda os avisos por e-mail pela própria conta da pessoa (SMTP com "senha de app", como Gmail pede), igual ao
 * Email.cs do PC: porta 587 com STARTTLS. A senha fica guardada protegida pelo Android (ver Cofre).
 */
object Email {
    const val PAGINA_SENHA_GMAIL = "https://myaccount.google.com/apppasswords"
    private const val PORTA = 587
    private const val TEMPO = 30_000

    private val fila = Mutex()

    /** Servidor de envio pelo domínio do e-mail (mesma lista do PC). */
    fun servidor(conta: String): String = when (val dominio = conta.substringAfterLast('@').trim().lowercase()) {
        "gmail.com", "googlemail.com" -> "smtp.gmail.com"
        "outlook.com", "hotmail.com", "live.com", "msn.com", "outlook.com.br", "hotmail.com.br" -> "smtp-mail.outlook.com"
        "yahoo.com", "yahoo.com.br" -> "smtp.mail.yahoo.com"
        "uol.com.br" -> "smtps.uol.com.br"
        "icloud.com", "me.com" -> "smtp.mail.me.com"
        else -> "smtp.$dominio"
    }

    /** Envia já; devolve a mensagem de erro, ou null se foi. */
    suspend fun enviar(conta: String, senha: String, para: String, assunto: String, texto: String): String? =
        withContext(Dispatchers.IO) {
            val de = conta.trim()
            val destino = para.trim().ifEmpty { de }
            try {
                Smtp(servidor(de)).use { s ->
                    s.esperar(220)
                    s.comando("EHLO rastreio", 250)
                    s.comando("STARTTLS", 220)
                    s.protegerConexao()
                    s.comando("EHLO rastreio", 250)
                    val plain = Base64.getEncoder().encodeToString("\u0000$de\u0000${senha.replace(" ", "")}".toByteArray())
                    s.comando("AUTH PLAIN $plain", 235)
                    s.comando("MAIL FROM:<$de>", 250)
                    s.comando("RCPT TO:<$destino>", 250, 251)
                    s.comando("DATA", 354)
                    s.escrever(mensagem(de, destino, assunto, texto) + "\r\n.")
                    s.esperar(250)
                    runCatching { s.comando("QUIT", 221) }
                }
                null
            } catch (e: Recusa) {
                // Senha normal no lugar da senha de app (5.7.x / 535), como o PC explica.
                if (e.codigo == 535 || e.codigo == 534 || e.resposta.contains("5.7")) {
                    "A conta recusou a senha. Use uma senha de app (não a senha normal)."
                } else {
                    e.resposta
                }
            } catch (e: IOException) {
                "Sem conexão com o servidor de e-mail (${e.message ?: e.javaClass.simpleName})."
            }
        }

    /** Coloca na fila (não segura o app; se falhar, o aviso continua no histórico do app). */
    suspend fun enviarNaFila(conta: String, senha: String, para: String, assunto: String, texto: String) {
        fila.withLock { enviar(conta, senha, para, assunto, texto) }
    }

    /** Cabeçalhos e corpo (UTF-8 em base64, assunto em "encoded-word"), com linhas de até 76 letras. */
    internal fun mensagem(de: String, para: String, assunto: String, texto: String): String {
        val b64 = Base64.getEncoder()
        val corpo = b64.encodeToString(texto.replace("\r\n", "\n").replace("\n", "\r\n").toByteArray()).chunked(76).joinToString("\r\n")
        val data = ZonedDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.US))
        return listOf(
            "From: <$de>",
            "To: <$para>",
            "Subject: =?UTF-8?B?${b64.encodeToString(assunto.toByteArray())}?=",
            "Date: $data",
            "Message-ID: <${UUID.randomUUID()}@rastreio>",
            "MIME-Version: 1.0",
            "Content-Type: text/plain; charset=UTF-8",
            "Content-Transfer-Encoding: base64",
            "",
            corpo,
        ).joinToString("\r\n")
    }

    /** O servidor respondeu com um código que não era o esperado. */
    private class Recusa(val codigo: Int, val resposta: String) : Exception(resposta)

    /** Uma conversa SMTP simples (só o que o app precisa). */
    private class Smtp(private val host: String) : AutoCloseable {
        private var socket: Socket = Socket().apply {
            connect(InetSocketAddress(host, PORTA), TEMPO)
            soTimeout = TEMPO
        }
        private var entrada = leitor()
        private var saida: OutputStream = socket.getOutputStream()

        private fun leitor() = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))

        /** Lê a resposta (pode ter várias linhas "250-…") e confere o código. */
        fun esperar(vararg codigos: Int) {
            val linhas = mutableListOf<String>()
            while (true) {
                val l = entrada.readLine() ?: throw IOException("conexão fechada pelo servidor")
                linhas += l
                if (l.length < 4 || l[3] != '-') break
            }
            val codigo = linhas.last().take(3).toIntOrNull() ?: 0
            if (codigo !in codigos) throw Recusa(codigo, linhas.joinToString(" ") { it.drop(4) }.trim())
        }

        fun escrever(texto: String) {
            saida.write((texto + "\r\n").toByteArray(Charsets.UTF_8))
            saida.flush()
        }

        fun comando(texto: String, vararg codigos: Int) {
            escrever(texto)
            esperar(*codigos)
        }

        /** STARTTLS: passa a conversa para uma conexão criptografada e confere o certificado do servidor. */
        fun protegerConexao() {
            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(socket, host, PORTA, true) as SSLSocket
            tls.startHandshake()
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, tls.session)) {
                tls.close()
                throw IOException("o certificado não é de $host")
            }
            socket = tls
            entrada = leitor()
            saida = tls.getOutputStream()
        }

        override fun close() {
            runCatching { socket.close() }
        }
    }
}
