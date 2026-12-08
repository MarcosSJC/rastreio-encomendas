package com.rastreio.app.work

import android.content.Context
import android.os.Build
import androidx.work.OutOfQuotaPolicy
import androidx.work.workDataOf
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.rastreio.app.RastreioApp
import androidx.work.WorkInfo
import com.rastreio.app.widget.EntregasWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Atualiza as encomendas no intervalo escolhido em "Atualizar a cada", mesmo com o app fechado. */
class AtualizacaoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val c = (applicationContext as RastreioApp).container
        // O alarme e o periódico podem cair juntos: se acabou de atualizar, não consulta tudo de novo.
        val recente = System.currentTimeMillis() - c.config.atual().atualizadoEm < RECENTE
        if (inputData.getBoolean(FORCAR, false) || !recente) c.pacotes.atualizarTudo()
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        Result.retry()
    } finally {
        // Tira o "Atualizando…" do widget mesmo quando nada mudou na lista. Espera um pouco: aqui o
        // trabalho ainda consta como "rodando".
        val app = applicationContext as RastreioApp
        app.escopo.launch {
            delay(1_500)
            runCatching { EntregasWidget.atualizar(app) }
        }
    }

    companion object {
        private const val PERIODICO = "atualizacao-periodica"
        private const val AGORA = "atualizacao-agora"
        private const val ALARME = "atualizacao-alarme"
        private const val FORCAR = "forcar"
        private const val RECENTE = 5 * 60_000L

        private val comInternet = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun agendar(context: Context, minutos: Int) {
            // O Android não roda tarefas periódicas com menos de 15 minutos.
            val req = PeriodicWorkRequestBuilder<AtualizacaoWorker>(minutos.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                .setConstraints(comInternet)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODICO, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun rodarAgora(context: Context) {
            val req = OneTimeWorkRequestBuilder<AtualizacaoWorker>().setConstraints(comInternet)
                .setInputData(workDataOf(FORCAR to true)).build()
            WorkManager.getInstance(context).enqueueUniqueWork(AGORA, ExistingWorkPolicy.REPLACE, req)
        }

        /** Disparado pelo [AtualizacaoAlarme]; urgente no Android 12+ para rodar mesmo em Doze. */
        fun rodarPeloAlarme(context: Context) {
            val req = OneTimeWorkRequestBuilder<AtualizacaoWorker>().setConstraints(comInternet).apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }.build()
            WorkManager.getInstance(context).enqueueUniqueWork(ALARME, ExistingWorkPolicy.KEEP, req)
        }

        /** O mesmo que [rodandoAgora], acompanhando as mudanças. */
        fun rodandoAgoraFlow(context: Context): Flow<Boolean> =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(AGORA)
                .map { l -> l.any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING } }

        /** Há uma atualização pedida agora na fila ou rodando (para o widget mostrar "Atualizando…"). */
        suspend fun rodandoAgora(context: Context): Boolean =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(AGORA).first()
                .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    }
}
