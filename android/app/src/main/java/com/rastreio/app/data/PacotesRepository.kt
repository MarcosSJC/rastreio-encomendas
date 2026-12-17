package com.rastreio.app.data

import com.rastreio.app.data.fontes.ConsultaException
import com.rastreio.app.data.fontes.Correios
import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.AzulCargo
import com.rastreio.app.data.fontes.Samsung
import com.rastreio.app.data.fontes.Shopee
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteDao
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.modelo.Lojas
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.inclui
import com.rastreio.app.modelo.nome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.io.InterruptedIOException
import java.time.Instant
import java.time.ZoneId

class PacotesRepository(
    private val dao: PacoteDao,
    private val avisos: AvisosRepository,
    private val config: ConfiguracoesRepository,
    private val lojas: SincronizacaoLojas,
    private val conta: Sincronia,
    private val escopo: CoroutineScope,
) {
    private val trava = Mutex()
    private var logo: Job? = null

    /** Uma rodada com a conta do app (se estiver conectada). O erro fica na conta (tela de Configurações). */
    suspend fun sincronizarConta(): Int = trava.withLock { sincronizarSemTrava() }

    private suspend fun sincronizarSemTrava(): Int = try {
        conta.sincronizar()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        0
    }

    /** Mudou algo na lista: a conta recebe em uns segundos (várias mudanças seguidas vão juntas). */
    fun sincronizarLogo() {
        if (!conta.estado.value.conectada) return
        logo?.cancel()
        logo = escopo.launch {
            delay(3_000)
            sincronizarConta()
        }
    }

    fun observarTodos(): Flow<List<PacoteEntity>> = dao.observarTodos()
    fun observar(id: Long): Flow<PacoteEntity?> = dao.observar(id)
    fun observarEventos(id: Long): Flow<List<EventoEntity>> = dao.observarEventos(id)

    /**
     * Cadastra um código ou link (como o AdicionarAsync do PC) e já consulta.
     * Devolve o id; lança [ConsultaException] com a mensagem para o usuário, ou [EscolherTransportadora] quando o
     * número serve para mais de uma opção ([escolhida] = a opção que a pessoa tocou).
     */
    suspend fun adicionar(texto: String, apelido: String, escolhida: String? = null): Long {
        var codigo = texto.trim().replace(" ", "")
        if (codigo.isEmpty()) throw ConsultaException("Cole ou digite um código.")
        if (!codigo.startsWith("http", ignoreCase = true)) codigo = codigo.uppercase()

        var novo = PacoteEntity(codigo = codigo, apelido = apelido.trim(), transportadora = Lojas.SHOPEE)
        val chave = Samsung.chaveDoLink(codigo)
        when {
            chave != null -> {
                // Link "Acompanhe seu pedido" da loja Samsung: o código de verdade vem na primeira consulta.
                novo = novo.copy(
                    transportadora = Lojas.SAMSUNG,
                    chave = chave,
                    codigo = "Samsung",
                    link = Samsung.linkDaChave(chave),
                )
            }
            Correios.ehCodigo(codigo) -> novo = novo.copy(transportadora = Lojas.CORREIOS)
            escolhida == AzulCargo.TRANSPORTADORA ->
                novo = novo.copy(transportadora = AzulCargo.TRANSPORTADORA, link = AzulCargo.pagina(codigo))
            escolhida == null && AzulCargo.podeSer(codigo) -> {
                // Número só de dígitos: pode ser pedido levado pela Azul e também uma compra que já está na lista
                // (ex.: pedido Samsung entregue pela Azul) — pergunta qual.
                val todos = dao.todos().filter { it.codigo == codigo }
                throw EscolherTransportadora(
                    codigo,
                    azul = todos.firstOrNull { it.transportadora == AzulCargo.TRANSPORTADORA },
                    naLista = todos.filter { it.transportadora != AzulCargo.TRANSPORTADORA },
                )
            }
            codigo.startsWith("http", ignoreCase = true) ->
                throw ConsultaException(
                    "Ainda não reconheço esse link. Cole código da Shopee ou dos Correios, número do pedido da Azul Cargo ou link da Samsung.",
                )
        }
        val existentes = dao.todos()
        // O mesmo número pode existir como Samsung e como Azul: duplicado é mesmo código na mesma transportadora.
        if (existentes.any { (it.codigo == codigo && it.transportadora == novo.transportadora) || (chave != null && it.chave == chave) }) {
            throw ConsultaException("Essa encomenda já está na lista.")
        }
        val id = dao.inserir(novo)
        trava.withLock { consultar(novo.copy(id = id)) }
        sincronizarLogo()
        return id
    }

    /**
     * Links da Samsung gravados antes com a chave escapada ("%3D"): a página não achava o pedido. Refaz o link de
     * todo pacote Samsung com chave (como o PC faz ao abrir).
     */
    suspend fun corrigirLinksSamsung() = trava.withLock {
        for (p in dao.todos().filter { it.transportadora == Lojas.SAMSUNG && it.chave != null }) {
            val link = Samsung.linkDaChave(p.chave!!)
            if (p.link != link) dao.atualizar(p.copy(link = link))
        }
    }

    /** Consulta uma encomenda só (botão Atualizar do detalhe). */
    suspend fun atualizarUma(id: Long) {
        val p = dao.get(id) ?: return
        trava.withLock {
            // Compra de uma conta (Mercado Livre, Amazon…): lê só a página dessa loja, que traz as
            // compras dela de uma vez. As outras lojas e encomendas ficam como estão.
            if (lojas.daConta(p)) {
                val loja = lojas.lojaDe(p) ?: return@withLock
                lojas.so(loja, config.atual())
            } else {
                consultar(p)
            }
        }
        sincronizarLogo()
    }

    /**
     * Atualiza todas as encomendas em acompanhamento e gera um aviso para cada novidade
     * (como o AtualizarTudoAsync do PC). Devolve quantas tiveram novidade. [manual] = a pessoa pediu; as automáticas
     * não repetem se outra acabou de terminar (o alarme e o periódico caem juntos, e uma esperava a outra e lia
     * tudo de novo).
     */
    suspend fun atualizarTudo(manual: Boolean = true): Int {
        val novidades = mutableListOf<Pair<PacoteEntity, EventoEntity>>()
        trava.withLock {
            val c = config.atual()
            if (!manual && System.currentTimeMillis() - c.atualizadoEm in 0 until RECENTE) return 0
            // Antes das lojas: o que o PC já leu chega aqui (e vira aviso como qualquer novidade).
            val antesDaConta = dao.todos().filter { it.consultadoEm != null }.associate { p ->
                val ev = dao.eventos(p.id)
                p.id to (ev.map(::chaveEvento).toSet() to (ev.maxOfOrNull { it.quando } ?: Long.MIN_VALUE))
            }
            sincronizarSemTrava()
            // Foto do histórico antes de atualizar: o que aparecer de novo vira aviso
            // (compras recém-importadas ou consultadas pela primeira vez não).
            val antes = antesDaConta

            // Tudo ao mesmo tempo (como o PC): as lojas e a consulta de cada código avulso. Nada depende de outra
            // parte, então a atualização leva o tempo da mais lenta, não a soma.
            cronometrar("Tudo") {
                coroutineScope {
                    // Pedido da Samsung com link de rastreio: com a conta conectada, é consultado logo depois dela
                    // (ela pode trazer pedido novo, que senão ficaria sem histórico até a próxima atualização).
                    val samsungDepois = c.conectada(Loja.SAMSUNG)
                    fun daSamsung(p: PacoteEntity) = p.transportadora == Lojas.SAMSUNG && p.chave != null
                    launch {
                        lojas.todas(c, manual) { loja ->
                            if (loja != Loja.SAMSUNG) return@todas
                            val pedidos = dao.todos().filter { !it.arquivado && !it.entregue && daSamsung(it) }
                            cronometrar("Rastreio Samsung (${pedidos.size})") { coroutineScope { for (p in pedidos) launch { consultar(p) } } }
                        }
                    }
                    val avulsos = dao.todos().filter { !it.arquivado && !it.entregue && !lojas.daConta(it) && !(samsungDepois && daSamsung(it)) }
                    launch { cronometrar("Códigos avulsos (${avulsos.size})") { coroutineScope { for (p in avulsos) launch { consultar(p) } } } }
                }
            }
            config.atualizadoAgora()
            sincronizarSemTrava()

            for (p in dao.todos()) {
                val (chaves, ultimo) = antes[p.id] ?: continue
                val novos = dao.eventos(p.id)
                    .filter { it.quando >= ultimo && chaveEvento(it) !in chaves }
                    .sortedByDescending { it.quando }
                if (novos.isNotEmpty()) novidades += p to novos.first()
            }
        }

        val c = config.atual()
        val avisar = novidades.filter { (p, _) -> c.avisos.inclui(p) }
        if (avisar.size > 5) {
            avisos.avisar(
                "📦 ${avisar.size} encomendas com novidades",
                avisar.joinToString("\n") { (p, e) -> "${p.nome}: ${e.descricao}" },
                avisar.map { it.first.id },
            )
        } else {
            for ((p, e) in avisar) {
                avisos.avisar((if (p.entregue) "✅ " else "📦 ") + p.nome, e.descricao, listOf(p.id), arquivavel = p.entregue)
            }
        }
        return novidades.size
    }

    suspend fun renomear(id: Long, apelido: String) {
        val p = dao.get(id) ?: return
        dao.atualizar(p.copy(apelido = apelido.trim()))
        sincronizarLogo()
    }

    suspend fun arquivar(ids: List<Long>, arquivar: Boolean) {
        dao.arquivar(ids, arquivar)
        sincronizarLogo()
    }

    /** Exclui; compras das contas das lojas não voltam na próxima leitura (como os …Ignorados do PC). */
    suspend fun excluir(ids: List<Long>) {
        val todos = dao.todos().filter { it.id in ids }
        config.ignorar(todos.filter { lojas.daConta(it) || it.pedido != null }.flatMap { listOfNotNull(it.codigo, it.chave, it.pedido) })
        dao.excluir(ids)
        sincronizarLogo()
    }

    /** Consulta a loja/transportadora e salva (o ConsultarAsync do PC). Devolve o pacote salvo. */
    private suspend fun consultar(p: PacoteEntity): PacoteEntity {
        if (p.transportadora == Lojas.CORREIOS) {
            // Consultas contadas (PacoteVício): entregue não consulta mais, e cada código no máximo de hora em hora
            // (contando a leitura do PC, que chega pela conta). Sem chave não houve consulta: tenta de novo.
            if (p.finalizado) return p
            val ultima = p.consultadoEm
            if (ultima != null && p.erro != Correios.SEM_CHAVE && agora() - ultima in 0 until Correios.INTERVALO) return p
        }
        var n = p
        var eventos: List<Evento>? = null
        try {
            when {
                p.transportadora == Lojas.SAMSUNG && p.chave != null -> {
                    val r = Samsung.consultar(p.chave)
                    eventos = r.eventos
                    n = n.copy(
                        finalizado = r.entregue,
                        previsaoInicio = r.previsao,
                        previsaoFim = r.previsao,
                        codigo = r.codigo?.takeIf { it.isNotEmpty() } ?: n.codigo,
                        apelido = n.apelido.ifBlank { r.produto ?: "" },
                    )
                }
                p.transportadora == AzulCargo.TRANSPORTADORA -> {
                    val r = AzulCargo.consultar(p.codigo)
                    if (r.eventos.isEmpty()) {
                        n = n.copy(erro = "Ainda sem informação na Azul Cargo.", consultadoEm = agora())
                        dao.atualizar(n)
                        return n
                    }
                    eventos = r.eventos
                    n = n.copy(
                        // Os eventos sem hora podem ficar abaixo dos com hora: procura em todos.
                        finalizado = r.eventos.any { AzulCargo.entregue(it.descricao) },
                        link = AzulCargo.pagina(p.codigo),
                        apelido = n.apelido.ifBlank { r.awb?.let { "AWB $it" } ?: "" },
                    )
                }
                p.transportadora == Lojas.CORREIOS -> {
                    val chave = Cofre.abrir(config.atual().pacoteVicioChave)
                    if (chave.isEmpty()) throw ConsultaException(Correios.SEM_CHAVE)
                    val r = Correios.consultar(chave, p.codigo)
                    val lista = r.eventos
                    if (lista.isEmpty()) {
                        n = n.copy(erro = "Ainda sem informação nos Correios.", consultadoEm = agora())
                        dao.atualizar(n)
                        return n
                    }
                    eventos = lista
                    n = n.copy(finalizado = r.entregue)
                }
                else -> eventos = Shopee.consultar(p.codigo)
            }
            // Primeiro evento = pedido criado.
            n = n.copy(dataCompra = n.dataCompra ?: inicioDoDia(eventos.last().quando), erro = null)
        } catch (e: CancellationException) {
            throw e
        } catch (_: InterruptedIOException) {
            n = n.copy(erro = "A ${p.transportadora} não respondeu — tento de novo depois.")
        } catch (_: IOException) {
            n = n.copy(
                erro = if (p.transportadora == Lojas.CORREIOS) "Sem resposta do PacoteVício — tento de novo depois."
                else "Sem conexão com a ${p.transportadora} — tento de novo depois.",
            )
        } catch (e: ConsultaException) {
            n = n.copy(erro = e.message)
        } catch (_: Exception) {
            n = n.copy(erro = "Resposta inesperada da ${p.transportadora}.")
        }

        n = n.copy(consultadoEm = agora())
        if (eventos == null) {
            dao.atualizar(n)
        } else {
            n = n.copy(ultimoEvento = eventos.firstOrNull()?.descricao, ultimoEventoEm = eventos.firstOrNull()?.quando)
            dao.salvarComEventos(
                n,
                eventos.mapIndexed { i, e -> EventoEntity(pacoteId = n.id, posicao = i, quando = e.quando, descricao = e.descricao, semHora = e.semHora) },
            )
        }
        return n
    }

    private companion object {
        const val RECENTE = 5 * 60_000L
    }

    private fun agora() = System.currentTimeMillis()

    private fun inicioDoDia(millis: Long) =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Mesma chave do PC: minuto + descrição. */
    private fun chaveEvento(e: EventoEntity) = "${e.quando / 60_000}|${e.descricao.trim()}"
}

/** O número serve para mais de uma opção: a tela pergunta qual (o EscolherTransportadora do PC). */
class EscolherTransportadora(
    val codigo: String,
    /** O mesmo número já cadastrado como Azul Cargo (aí a opção só mostra). */
    val azul: PacoteEntity?,
    val naLista: List<PacoteEntity>,
) : Exception("Esse número é de qual opção?")
