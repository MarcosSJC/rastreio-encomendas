package com.rastreio.app.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.rastreio.app.RastreioApp
import com.rastreio.app.data.Config
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.modelo.Lembretes
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Lembretes de retirada na portaria: um alarme exato no próximo horário salvo (o timer de 20 s do PC). A cada
 * disparo avisa e agenda o seguinte; ao reiniciar o celular ou mudar a hora, agenda de novo.
 */
object LembretesAlarme {
    private const val ACAO = "com.rastreio.app.LEMBRETE_RETIRADA"

    private fun pendente(context: Context, criar: Boolean): PendingIntent? = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, LembreteReceiver::class.java).setAction(ACAO),
        PendingIntent.FLAG_IMMUTABLE or if (criar) PendingIntent.FLAG_UPDATE_CURRENT else PendingIntent.FLAG_NO_CREATE,
    )

    /** Agenda o próximo horário (ou cancela, se não há horário ou a portaria não está conectada). */
    fun agendar(context: Context, c: Config) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val proximo = if (c.conectada(Loja.PORTARIA)) Lembretes.proximo(c.lembretes, LocalDateTime.now()) else null
        if (proximo == null) {
            pendente(context, criar = false)?.let { am.cancel(it); it.cancel() }
            return
        }
        val quando = proximo.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val pi = pendente(context, criar = true) ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pi)
        } else {
            // Sem permissão de alarme exato: o Android pode atrasar alguns minutos.
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, quando, pi)
        }
    }

    /** Na hora: confere o horário de hoje, avisa se for o caso e agenda o próximo. */
    suspend fun disparar(app: RastreioApp) {
        val c = app.container.config.atual()
        try {
            if (!c.conectada(Loja.PORTARIA)) return
            val agora = LocalDateTime.now()
            val hora = Lembretes.vencido(c.lembretes, agora) ?: return
            val esperando = app.container.portaria.encomendas.value.filter { !it.retirado }.map { it.descricao.ifBlank { "Encomenda" } }
            val texto = Lembretes.textoAviso(esperando, c.lembrarSoComEncomenda, hora.toLocalTime()) ?: return
            app.container.avisos.avisar(Lembretes.TITULO, texto, emptyList())
        } finally {
            agendar(app, c)
        }
    }
}

/** Recebe o alarme do horário de retirada. */
class LembreteReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RastreioApp
        val fim = goAsync()
        app.escopo.launch {
            try {
                LembretesAlarme.disparar(app)
            } finally {
                fim.finish()
            }
        }
    }
}

/** Celular reiniciado, app atualizado ou hora/fuso mudados: os alarmes somem, então agenda de novo. */
class ReagendarReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as RastreioApp
        val fim = goAsync()
        app.escopo.launch {
            try {
                LembretesAlarme.agendar(app, app.container.config.atual())
                AtualizacaoAlarme.agendar(app, app.container.config.atual())
            } finally {
                fim.finish()
            }
        }
    }
}
