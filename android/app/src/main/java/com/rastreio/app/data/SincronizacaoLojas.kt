package com.rastreio.app.data

import android.content.Context
import com.rastreio.app.data.conexoes.Amazon
import com.rastreio.app.data.conexoes.Cpro
import com.rastreio.app.data.conexoes.Datas
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.data.conexoes.MercadoLivre
import com.rastreio.app.data.conexoes.Navegador
import com.rastreio.app.data.conexoes.Rastreae
import com.rastreio.app.data.conexoes.SamsungConta
import com.rastreio.app.data.conexoes.ShopeeConta
import com.rastreio.app.data.conexoes.Ultrafarma
import com.rastreio.app.data.fontes.ConsultaException
import com.rastreio.app.data.fontes.Evento
import com.rastreio.app.data.fontes.Samsung
import com.rastreio.app.data.fontes.Shopee
import com.rastreio.app.data.fontes.VerificacaoException
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteDao
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.Lojas
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.nome
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.IOException
import java.time.LocalDate

/**
 * Traz as compras das contas conectadas para a lista (os Sincronizar…Async do MainForm do PC).
 * Cada loja é lida num navegador escondido com o login que o usuário fez na tela "Conectar".
 */
class SincronizacaoLojas(
    private val context: Context,
    private val dao: PacoteDao,
    private val config: ConfiguracoesRepository,
    private val avisos: AvisosRepository,
    private val portaria: PortariaRepository,
) {
    /** Compra que vem de uma conta: o histórico vem da loja, não da consulta pelo código. */
    fun daConta(p: PacoteEntity): Boolean =
        p.transportadora in setOf(MercadoLivre.TRANSPORTADORA, Amazon.TRANSPORTADORA, Ultrafarma.TRANSPORTADORA, Rastreae.TRANSPORTADORA) ||
            p.chave?.startsWith("shopee:") == true ||
            (p.transportadora == Lojas.SAMSUNG && p.chave == null)

    /**
     * Lê todas as lojas conectadas ao mesmo tempo (como o AtualizarTudoAsync do PC com Task.WhenAll): cada uma
     * tem o seu navegador escondido e só mexe nas compras dela, então o total é o tempo da mais lenta, não a soma.
     */
    suspend fun todas(c: Config, manual: Boolean, depois: suspend (Loja) -> Unit = {}) = coroutineScope {
        for (l in Loja.entries) {
            // Shopee e Rastreaê: mesmo com a conta desconectada, as compras delas na lista seguem pelo código.
            if (c.conectada(l) || l == Loja.SHOPEE || l == Loja.RASTREAE) launch {
                cronometrar(l.nome) { so(l, c, manual) }
                depois(l)
            }
        }
    }

    /** A loja de onde vem uma compra de conta (para o Atualizar do detalhe ler só ela). */
    fun lojaDe(p: PacoteEntity): Loja? = Loja.entries.firstOrNull { it != Loja.PORTARIA && daLoja(it, p) }
        ?: if (p.transportadora == Lojas.SAMSUNG && p.chave == null) Loja.SAMSUNG else null

    /** Lê só uma loja (Atualizar dentro de uma compra dela). */
    suspend fun so(loja: Loja, c: Config, manual: Boolean = true) {
        if (!c.conectada(loja)) {
            when (loja) {
                Loja.SHOPEE -> rastrearShopee(emptySet())
                Loja.RASTREAE -> loja(loja) { rastreaeSemLogin() }
                else -> Unit
            }
            return
        }
        when (loja) {
            Loja.PORTARIA -> loja(loja) { portaria(c) }
            Loja.SHOPEE -> shopee(c, manual)
            Loja.SAMSUNG -> loja(loja) { samsung(c) }
            Loja.MERCADO_LIVRE -> loja(loja) { mercadoLivre(c) }
            Loja.RASTREAE -> loja(loja) { rastreae(c) }
            Loja.AMAZON -> loja(loja) { amazon(c) }
            Loja.ULTRAFARMA -> loja(loja) { ultrafarma(c) }
        }
    }

    /** Lê uma loja; se der erro, marca as compras dela que ainda estão em andamento. */
    private suspend fun loja(loja: Loja, bloco: suspend () -> Unit) {
        try {
            bloco()
            // Leu de novo: a verificação (se havia) foi resolvida.
            config.verificar(loja, false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is VerificacaoException && config.verificar(loja, true)) {
                // Uma vez só: fica marcada na tela Lojas até a leitura voltar a dar certo.
                avisos.avisar(
                    "🛡️ ${loja.nome} pediu uma verificação",
                    "Toque para abrir a ${loja.nome} e fazer a verificação. Até lá o app não consegue ler as compras de lá.",
                    emptyList(),
                    loja = loja,
                )
            }
            val erro = when (e) {
                is ConsultaException -> e.message
                is IOException -> "Sem resposta da ${loja.nome} — tento de novo depois."
                else -> "Não consegui ler a ${loja.nome}: ${e.message}"
            }
            for (p in dao.todos().filter { daLoja(loja, it) && !it.finalizado && !it.arquivado }) dao.atualizar(p.copy(erro = erro))
            // A portaria não tem compras na lista: o erro aparece na tela dela.
            if (loja == Loja.PORTARIA) config.portariaLeitura(erro ?: "Não consegui ler o CPRO.")
        }
    }

    private fun daLoja(loja: Loja, p: PacoteEntity): Boolean = when (loja) {
        Loja.SHOPEE -> p.chave?.startsWith("shopee:") == true
        Loja.SAMSUNG -> p.transportadora == Lojas.SAMSUNG && p.pedido != null && p.chave == null
        Loja.AMAZON -> p.transportadora == Amazon.TRANSPORTADORA
        Loja.MERCADO_LIVRE -> p.transportadora == MercadoLivre.TRANSPORTADORA
        Loja.ULTRAFARMA -> p.transportadora == Ultrafarma.TRANSPORTADORA
        Loja.RASTREAE -> p.transportadora == Rastreae.TRANSPORTADORA
        Loja.PORTARIA -> false
    }

    /** Login expirou: a loja volta a "Conectar" e as compras dela mostram o aviso. */
    private suspend fun expirou(loja: Loja) {
        config.conectada(loja, false)
        config.verificar(loja, false)
        val erro = "Login da ${loja.nome} expirou — conecte de novo em Conectar lojas."
        for (p in dao.todos().filter { daLoja(loja, it) && !it.finalizado && !it.arquivado }) dao.atualizar(p.copy(erro = erro))
    }

    // ------------------------------------------------------------------ portaria (CPRO)

    private suspend fun portaria(c: Config) {
        var lidas = Navegador.usar(context) { Cpro.ler(this) } ?: run {
            config.conectada(Loja.PORTARIA, false)
            avisos.avisar("Portaria desconectada", "O login do CPRO expirou. Conecte de novo em Conectar lojas.", emptyList())
            return
        }
        // Excluídas pelo usuário não voltam.
        lidas = lidas.filter { it.chave !in c.portariaExcluidos }
        // Estava esperando na portaria e agora consta como retirada: avisa.
        val esperando = portaria.encomendas.value.filter { !it.retirado }.map { it.chave }.toSet()
        if (c.avisos != NivelAvisos.ENTREGAS) {
            for (r in lidas.filter { it.retirado && it.chave in esperando }) {
                avisos.avisar(
                    "✅ Encomenda retirada da portaria",
                    r.descricao + (r.retiradoPor?.takeIf { it.isNotBlank() }?.let { " — retirada por $it" } ?: ""),
                    emptyList(),
                )
            }
        }
        portaria.salvar(lidas)
        config.portariaLeitura(null)

        val novas = lidas.filter { !it.retirado && it.chave !in c.portariaAvisados }
        if (novas.isNotEmpty()) {
            config.portariaAvisados(novas.map { it.chave })
            avisos.avisar(
                "📬 Chegou encomenda na portaria",
                if (novas.size == 1) novas[0].descricao
                else "${novas.size} encomendas para retirar: " + novas.joinToString(" · ") { it.descricao },
                emptyList(),
            )
        }
    }

    // ------------------------------------------------------------------ Shopee

    private suspend fun shopee(c: Config, manual: Boolean) {
        // O andamento das compras que já têm código vem do rastreio público, sem entrar na conta.
        val rastreadas = rastrearShopee(emptySet())
        if (!ShopeeConta.horaDeLer(c.shopeeLidaEm, System.currentTimeMillis(), manual, Loja.SHOPEE.name in c.verificar)) {
            Log.i("Atualizacao", "Shopee: conta não lida agora (${rastreadas.size} pela SPX)")
            return
        }
        var quedas = 0
        loja(Loja.SHOPEE) {
            try {
                contaShopee(c, rastreadas)
            } catch (e: ShopeeConta.PediuLogin) {
                // Uma vez pode ser passageiro (o cookie do login continua aqui); duas seguidas, o login caiu mesmo.
                quedas = c.shopeeQuedas + 1
                Log.i("Atualizacao", "Shopee pediu login ($quedas)")
                if (quedas >= 2) expirou(Loja.SHOPEE) else throw e
            }
        }
        config.shopeeLida(quedas)
        // Se a conta falhou, as compras que a SPX acabou de atualizar não ficam com o erro do login.
        for (p in dao.todos().filter { it.chave in rastreadas && it.erro != null }) dao.atualizar(p.copy(erro = null))
        // Compra que acabou de chegar: já fica com o histórico da SPX, o mesmo das próximas atualizações.
        rastrearShopee(rastreadas)
    }

    /** Consulta na SPX as compras da conta em andamento, menos as de [menos]. Devolve as chaves das que deram certo. */
    private suspend fun rastrearShopee(menos: Set<String>): Set<String> {
        val certas = mutableSetOf<String>()
        for (p in dao.todos()) {
            val chave = p.chave ?: continue
            if (!chave.startsWith("shopee:") || chave in menos || p.arquivado || p.entregue) continue
            val eventos = try {
                Shopee.consultar(p.codigo)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                continue // entregue por outra transportadora ou a SPX fora do ar: fica com o que a conta mostra
            }
            val n = p.copy(erro = null, consultadoEm = System.currentTimeMillis())
            salvar(n.copy(finalizado = n.copy(ultimoEvento = eventos.first().descricao).entregue), eventos)
            certas += chave
        }
        return certas
    }

    private suspend fun contaShopee(c: Config, rastreadas: Set<String>) {
        val daConta = dao.todos().filter { it.chave?.startsWith("shopee:") == true }
        val compras = Navegador.usar(context) {
            ShopeeConta.lerCompras(this) { pedido ->
                val chave = ShopeeConta.chave(pedido)
                chave in c.ignorados || chave in rastreadas || daConta.any { it.chave == chave && it.finalizado }
            }
        } ?: return expirou(Loja.SHOPEE)
        val todos = dao.todos()
        val agora = System.currentTimeMillis()
        for (cp in compras) {
            val chave = ShopeeConta.chave(cp.pedido)
            val existente = daConta.firstOrNull { it.chave == chave }
            if (existente == null) {
                // Já está na lista (colado à mão) ou excluído: não duplica.
                if (cp.codigo in c.ignorados || todos.any { it.codigo.equals(cp.codigo, true) }) continue
                // Compra nova: só as do último mês.
                if (cp.dataCompra != null && cp.dataCompra.isBefore(LocalDate.now().minusDays(30))) continue
            }
            val p = existente
                ?: novo(PacoteEntity(codigo = cp.codigo, chave = chave, apelido = cp.titulo.orEmpty(), transportadora = Lojas.SHOPEE))
            salvar(
                p.copy(
                    codigo = cp.codigo,
                    link = ShopeeConta.linkDoPedido(cp.pedido),
                    dataCompra = cp.dataCompra?.let { Datas.millis(it) } ?: p.dataCompra,
                    finalizado = cp.finalizado,
                    erro = null,
                    consultadoEm = agora,
                ),
                cp.eventos.takeIf { it.isNotEmpty() },
            )
        }
    }

    // ------------------------------------------------------------------ Samsung

    private suspend fun samsung(c: Config) {
        val daConta = dao.todos().filter { it.transportadora == Lojas.SAMSUNG }
        val manter = daConta.filter { it.pedido != null && !it.finalizado }.mapNotNull { it.pedido }.toSet()
        val pedidos = Navegador.usar(context) { SamsungConta.ler(this, 30, manter) } ?: return expirou(Loja.SAMSUNG)
        val agora = System.currentTimeMillis()
        val lista = daConta.toMutableList()
        for (ped in pedidos) {
            if (ped.pedido in c.ignorados) continue
            val chave = ped.linkRastreio?.let(Samsung::chaveDoLink)
            // Mesmo pedido já na lista: pelo número do pedido, pelo código de rastreio ou pelo link do e-mail.
            val existente = lista.firstOrNull { it.pedido == ped.pedido }
                ?: lista.firstOrNull { ped.rastreio != null && it.codigo == ped.rastreio }
                ?: lista.firstOrNull { chave != null && it.chave == chave }
            if (existente == null && ped.cancelado) continue
            val p = existente
                ?: novo(PacoteEntity(transportadora = Lojas.SAMSUNG, codigo = ped.rastreio ?: "Pedido ${ped.pedido}")).also { lista += it }
            var n = p.copy(
                pedido = ped.pedido,
                apelido = p.apelido.ifBlank { ped.titulo },
                dataCompra = p.dataCompra ?: ped.data?.let { inicioDoDia(it) },
                codigo = ped.rastreio?.takeIf { p.codigo.startsWith("Pedido ") } ?: p.codigo,
            )
            n = if (chave != null) {
                n.copy(chave = n.chave ?: chave, link = n.link ?: Samsung.linkDaChave(chave))
            } else {
                n.copy(link = n.link ?: SamsungConta.PAGINA_PEDIDOS, linkRastreio = ped.linkRastreio ?: n.linkRastreio)
            }
            if (n.chave == null) {
                val fim = ped.entregue || ped.cancelado
                n = n.copy(
                    finalizado = fim,
                    previsaoInicio = if (fim) null else ped.previsao,
                    previsaoFim = if (fim) null else ped.previsao,
                    erro = null,
                    consultadoEm = agora,
                )
                salvar(n, ped.eventos.takeIf { it.isNotEmpty() })
            } else {
                // Com o link de rastreio, o histórico vem da consulta normal (logo depois).
                salvar(n, null)
            }
        }
    }

    // ------------------------------------------------------------------ Mercado Livre

    private suspend fun mercadoLivre(c: Config) = Navegador.usar(context) {
        val compras = MercadoLivre.lerCompras(this) ?: return@usar expirou(Loja.MERCADO_LIVRE)
        val doMl = dao.todos().filter { it.transportadora == MercadoLivre.TRANSPORTADORA }.toMutableList()
        val agora = System.currentTimeMillis()
        for (cp in compras) {
            val codigo = "ML ${cp.id}"
            if (codigo in c.ignorados) continue
            val p0 = doMl.firstOrNull { it.codigo == codigo }
                ?: novo(PacoteEntity(codigo = codigo, apelido = cp.titulo, transportadora = MercadoLivre.TRANSPORTADORA)).also { doMl += it }
            val texto = listOf(cp.status, cp.previsao).filter { it.isNotEmpty() }.joinToString(" — ")
            val eventos = eventosDe(p0).toMutableList()
            // Um status já registrado não volta como novidade (senão ele avisa de novo a cada atualização).
            if (texto.isNotEmpty() && eventos.none { it.descricao == texto }) eventos.add(0, Evento(agora, texto))
            val (ini, fim) = Datas.previsao(cp.previsao)
            val p = p0.copy(
                link = cp.link ?: p0.link,
                previsao = cp.previsao,
                previsaoInicio = ini?.let { Datas.millis(it) },
                previsaoFim = fim?.let { Datas.millis(it) },
                finalizado = false,
                erro = null,
                consultadoEm = agora,
            )
            val id = p.id
            doMl[doMl.indexOfFirst { it.id == id }] = p
            salvar(p, eventos)
        }

        // Data da compra: lida uma vez na página do pedido.
        for (p in doMl.filter { it.dataCompra == null && it.link != null && !it.finalizado }) {
            val data = runCatching { Datas.dataCompraMl(MercadoLivre.textoDaPagina(this, p.link!!)) }.getOrNull() ?: continue
            dao.get(p.id)?.let { dao.atualizar(it.copy(dataCompra = Datas.millis(data))) }
        }

        // Etapas com data e hora reais (página do envio), como no PC; se a página não trouxer, fica o status
        // lido da lista.
        val ativosMl = compras.map { "ML ${it.id}" }.toSet()
        for (p in doMl.filter { it.link != null && !it.finalizado && it.codigo in ativosMl }) {
            val envio = runCatching { MercadoLivre.envio(this, p.link!!) }.getOrNull() ?: continue
            val atual = dao.get(p.id) ?: continue
            if (envio.aoVivo && !atual.aoVivo) {
                avisos.avisar("🚚 Entregador a caminho — ${atual.nome}", "Abra a compra e toque em Ver ao vivo para acompanhar no mapa.", listOf(atual.id))
            }
            val n = atual.copy(aoVivo = envio.aoVivo)
            salvar(n, if (envio.etapas.isEmpty()) null else MercadoLivre.juntarEtapas(envio.etapas, eventosDe(atual)))
        }

        // Compras que saíram da lista "em andamento" foram concluídas (entregues, canceladas ou devolvidas).
        val ativos = compras.map { "ML ${it.id}" }.toSet()
        for (p in doMl.filter { !it.finalizado && it.codigo !in ativos }) {
            val atual = dao.get(p.id) ?: continue
            salvar(atual.copy(finalizado = true, erro = null, aoVivo = false), listOf(Evento(agora, "Entregue / concluída no Mercado Livre")) + eventosDe(atual))
        }
    }

    // ------------------------------------------------------------------ Rastreaê

    private suspend fun rastreae(c: Config) {
        val deLa = dao.todos().filter { it.transportadora == Rastreae.TRANSPORTADORA }.toMutableList()
        val prontas = deLa.filter { it.finalizado && dao.eventos(it.id).size > 1 }.map { it.codigo }.toSet()
        val encomendas = Navegador.usar(context) { Rastreae.lerEncomendas(this) { it in prontas } } ?: run {
            expirou(Loja.RASTREAE)
            return rastreaeSemLogin()
        }
        val agora = System.currentTimeMillis()
        for (e in encomendas) {
            if (e.codigo in c.ignorados) continue
            val p = deLa.firstOrNull { it.codigo == e.codigo }
                ?: novo(
                    PacoteEntity(
                        codigo = e.codigo, transportadora = Rastreae.TRANSPORTADORA,
                        apelido = e.titulo ?: e.loja ?: "", link = Rastreae.paginaResultado(e.codigo),
                    ),
                ).also { deLa += it }
            if (e.codigo in prontas && e.eventos.isEmpty()) {
                // Já finalizada e com histórico: só confere se nada mudou.
                if (p.finalizado == Rastreae.entregue(e.situacao)) continue
            }
            var eventos = e.eventos
            if (eventos.isEmpty()) {
                eventos = eventosDe(p)
                val s = Rastreae.textoSituacao(e.situacao)
                if (s.isNotEmpty() && (eventos.isEmpty() || eventos[0].descricao != s)) eventos = listOf(Evento(agora, s)) + eventos
            }
            salvar(
                p.copy(
                    apelido = p.apelido.ifBlank { e.titulo.orEmpty() },
                    previsaoInicio = e.previsao,
                    previsaoFim = e.previsao,
                    finalizado = Rastreae.entregue(e.situacao),
                    dataCompra = p.dataCompra ?: eventos.lastOrNull()?.quando?.let { inicioDoDia(it) },
                    erro = null,
                    consultadoEm = agora,
                ),
                eventos,
            )
        }
    }

    /** Conta desconectada: as encomendas dela em andamento seguem pelo código, na página pública do Rastreaê. */
    private suspend fun rastreaeSemLogin() {
        val abertas = dao.todos().filter { it.transportadora == Rastreae.TRANSPORTADORA && !it.arquivado && !it.finalizado }
        if (abertas.isEmpty()) return
        val lidas = Navegador.usar(context) { Rastreae.lerPorCodigo(this, abertas.map { it.codigo }) }.associateBy { it.codigo }
        for (p in abertas) {
            val e = lidas[p.codigo]
            if (e == null) {
                dao.atualizar(p.copy(erro = "O Rastreaê não mostrou essa encomenda agora — tento de novo depois."))
                continue
            }
            salvar(
                p.copy(
                    previsaoInicio = e.previsao ?: p.previsaoInicio,
                    previsaoFim = e.previsao ?: p.previsaoFim,
                    finalizado = Rastreae.entregue(e.situacao),
                    dataCompra = p.dataCompra ?: inicioDoDia(e.eventos.last().quando),
                    erro = null,
                    consultadoEm = System.currentTimeMillis(),
                ),
                e.eventos,
            )
        }
    }

    // ------------------------------------------------------------------ Amazon

    private suspend fun amazon(c: Config) = Navegador.usar(context) {
        val envios = Amazon.lerEnvios(this) ?: return@usar expirou(Loja.AMAZON)
        if (envios.isEmpty()) return@usar
        val deLa = dao.todos().filter { it.transportadora == Amazon.TRANSPORTADORA }.toMutableList()
        val agora = System.currentTimeMillis()
        for (e in envios) {
            if (e.codigo in c.ignorados) continue
            val existente = deLa.firstOrNull { it.codigo == e.codigo }
            // Pedidos novos: só os do último mês (a página de pedidos mostra muita coisa antiga).
            if (existente == null && e.dataCompra != null && e.dataCompra.isBefore(LocalDate.now().minusDays(30))) continue
            val p0 = existente
                ?: novo(PacoteEntity(codigo = e.codigo, apelido = e.titulo, transportadora = Amazon.TRANSPORTADORA)).also { deLa += it }
            var p = p0.copy(
                apelido = p0.apelido.ifBlank { e.titulo },
                dataCompra = p0.dataCompra ?: e.dataCompra?.let { Datas.millis(it) },
                link = e.link ?: p0.link ?: Amazon.PAGINA_PEDIDOS,
                erro = null,
                consultadoEm = agora,
            )
            var eventos = eventosDe(p)
            // Já finalizado e com histórico: não precisa abrir o rastreio de novo.
            if (p.finalizado && eventos.size > 1) {
                salvar(p, null)
                continue
            }
            val r = e.link?.let { link -> runCatching { Amazon.rastrear(this, link) }.getOrNull() }
            if (r != null && r.eventos.isNotEmpty()) eventos = r.eventos
            // "Código de rastreamento: TBR123456789" — é o que a portaria anota no pacote.
            val codTransportadora = r?.transportadora?.let { Regex("\\b[A-Z]{2,4}\\d{8,}[A-Z]{0,2}\\b").find(it)?.value }
            if (codTransportadora != null) p = p.copy(rastreio = codTransportadora)
            val status = r?.status ?: e.status
            if (status.isNotEmpty() && (eventos.isEmpty() || ((r == null || r.eventos.isEmpty()) && eventos[0].descricao != status))) {
                // Cancelado sem rastreio: data do pedido (não a hora da consulta).
                val compra = p.dataCompra
                val quando = if (r == null && Amazon.final(status) && compra != null) compra else agora
                eventos = listOf(Evento(quando, status)) + eventos
            }
            val previsao = r?.previsao ?: if (Amazon.final(status)) null else status
            val (ini, fim) = Datas.previsao(previsao)
            salvar(
                p.copy(
                    previsao = null,
                    previsaoInicio = ini?.let { Datas.millis(it) },
                    previsaoFim = fim?.let { Datas.millis(it) },
                    finalizado = Amazon.final(status) || Amazon.final(e.status),
                ),
                eventos,
            )
        }
    }

    // ------------------------------------------------------------------ Ultrafarma

    private suspend fun ultrafarma(c: Config) = Navegador.usar(context) {
        val pedidos = Ultrafarma.lerPedidos(this) ?: return@usar expirou(Loja.ULTRAFARMA)
        val deLa = dao.todos().filter { it.transportadora == Ultrafarma.TRANSPORTADORA }.toMutableList()
        val agora = System.currentTimeMillis()
        for (e in pedidos) {
            val codigo = "UF ${e.numero}"
            if (codigo in c.ignorados) continue
            val existente = deLa.firstOrNull { it.codigo == codigo }
            // Pedidos novos: só os do último mês.
            if (existente == null && e.data != null && e.data.toLocalDate().isBefore(LocalDate.now().minusDays(30))) continue
            val p0 = existente
                ?: novo(PacoteEntity(codigo = codigo, transportadora = Ultrafarma.TRANSPORTADORA)).also { deLa += it }
            var p = p0.copy(
                dataCompra = p0.dataCompra ?: e.data?.let { Datas.millis(it.toLocalDate()) },
                link = e.link,
                erro = null,
                consultadoEm = agora,
            )
            var eventos = eventosDe(p)
            // Já entregue e com as etapas lidas: não precisa abrir o pedido de novo.
            if (p.finalizado && eventos.size > 1 && p.apelido.isNotEmpty()) {
                salvar(p, null)
                continue
            }
            val d = runCatching { Ultrafarma.detalhar(this, e.link) }.getOrNull()
            if (d != null) {
                if (d.eventos.isNotEmpty()) eventos = d.eventos
                p = p.copy(apelido = p.apelido.ifBlank { d.titulo }, linkRastreio = d.rastrear ?: p.linkRastreio)
            }
            if (e.status.isNotEmpty() && (eventos.isEmpty() || ((d == null || d.eventos.isEmpty()) && eventos[0].descricao != e.status))) {
                eventos = listOf(Evento(agora, e.status)) + eventos
            }
            salvar(
                p.copy(finalizado = Ultrafarma.final(e.status) || (eventos.isNotEmpty() && Ultrafarma.final(eventos[0].descricao))),
                eventos,
            )
        }
    }

    // ------------------------------------------------------------------ banco

    private suspend fun novo(p: PacoteEntity): PacoteEntity = p.copy(id = dao.inserir(p))

    private suspend fun eventosDe(p: PacoteEntity): List<Evento> =
        if (p.id == 0L) emptyList() else dao.eventos(p.id).map { Evento(it.quando, it.descricao, it.semHora) }

    /** Salva o pacote; com [eventos], troca o histórico (e o último evento mostrado na lista). */
    private suspend fun salvar(p: PacoteEntity, eventos: List<Evento>?) {
        if (eventos == null) {
            dao.atualizar(p)
            return
        }
        val n = p.copy(ultimoEvento = eventos.firstOrNull()?.descricao, ultimoEventoEm = eventos.firstOrNull()?.quando)
        dao.salvarComEventos(
            n,
            eventos.mapIndexed { i, e -> EventoEntity(pacoteId = n.id, posicao = i, quando = e.quando, descricao = e.descricao, semHora = e.semHora) },
        )
    }

    private fun inicioDoDia(millis: Long) =
        Datas.millis(java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate())
}

/** Roda [bloco] e anota no registro quanto tempo levou (para comparar as partes da atualização). */
internal suspend fun <T> cronometrar(parte: String, bloco: suspend () -> T): T {
    val inicio = System.currentTimeMillis()
    try {
        return bloco()
    } finally {
        Log.i("Atualizacao", "$parte: ${System.currentTimeMillis() - inicio} ms")
    }
}
