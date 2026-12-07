package com.rastreio.app.work

import android.content.Context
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
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/** Atualiza as encomendas no intervalo escolhido em "Atualizar a cada", mesmo com o app fechado. */
class AtualizacaoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as RastreioApp).container.pacotes.atualizarTudo()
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

        private val comInternet = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun agendar(context: Context, minutos: Int) {
            // O Android não roda tarefas periódicas com menos de 15 minutos.
            val req = PeriodicWorkRequestBuilder<AtualizacaoWorker>(minutos.coerceAtLeast(15).toLong(), TimeUnit.MINUTES)
                .setConstraints(comInternet)
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODICO, ExistingPeriodicWorkPolicy.UPDATE, req)
        }

        fun rodarAgora(context: Context) {
            val req = OneTimeWorkRequestBuilder<AtualizacaoWorker>().setConstraints(comInternet).build()
            WorkManager.getInstance(context).enqueueUniqueWork(AGORA, ExistingWorkPolicy.REPLACE, req)
        }

        /** Há uma atualização pedida agora na fila ou rodando (para o widget mostrar "Atualizando…"). */
        suspend fun rodandoAgora(context: Context): Boolean =
            WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(AGORA).first()
                .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.RUNNING }
    }
}
