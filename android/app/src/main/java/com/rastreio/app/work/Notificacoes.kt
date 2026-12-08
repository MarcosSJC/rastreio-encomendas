package com.rastreio.app.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.rastreio.app.MainActivity
import com.rastreio.app.R

object Notificacoes {
    private const val CANAL = "avisos"

    fun criarCanal(context: Context) {
        val canal = NotificationChannel(
            CANAL,
            context.getString(R.string.canal_avisos),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.canal_avisos_descricao) }
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
    }

    fun permitidas(context: Context): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (
                Build.VERSION.SDK_INT < 33 ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
                )

    /** Toque abre a loja (verificação pedida), a encomenda (se o aviso é de uma só) ou o histórico de avisos. */
    fun mostrar(context: Context, avisoId: Long, titulo: String, texto: String, pacoteId: Long?, arquivavel: Boolean = false, loja: String? = null) {
        if (!permitidas(context)) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            when {
                loja != null -> putExtra(MainActivity.EXTRA_LOJA, loja)
                pacoteId != null -> putExtra(MainActivity.EXTRA_PACOTE, pacoteId)
                else -> putExtra(MainActivity.EXTRA_AVISOS, true)
            }
        }
        val pending = PendingIntent.getActivity(
            context,
            avisoId.toInt(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(context, CANAL)
            .setSmallIcon(R.drawable.ic_stat_package)
            .setContentTitle(titulo)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setColor(0xFF00A396.toInt())
            .setContentIntent(pending)
            .setAutoCancel(true)
        if (arquivavel && pacoteId != null) {
            // Entregue: arquiva direto da notificação.
            val arquivar = Intent(context, ArquivarReceiver::class.java)
                .putExtra(ArquivarReceiver.EXTRA_PACOTE, pacoteId)
                .putExtra(ArquivarReceiver.EXTRA_NOTIFICACAO, avisoId.toInt())
            val pendingArquivar = PendingIntent.getBroadcast(
                context,
                avisoId.toInt(),
                arquivar,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            b.addAction(R.drawable.ic_stat_package, "Arquivar", pendingArquivar)
        }
        val n = b.build()
        try {
            NotificationManagerCompat.from(context).notify(avisoId.toInt(), n)
        } catch (_: SecurityException) {
            // permissão retirada entre a checagem e o envio
        }
    }
}
