package com.rastreio.app.data

import android.content.Context
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.data.fontes.Email
import com.rastreio.app.data.fontes.Telegram
import com.rastreio.app.data.local.AvisoDao
import com.rastreio.app.data.local.AvisoEntity
import com.rastreio.app.work.Notificacoes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Histórico de avisos + notificação no celular + Telegram + e-mail (o Avisar do app de Windows). */
class AvisosRepository(
    private val context: Context,
    private val dao: AvisoDao,
    private val config: ConfiguracoesRepository,
    private val escopo: CoroutineScope,
) {
    val todos = dao.observarTodos()
    val naoLidos = dao.observarNaoLidos()

    suspend fun avisar(titulo: String, texto: String, pacotes: List<Long>, arquivavel: Boolean = false, loja: Loja? = null) {
        val refs = if (pacotes.isEmpty()) "" else pacotes.joinToString(",", prefix = ",", postfix = ",")
        val id = dao.inserir(AvisoEntity(quando = System.currentTimeMillis(), titulo = titulo, texto = texto, refs = refs))
        dao.limitar()
        val c = config.atual()
        if (c.notificacoes) Notificacoes.mostrar(context, id, titulo, texto, pacotes.singleOrNull(), arquivavel, loja?.name)
        if (c.telegramPronto) {
            // Não segura a atualização esperando o Telegram.
            escopo.launch { Telegram.enviarNaFila(c.telegramToken, c.telegramChat, "$titulo\n$texto") }
        }
        if (c.emailLigado) {
            escopo.launch { Email.enviarNaFila(c.emailConta, Cofre.abrir(c.emailSenhaProtegida), c.emailPara, titulo, texto) }
        }
    }

    suspend fun marcarTodosLidos() = dao.marcarTodosLidos()
    suspend fun marcarLidosDoPacote(id: Long) = dao.marcarLidosDoPacote(id)
    suspend fun excluir(id: Long) = dao.excluir(id)
    suspend fun excluirTodos() = dao.excluirTodos()
}
