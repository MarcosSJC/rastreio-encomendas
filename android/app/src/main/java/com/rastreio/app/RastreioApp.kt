package com.rastreio.app

import android.app.Application
import com.rastreio.app.work.AtualizacaoWorker
import com.rastreio.app.work.Notificacoes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class RastreioApp : Application() {
    val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this, escopo)
        Notificacoes.criarCanal(this)
        // (Re)agenda a atualização em segundo plano sempre que o intervalo mudar.
        escopo.launch {
            container.config.config.map { it.intervaloMinutos }.distinctUntilChanged()
                .collect { AtualizacaoWorker.agendar(this@RastreioApp, it) }
        }
    }
}
