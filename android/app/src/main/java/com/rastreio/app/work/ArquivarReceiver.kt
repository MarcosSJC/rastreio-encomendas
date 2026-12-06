package com.rastreio.app.work

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import com.rastreio.app.RastreioApp
import kotlinx.coroutines.launch

/** Botão "Arquivar" da notificação de entregue: arquiva sem abrir o app e some com a notificação. */
class ArquivarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pacote = intent.getLongExtra(EXTRA_PACOTE, -1)
        val notificacao = intent.getIntExtra(EXTRA_NOTIFICACAO, -1)
        if (notificacao != -1) NotificationManagerCompat.from(context).cancel(notificacao)
        if (pacote == -1L) return
        val app = context.applicationContext as RastreioApp
        val pendente = goAsync()
        app.escopo.launch {
            try {
                app.container.pacotes.arquivar(listOf(pacote), true)
            } finally {
                pendente.finish()
            }
        }
    }

    companion object {
        const val EXTRA_PACOTE = "pacote"
        const val EXTRA_NOTIFICACAO = "notificacao"
    }
}
