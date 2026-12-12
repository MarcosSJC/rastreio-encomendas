package com.rastreio.app.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.rastreio.app.data.Config

/**
 * Com a tela apagada o Android entra em Doze e segura a atualização periódica do WorkManager por uma hora
 * ou mais. Este alarme exato acorda o app no horário certo ("Atualizar a cada") e pede a atualização na hora;
 * o periódico do WorkManager continua como reserva.
 */
object AtualizacaoAlarme {
    private const val ACAO = "com.rastreio.app.ATUALIZAR"

    /** Próximo horário: o intervalo contado da última atualização (nunca antes de 1 minuto a partir de agora). */
    fun quando(c: Config, agora: Long): Long =
        maxOf(c.atualizadoEm + c.intervaloMinutos.coerceAtLeast(10) * 60_000L, agora + 60_000L)

    fun agendar(context: Context, c: Config) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 0, Intent(context, AtualizacaoReceiver::class.java).setAction(ACAO),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val hora = quando(c, System.currentTimeMillis())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, hora, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, hora, pi)
        }
    }
}

/** Hora de atualizar: pede a atualização como trabalho urgente (roda mesmo com o celular em Doze). */
class AtualizacaoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        AtualizacaoWorker.rodarPeloAlarme(context)
    }
}
