package com.rastreio.app.ui.lista

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.rastreio.app.data.Config
import com.rastreio.app.data.ConfiguracoesRepository
import com.rastreio.app.data.Ordem
import com.rastreio.app.data.PacotesRepository
import com.rastreio.app.data.PortariaRepository
import com.rastreio.app.data.AvisosRepository
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.entregue
import com.rastreio.app.ui.comum.Formatos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** O que o usuário escolheu na tela (não fica salvo). */
data class Filtros(
    val mostrarArquivados: Boolean = false,
    val lojas: Set<String> = emptySet(),
    /** Entregues que ele disse "agora não" para arquivar. */
    val semPerguntar: Set<Long> = emptySet(),
)

data class EstadoLista(
    val carregado: Boolean = false,
    val visiveis: List<PacoteEntity> = emptyList(),
    val lojas: List<String> = emptyList(),
    val totalArquivados: Int = 0,
    val entreguesParaArquivar: List<PacoteEntity> = emptyList(),
    val novidades: Set<Long> = emptySet(),
    val avisosNaoLidos: Int = 0,
    /** Encomendas esperando na portaria (aparece no botão "Portaria"). */
    val portariaAguardando: Int = 0,
    val filtros: Filtros = Filtros(),
    val config: Config = Config(),
    val vazio: Boolean = false,
)

/** O que a tela de lista pode pedir (separado para dar para desenhar a tela com dados de exemplo). */
interface AcoesLista {
    fun atualizar()
    fun mostrarArquivados(v: Boolean)
    fun alternarLoja(loja: String)
    fun ordenar(o: Ordem)
    fun arquivar(ps: List<PacoteEntity>, arquivar: Boolean)
    fun naoArquivarAgora(ps: List<PacoteEntity>)
    fun excluir(ps: List<PacoteEntity>)
    fun renomear(p: PacoteEntity, apelido: String)
}

class ListaViewModel(
    private val pacotes: PacotesRepository,
    avisos: AvisosRepository,
    private val config: ConfiguracoesRepository,
    portaria: PortariaRepository,
) : ViewModel(), AcoesLista {
    private val filtros = MutableStateFlow(Filtros())

    val estado: StateFlow<EstadoLista> = combine(
        pacotes.observarTodos(),
        avisos.naoLidos,
        config.config,
        filtros,
        portaria.encomendas,
    ) { todos, naoLidos, c, f, naPortaria ->
        val base = todos.filter { it.arquivado == f.mostrarArquivados }
        val visiveis = base
            .filter { f.lojas.isEmpty() || it.transportadora in f.lojas }
            .sortedWith(Formatos.comparador(c.ordem).let { if (c.ordemCrescente) it else it.reversed() })
        EstadoLista(
            carregado = true,
            visiveis = visiveis,
            lojas = base.map { it.transportadora }.distinct().sorted(),
            totalArquivados = todos.count { it.arquivado },
            entreguesParaArquivar = todos.filter { !it.arquivado && it.entregue && it.id !in f.semPerguntar },
            novidades = naoLidos.flatMap { it.pacoteIds }.toSet(),
            avisosNaoLidos = naoLidos.size,
            portariaAguardando = naPortaria.count { !it.retirado },
            filtros = f,
            config = c,
            vazio = todos.isEmpty(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EstadoLista())

    private val _atualizando = MutableStateFlow(false)
    val atualizando: StateFlow<Boolean> = _atualizando

    private val _mensagens = Channel<String>(Channel.BUFFERED)
    val mensagens: Flow<String> = _mensagens.receiveAsFlow()

    init {
        // Atualiza ao abrir o app, como no PC (voltar de outra tela não conta: o ViewModel continua o mesmo).
        // Se a última atualização foi há pouco (segundo plano, por exemplo), não precisa de outra.
        viewModelScope.launch {
            if (System.currentTimeMillis() - config.atual().atualizadoEm > 10 * 60_000L) atualizar(manual = false)
        }
    }

    override fun atualizar() = atualizar(manual = true)

    /** [manual] = a pessoa tocou em atualizar; ao abrir ou voltar para o app, não. */
    fun atualizar(manual: Boolean) {
        if (_atualizando.value) return
        viewModelScope.launch {
            _atualizando.value = true
            try {
                pacotes.atualizarTudo(manual)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _mensagens.send("Não consegui atualizar: ${e.message}")
            } finally {
                _atualizando.value = false
            }
        }
    }

    override fun mostrarArquivados(v: Boolean) = filtros.update { it.copy(mostrarArquivados = v, lojas = emptySet()) }
    override fun alternarLoja(loja: String) = filtros.update {
        it.copy(lojas = if (loja in it.lojas) it.lojas - loja else it.lojas + loja)
    }

    override fun ordenar(o: Ordem) {
        viewModelScope.launch {
        val c = config.atual()
        // Escolher a mesma ordem de novo inverte, como clicar duas vezes no título da coluna.
        val crescente = if (c.ordem == o) !c.ordemCrescente else o == Ordem.APELIDO || o == Ordem.LOJA || o == Ordem.PREVISAO
        config.ordem(o, crescente)
        }
    }

    override fun arquivar(ps: List<PacoteEntity>, arquivar: Boolean) {
        viewModelScope.launch {
        pacotes.arquivar(ps.map { it.id }, arquivar)
        val nome = if (ps.size == 1) "\"${ps[0].apelido.ifBlank { ps[0].codigo }}\"" else "${ps.size} compras"
        _mensagens.send(
            if (arquivar) "$nome ${if (ps.size == 1) "arquivado" else "arquivadas"}." else "$nome ${if (ps.size == 1) "desarquivado" else "desarquivadas"}.",
        )
        }
    }

    override fun naoArquivarAgora(ps: List<PacoteEntity>) = filtros.update { it.copy(semPerguntar = it.semPerguntar + ps.map { p -> p.id }) }

    override fun excluir(ps: List<PacoteEntity>) {
        viewModelScope.launch {
            pacotes.excluir(ps.map { it.id })
            if (ps.size > 1) _mensagens.send("${ps.size} compras excluídas.")
        }
    }

    override fun renomear(p: PacoteEntity, apelido: String) {
        viewModelScope.launch { pacotes.renomear(p.id, apelido) }
    }
}
