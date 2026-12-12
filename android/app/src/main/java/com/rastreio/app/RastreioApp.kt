package com.rastreio.app

import android.app.Application
import com.rastreio.app.modelo.nome
import com.rastreio.app.modelo.textoStatus
import com.rastreio.app.widget.EntregasWidget
import com.rastreio.app.work.AtualizacaoWorker
import com.rastreio.app.work.LembretesAlarme
import com.rastreio.app.work.Notificacoes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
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
                .collect {
                    AtualizacaoWorker.agendar(this@RastreioApp, it)
                    container.pacotes.sincronizarLogo() // vale também no PC (pela conta)
                }
        }
        // Alarme da próxima atualização (o periódico do WorkManager atrasa com o celular parado em Doze).
        escopo.launch {
            container.config.config.map { it.atualizadoEm to it.intervaloMinutos }.distinctUntilChanged()
                .collect { com.rastreio.app.work.AtualizacaoAlarme.agendar(this@RastreioApp, container.config.atual()) }
        }
        // Lembretes de retirada: reagenda o alarme quando os horários ou a conexão da portaria mudam.
        escopo.launch {
            container.config.config
                .map { Triple(it.lembretes, it.conectada(com.rastreio.app.data.conexoes.Loja.PORTARIA), it.lembrarSoComEncomenda) }
                .distinctUntilChanged()
                .collect { LembretesAlarme.agendar(this@RastreioApp, container.config.atual()) }
        }
        escopo.launch { runCatching { container.pacotes.corrigirLinksSamsung() } }
        // Ícones das lojas: lê os guardados e baixa os que faltam (uma vez só); depois redesenha o widget.
        escopo.launch {
            runCatching { com.rastreio.app.data.Icones.preparar(this@RastreioApp) }
            runCatching { EntregasWidget.atualizar(this@RastreioApp) }
        }
        // O widget acompanha a lista: qualquer mudança (atualização, arquivar, excluir) redesenha.
        escopo.launch {
            container.pacotes.observarTodos()
                .map { EntregasWidget.proximas(it).map { p -> Triple(p.id, p.nome, p.textoStatus) } }
                .distinctUntilChanged()
                .debounce(1_000)
                .collect { runCatching { EntregasWidget.atualizar(this@RastreioApp) } }
        }
    }
}
