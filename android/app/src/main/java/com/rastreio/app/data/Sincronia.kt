package com.rastreio.app.data

import android.content.Context
import com.rastreio.app.data.fontes.Http
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteDao
import com.rastreio.app.data.local.PacoteEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import kotlin.math.abs

/**
 * Conta do Rastreio de Encomendas (usuário e senha): a lista de compras fica igual no celular e no PC (Sincronia.cs).
 * Cada compra tem dois blocos, cada um com a sua hora, e em cada um vale o mais recente: o que a pessoa muda (nome,
 * arquivada, excluída) e a última leitura que deu certo (rastreio). Os logins das lojas não vão: cada aparelho tem os seus.
 */
class Sincronia(
    context: Context,
    private val dao: PacoteDao,
    private val config: ConfiguracoesRepository,
    /** Compra que vem da conta de uma loja (excluída, não pode voltar na próxima leitura dela). */
    private val daConta: (PacoteEntity) -> Boolean,
) {
    private val arquivo = File(context.filesDir, "sincronia.json")
    private val _estado = MutableStateFlow(carregar())

    /** Para a tela: usuário, se está conectada, última rodada e o erro, se houver. */
    val estado: StateFlow<EstadoConta> = _estado

    private fun carregar(): EstadoConta =
        runCatching { JSON.decodeFromString<EstadoConta>(arquivo.readText()) }.getOrDefault(EstadoConta())

    private fun gravar(e: EstadoConta) {
        val tmp = File(arquivo.path + ".tmp")
        tmp.writeText(JSON.encodeToString(EstadoConta.serializer(), e))
        tmp.renameTo(arquivo)
        _estado.value = e
    }

    /** O servidor respondeu com erro (a mensagem já é para a pessoa). [acesso] = precisa entrar de novo. */
    class Recusa(mensagem: String, val acesso: Boolean = false) : IOException(mensagem)

    /** Entra (ou cria a conta). A lista começa do zero: a primeira rodada junta a deste celular com a da conta. */
    suspend fun entrar(usuario: String, senha: String, criar: Boolean) {
        val corpo = buildJsonObject {
            put("usuario", usuario)
            put("senha", senha)
            put("app", true)
            put("cadastro", CADASTRO)
        }
        val r = pedir(if (criar) "/api/conta" else "/api/entrar", corpo.toString(), null).jsonObject
        gravar(
            EstadoConta(
                usuario = r["usuario"]?.jsonPrimitive?.contentOrNull ?: usuario,
                acesso = Cofre.proteger(r["token"]!!.jsonPrimitive.content),
            ),
        )
    }

    /** Sai da conta neste celular (a lista daqui fica como está). */
    fun sair() = gravar(EstadoConta(usuario = _estado.value.usuario))

    private suspend fun pedir(rota: String, corpo: String, token: String?) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(SERVIDOR + rota).post(corpo.toRequestBody("application/json".toMediaType()))
            .apply { if (token != null) header("Authorization", "Bearer $token") }.build()
        val (codigo, texto) = try {
            Http.cliente.newCall(req).execute().use { it.code to it.body.string() }
        } catch (e: IOException) {
            throw Recusa("Sem conexão com o servidor da conta.")
        }
        val json = runCatching { Json.parseToJsonElement(texto) }.getOrNull()
            ?: throw Recusa("O servidor da conta respondeu $codigo.")
        if (codigo !in 200..299) {
            throw Recusa(
                (json as? JsonObject)?.get("erro")?.jsonPrimitive?.contentOrNull ?: "Erro no servidor.",
                acesso = codigo == 401 && token != null,
            )
        }
        json
    }

    /**
     * Uma rodada: manda o que mudou neste celular e grava o que mudou no servidor. Devolve quantas compras mudaram aqui.
     * Chamar com a trava das encomendas (a atualização não pode mexer na lista ao mesmo tempo).
     */
    suspend fun sincronizar(): Int {
        val e = _estado.value
        if (!e.conectada) return 0
        val token = Cofre.abrir(e.acesso)
        if (token.isEmpty()) {
            gravar(e.copy(acesso = "", erro = "Entre de novo com usuário e senha."))
            return 0
        }
        val ajustesAntes = ajustesLocais()
        val antes = dao.todos()
        val envio = montarEnvio(antes, e.marcas, primeira = e.desde == 0L, agora = System.currentTimeMillis()) { dao.eventos(it.id) }
        val resposta = try {
            val corpo = JSON.encodeToString(
                Pedido.serializer(),
                Pedido(e.desde, envio.compras, ajustesParaEnviar(ajustesAntes, e.marcasAjustes, System.currentTimeMillis())),
            )
            JSON.decodeFromJsonElement(Resposta.serializer(), pedir("/api/sync", corpo, token))
        } catch (r: Recusa) {
            gravar(e.copy(erro = r.message, acesso = if (r.acesso) "" else e.acesso))
            throw r
        }
        val atuais = dao.todos()
        val comLeitura = resposta.compras.filter { it.rastreio != null }.map { it.chave }.toSet()
        val eventosDaqui = atuais.filter { chaveDe(it) in comLeitura }.associate { it.id to dao.eventos(it.id) }
        val rodada = aplicar(resposta.compras, atuais, e.marcas, envio.fotos, envio.existiam, eventosDaqui)
        val excluidas = mutableListOf<PacoteEntity>()
        for (a in rodada.acoes) {
            when (a) {
                is Acao.Excluir -> excluidas += a.p
                is Acao.Gravar -> {
                    val id = if (a.p.id == 0L) dao.inserir(a.p) else a.p.id
                    val p = a.p.copy(id = id)
                    if (a.eventos == null) {
                        dao.atualizar(p)
                    } else {
                        dao.salvarComEventos(p, a.eventos.mapIndexed { i, ev -> ev.copy(pacoteId = id, posicao = i) })
                    }
                }
            }
        }
        if (excluidas.isNotEmpty()) {
            // Como a exclusão daqui: a leitura da conta da loja não traz de volta.
            config.ignorar(excluidas.filter { daConta(it) || it.pedido != null }.flatMap { listOfNotNull(it.codigo, it.chave, it.pedido) })
            dao.excluir(excluidas.map { it.id })
        }
        val remotos = ajustesRemotos(resposta.ajustes, ajustesAntes, ajustesLocais())
        remotos["intervalo"]?.toIntOrNull()?.let { min ->
            config.intervalo(Config.INTERVALOS.minBy { abs(it.first - min) }.first)
        }
        gravar(
            e.copy(
                desde = resposta.agora, ultimaEm = System.currentTimeMillis(), erro = null, marcas = rodada.marcas,
                marcasAjustes = e.marcasAjustes + resposta.ajustes.associate { it.nome to it.valor },
            ),
        )
        return rodada.acoes.size + remotos.size
    }

    /** Configurações que valem no PC e no celular (nome → valor; os mesmos nomes do PC). */
    private suspend fun ajustesLocais(): Map<String, String> =
        mapOf("intervalo" to config.atual().intervaloMinutos.toString())

    // ------------------------------------------------------------------ formato (igual ao do PC)

    @Serializable
    data class EstadoConta(
        val usuario: String = "",
        /** Acesso dado pelo servidor, protegido pelo [Cofre]. */
        val acesso: String = "",
        /** Hora do servidor na última rodada: na próxima, ele manda só o que mudou depois. */
        val desde: Long = 0,
        val ultimaEm: Long? = null,
        val erro: String? = null,
        /** Como cada compra estava no servidor na última rodada: o que estiver diferente aqui foi mudado neste celular. */
        val marcas: Map<String, Marca> = emptyMap(),
        /** Como cada configuração compartilhada estava no servidor na última rodada (nome → valor). */
        val marcasAjustes: Map<String, String> = emptyMap(),
    ) {
        val conectada: Boolean get() = acesso.isNotEmpty()
    }

    @Serializable
    data class Marca(
        val apelido: String = "",
        val arquivado: Boolean = false,
        val apagado: Boolean = false,
        val editadoEm: Long = 0,
        val rastreadoEm: Long = 0,
    )

    /** Bloco do rastreio. Datas em milissegundos. O PC manda também "linkEnvio" (Mercado Livre), que aqui não se usa. */
    @Serializable
    data class Bloco(
        val transportadora: String,
        val codigo: String,
        val chave: String? = null,
        val link: String? = null,
        val pedido: String? = null,
        val rastreio: String? = null,
        val linkRastreio: String? = null,
        val previsao: String? = null,
        val previsaoInicio: Long? = null,
        val previsaoFim: Long? = null,
        val dataCompra: Long? = null,
        val finalizado: Boolean = false,
        val aoVivo: Boolean = false,
        val eventos: List<EventoBloco> = emptyList(),
    )

    @Serializable
    data class EventoBloco(val quando: Long, val descricao: String, val semHora: Boolean = false)

    @Serializable
    data class Compra(
        val chave: String,
        val apelido: String = "",
        val arquivado: Boolean = false,
        val apagado: Boolean = false,
        val editadoEm: Long = 0,
        val rastreio: Bloco? = null,
        val rastreadoEm: Long = 0,
    )

    @Serializable
    private data class Pedido(val desde: Long, val compras: List<Compra>, val ajustes: List<Ajuste>)

    @Serializable
    data class Ajuste(val nome: String, val valor: String, val editadoEm: Long = 0)

    @Serializable
    private data class Resposta(val agora: Long, val compras: List<Compra>, val ajustes: List<Ajuste> = emptyList())

    data class Envio(val compras: List<Compra>, val fotos: Map<String, Pair<String, Boolean>>, val existiam: Set<String>)

    sealed interface Acao {
        data class Excluir(val p: PacoteEntity) : Acao

        /** Grava a compra (id 0 = nova); com [eventos], troca o histórico. */
        data class Gravar(val p: PacoteEntity, val eventos: List<EventoEntity>?) : Acao
    }

    data class Rodada(val acoes: List<Acao>, val marcas: Map<String, Marca>)

    companion object {
        /** Servidor (Cloudflare), o mesmo do PC. */
        const val SERVIDOR = "https://rastreio.avioes.workers.dev"

        /** Código que só os apps têm (o mesmo do wrangler.jsonc do servidor): quem só achou o endereço não cria conta. */
        private const val CADASTRO = "KfKSmdvRNGhUKLz6rGtpYqzN"

        private val JSON = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }

        /**
         * Configurações para mandar: as que estão diferentes de como o servidor tinha. A que nunca foi para a conta vai
         * com hora 1: se a conta já tem uma, a da conta vale (como no PC).
         */
        fun ajustesParaEnviar(locais: Map<String, String>, marcas: Map<String, String>, agora: Long) =
            locais.filter { (nome, valor) -> marcas[nome] != valor }
                .map { (nome, valor) -> Ajuste(nome, valor, if (nome in marcas) agora else 1) }

        /** As que mudaram no outro aparelho; se a pessoa mudou aqui enquanto o servidor respondia, a dela fica. */
        fun ajustesRemotos(remotos: List<Ajuste>, antes: Map<String, String>, agora: Map<String, String>) =
            remotos.filter { antes[it.nome] == agora[it.nome] && agora[it.nome] != it.valor }.associate { it.nome to it.valor }

        /** Uma compra é a mesma nos dois apps pela transportadora e pelo código (ou a chave, quando o código muda: Samsung). */
        fun chaveDe(p: PacoteEntity) = "${p.transportadora}|${p.chave?.takeIf { it.isNotEmpty() } ?: p.codigo}"

        /** Hora da última leitura que deu certo (com erro, a leitura daqui não vale para o outro aparelho). */
        fun rastreadoEm(p: PacoteEntity): Long = if (p.erro == null) p.consultadoEm ?: 0 else 0

        fun blocoDe(p: PacoteEntity, eventos: List<EventoEntity>) = Bloco(
            p.transportadora, p.codigo, p.chave, p.link, p.pedido, p.rastreio, p.linkRastreio, p.previsao, p.previsaoInicio,
            p.previsaoFim, p.dataCompra, p.finalizado, p.aoVivo, eventos.map { EventoBloco(it.quando, it.descricao, it.semHora) },
        )

        /** O que mudou neste aparelho desde a última rodada (o que difere da [marcas]), mais as excluídas daqui. */
        suspend fun montarEnvio(
            locais: List<PacoteEntity>,
            marcas: Map<String, Marca>,
            primeira: Boolean,
            agora: Long,
            eventos: suspend (PacoteEntity) -> List<EventoEntity>,
        ): Envio {
            val compras = mutableListOf<Compra>()
            val fotos = mutableMapOf<String, Pair<String, Boolean>>()
            for (p in locais) {
                val k = chaveDe(p)
                if (k in fotos) continue
                fotos[k] = p.apelido to p.arquivado
                val m = marcas[k]
                val editou = m == null || m.apagado || m.apelido != p.apelido || m.arquivado != p.arquivado
                val lida = rastreadoEm(p)
                val leu = m == null || lida > m.rastreadoEm
                if (!editou && !leu) continue
                // Na primeira rodada depois de entrar, o nome e o arquivado da conta valem mais que os daqui.
                val editadoEm = when {
                    !editou -> m!!.editadoEm
                    m == null && primeira -> 1
                    else -> agora
                }
                compras += Compra(k, p.apelido, p.arquivado, false, editadoEm, if (leu) blocoDe(p, eventos(p)) else null, if (leu) lida else 0)
            }
            for ((k, m) in marcas) if (!m.apagado && k !in fotos) compras += Compra(k, apagado = true, editadoEm = agora)
            return Envio(compras, fotos, fotos.keys.toSet())
        }

        /** Põe na compra a leitura feita no outro aparelho; devolve a compra e o histórico. */
        /**
         * O histórico que veio do outro aparelho, mais os passos que só este tem (pela descrição). Os dois leem a mesma
         * loja um pouco diferente: o status da lista de compras do ML ("Em preparação — Chegará …") entra com a hora em
         * que apareceu aqui. Se a leitura do outro apagasse esse passo, a próxima daqui o traria de novo e avisaria de novo.
         */
        fun juntarEventos(remotos: List<EventoBloco>, daqui: List<EventoEntity>): List<EventoBloco> {
            val nomes = remotos.map { it.descricao.trim() }.toSet()
            val extras = daqui.filter { it.descricao.trim() !in nomes }.distinctBy { it.descricao.trim() }
                .map { EventoBloco(it.quando, it.descricao, it.semHora) }
            return if (extras.isEmpty()) remotos else (remotos + extras).sortedByDescending { it.quando }
        }

        fun comBloco(
            p: PacoteEntity,
            bloco: Bloco,
            rastreadoEm: Long,
            daqui: List<EventoEntity> = emptyList(),
        ): Pair<PacoteEntity, List<EventoEntity>> {
            val b = bloco.copy(eventos = juntarEventos(bloco.eventos, daqui))
            val ev = b.eventos.mapIndexed { i, e -> EventoEntity(pacoteId = p.id, posicao = i, quando = e.quando, descricao = e.descricao, semHora = e.semHora) }
            return p.copy(
                codigo = b.codigo,
                chave = b.chave ?: p.chave,
                link = b.link ?: p.link,
                pedido = b.pedido ?: p.pedido,
                rastreio = b.rastreio ?: p.rastreio,
                linkRastreio = b.linkRastreio ?: p.linkRastreio,
                previsao = b.previsao,
                previsaoInicio = b.previsaoInicio,
                previsaoFim = b.previsaoFim,
                dataCompra = b.dataCompra ?: p.dataCompra,
                finalizado = b.finalizado,
                aoVivo = b.aoVivo,
                ultimoEvento = b.eventos.firstOrNull()?.descricao,
                ultimoEventoEm = b.eventos.firstOrNull()?.quando,
                consultadoEm = rastreadoEm,
                erro = null,
            ) to ev
        }

        /**
         * O que fazer com o que veio do servidor. [atuais]: a lista como está agora (a pessoa pode ter mexido enquanto o
         * servidor respondia: nesse caso a mudança dela fica e vai na próxima rodada). [fotos] e [existiam]: como estava ao mandar.
         */
        fun aplicar(
            remotas: List<Compra>,
            atuais: List<PacoteEntity>,
            marcas: Map<String, Marca>,
            fotos: Map<String, Pair<String, Boolean>>,
            existiam: Set<String>,
            /** Histórico de cada compra daqui (id → eventos), para não perder os passos que só este aparelho tem. */
            eventosDaqui: Map<Long, List<EventoEntity>> = emptyMap(),
        ): Rodada {
            val novas = marcas.toMutableMap()
            val acoes = mutableListOf<Acao>()
            val porChave = mutableMapOf<String, PacoteEntity>()
            for (p in atuais) porChave.putIfAbsent(chaveDe(p), p)
            for (c in remotas) {
                val p = porChave[c.chave]
                val antes = marcas[c.chave]
                novas[c.chave] = Marca(c.apelido, c.arquivado, c.apagado, c.editadoEm, c.rastreadoEm)
                if (c.apagado) {
                    if (p != null) {
                        acoes += Acao.Excluir(p)
                        porChave.remove(c.chave)
                    }
                    continue
                }
                if (p == null) {
                    when {
                        // Existia ao mandar e sumiu enquanto o servidor respondia: a pessoa excluiu agora; vai na próxima rodada.
                        c.chave in existiam -> novas[c.chave] = novas[c.chave]!!.copy(apagado = false)
                        c.rastreio == null -> novas.remove(c.chave)
                        else -> {
                            val base = PacoteEntity(codigo = c.rastreio.codigo, transportadora = c.rastreio.transportadora)
                            val (n, ev) = comBloco(base, c.rastreio, c.rastreadoEm)
                            val nova = n.copy(apelido = c.apelido, arquivado = c.arquivado)
                            acoes += Acao.Gravar(nova, ev)
                            porChave[c.chave] = nova
                        }
                    }
                    continue
                }
                val foto = fotos[c.chave] ?: ((antes?.apelido ?: p.apelido) to (antes?.arquivado ?: p.arquivado))
                val mexeuAgora = p.apelido != foto.first || p.arquivado != foto.second
                var n = p
                if (!mexeuAgora) n = n.copy(apelido = c.apelido, arquivado = c.arquivado)
                var ev: List<EventoEntity>? = null
                if (c.rastreio != null && c.rastreadoEm > rastreadoEm(p)) {
                    val (comLeitura, eventos) = comBloco(n, c.rastreio, c.rastreadoEm, eventosDaqui[p.id].orEmpty())
                    n = comLeitura
                    ev = eventos
                }
                if (n != p || ev != null) acoes += Acao.Gravar(n, ev)
            }
            return Rodada(acoes, novas)
        }
    }
}
