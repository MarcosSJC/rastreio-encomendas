package com.rastreio.app.ui

import android.app.Application
import androidx.compose.material3.SnackbarHostState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.rastreio.app.data.Config
import com.rastreio.app.data.Ordem
import com.rastreio.app.data.Tema
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.LembreteRetirada
import com.rastreio.app.modelo.entregue
import com.rastreio.app.ui.portaria.LembretesConteudo
import com.rastreio.app.ui.detalhe.DetalheConteudo
import com.rastreio.app.ui.lista.AcoesLista
import com.rastreio.app.ui.lista.EstadoLista
import com.rastreio.app.ui.lista.ListaConteudo
import com.rastreio.app.ui.theme.RastreioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config as Robo
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDateTime
import java.time.ZoneId

/** Desenha as telas com encomendas de exemplo: ./gradlew :app:testDebugUnitTest -Proborazzi */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Robo(application = Application::class, sdk = [35], qualifiers = "w400dp-h860dp-xxhdpi")
class PreviasTest {
    @get:Rule val compose = createComposeRule()

    private fun t(d: Int, h: Int, m: Int = 0) =
        LocalDateTime.of(2026, 12, d, h, m).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private val galaxy = PacoteEntity(
        id = 1, codigo = "BR2026118855", apelido = "Galaxy S26 Ultra", transportadora = "Samsung",
        link = "https://exemplo", previsaoInicio = t(11, 0), previsaoFim = t(11, 0), dataCompra = t(2, 0),
        ultimoEvento = "Chegada unidade entregadora - GRU Guarulhos SP", ultimoEventoEm = t(6, 9, 12), consultadoEm = t(6, 10),
    )
    private val pacotes = listOf(
        galaxy,
        PacoteEntity(
            id = 2, codigo = "BR263819274402Q", apelido = "Fone novo", transportadora = "Shopee",
            dataCompra = t(1, 0), ultimoEvento = "Pedido saiu para entrega", ultimoEventoEm = t(6, 8, 40), consultadoEm = t(6, 10),
        ),
        PacoteEntity(
            id = 3, codigo = "QB987654321BR", apelido = "Livro", transportadora = "Correios",
            dataCompra = t(28 - 27, 0), ultimoEvento = "Objeto em transferência - por favor aguarde - Curitiba PR",
            ultimoEventoEm = t(5, 18, 30), consultadoEm = t(6, 10),
        ),
        PacoteEntity(
            id = 4, codigo = "BR261122334455A", apelido = "Capinha", transportadora = "Shopee",
            dataCompra = t(29 - 28, 0), ultimoEvento = "Pedido entregue", ultimoEventoEm = t(5, 14, 2), consultadoEm = t(6, 10),
        ),
        PacoteEntity(
            id = 5, codigo = "AB123456789BR", apelido = "", transportadora = "Correios",
            erro = "Ainda sem informação nos Correios.", consultadoEm = t(6, 10),
        ),
    )

    private val nada = object : AcoesLista {
        override fun atualizar() {}
        override fun mostrarArquivados(v: Boolean) {}
        override fun alternarLoja(loja: String) {}
        override fun ordenar(o: Ordem) {}
        override fun arquivar(ps: List<PacoteEntity>, arquivar: Boolean) {}
        override fun naoArquivarAgora(ps: List<PacoteEntity>) {}
        override fun excluir(ps: List<PacoteEntity>) {}
        override fun renomear(p: PacoteEntity, apelido: String) {}
    }

    private fun estado() = EstadoLista(
        carregado = true,
        visiveis = pacotes,
        lojas = listOf("Correios", "Samsung", "Shopee"),
        entreguesParaArquivar = pacotes.filter { it.entregue },
        novidades = setOf(2L),
        avisosNaoLidos = 2,
        config = Config(atualizadoEm = t(6, 10), intervaloMinutos = 60, conectadas = setOf("SHOPEE", "AMAZON", "SAMSUNG")),
        portariaAguardando = 2,
    )

    private fun lista(tema: Tema, arquivo: String) {
        compose.setContent {
            RastreioTheme(tema = tema) {
                ListaConteudo(estado(), false, SnackbarHostState(), nada, {}, {}, {}, {}, {})
            }
        }
        compose.onRoot().captureRoboImage("build/previas/$arquivo")
    }

    @Test fun listaClara() = lista(Tema.CLARO, "1-lista.png")

    @Test fun listaEscura() = lista(Tema.ESCURO, "2-lista-escura.png")

    @Test fun detalhe() = detalhe(Tema.CLARO, "3-detalhe.png")

    @Test fun detalheEscuro() = detalhe(Tema.ESCURO, "4-detalhe-escuro.png")

    @Test fun horariosDeRetirada() {
        compose.setContent {
            RastreioTheme(tema = Tema.ESCURO) {
                LembretesConteudo(
                    lembretes = listOf(
                        LembreteRetirada("15:00", listOf(1, 2, 3, 4, 5, 6)),
                        LembreteRetirada("08:00", listOf(1, 2, 3, 4, 5, 6)),
                        LembreteRetirada("10:00", listOf(0)),
                    ),
                    soComEncomenda = true, portariaConectada = true,
                    aoIncluir = { _, _ -> }, aoApagar = {}, aoMudarSoComEncomenda = {}, aoFechar = {},
                )
            }
        }
        compose.onRoot().captureRoboImage("build/previas/5-horarios.png")
    }

    private fun detalhe(tema: Tema, arquivo: String) {
        val eventos = listOf(
            "Chegada unidade entregadora - GRU Guarulhos SP" to t(6, 9, 12),
            "Em transferência" to t(5, 22, 3),
            "Coletado pela transportadora" to t(4, 16, 45),
            "Nota fiscal emitida" to t(3, 11, 20),
            "Pedido em separação" to t(2, 15, 0),
            "Pedido aprovado" to t(2, 10, 31),
        ).mapIndexed { i, (d, q) -> EventoEntity(id = i + 1L, pacoteId = 1, posicao = i, quando = q, descricao = d) }
        compose.setContent {
            RastreioTheme(tema = tema) {
                DetalheConteudo(galaxy, eventos, false, SnackbarHostState(), {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
        compose.onRoot().captureRoboImage("build/previas/$arquivo")
    }
}
