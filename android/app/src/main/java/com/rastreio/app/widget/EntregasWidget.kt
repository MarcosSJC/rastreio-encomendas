package com.rastreio.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import com.rastreio.app.data.Icones
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.glance.ColorFilter
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import com.rastreio.app.MainActivity
import com.rastreio.app.R
import com.rastreio.app.ui.comum.Formatos
import com.rastreio.app.work.AtualizacaoWorker
import com.rastreio.app.RastreioApp
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.Etapa
import com.rastreio.app.modelo.Lojas
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.etapa
import com.rastreio.app.modelo.nome
import com.rastreio.app.modelo.textoStatus
import kotlinx.coroutines.flow.first

/** Widget "Próximas entregas": o que está a caminho, com o que chega primeiro no topo. */
class EntregasWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as RastreioApp
        val lista0 = proximas(app.container.pacotes.observarTodos().first())
        val config0 = app.container.config.atual()
        val atualizando0 = AtualizacaoWorker.rodandoAgora(context)
        provideContent {
            // Acompanha ao vivo: o widget fica aberto um tempo e só remonta o conteúdo, sem ler os dados de novo.
            // Lidos só uma vez, o "Atualizando…" do botão e o horário novo não apareciam.
            val todos by remember { app.container.pacotes.observarTodos() }.collectAsState(null)
            val config by remember { app.container.config.config }.collectAsState(config0)
            val atualizando by remember { AtualizacaoWorker.rodandoAgoraFlow(context) }.collectAsState(atualizando0)
            Conteudo(context, todos?.let(::proximas) ?: lista0, config.atualizadoEm, atualizando)
        }
    }

    companion object {
        /** Redesenha todos os widgets na tela (depois de atualizar, arquivar, excluir…). */
        suspend fun atualizar(context: Context) = EntregasWidget().updateAll(context)

        private val ORDEM = listOf(Etapa.SAIU, Etapa.RETIRAR, Etapa.PROBLEMA, Etapa.TRANSITO, Etapa.PREPARANDO, Etapa.CONSULTANDO)

        fun proximas(todos: List<PacoteEntity>): List<PacoteEntity> =
            todos.filter { !it.arquivado && !it.entregue }
                .sortedWith(compareBy<PacoteEntity> { ORDEM.indexOf(it.etapa) }.thenByDescending { it.ultimoEventoEm ?: 0L })

    }

    /** Cores do degradê "Noite": texto branco e linhas de vidro translúcido por cima do fundo. */
    private object Cores {
        val texto = ColorProvider(Color.White)
        val secundario = ColorProvider(Color(0xC7FFFFFF))
        val status = ColorProvider(Color(0xD9FFFFFF))
        val vidro = Color(0x17FFFFFF)
        val botao = Color(0x38FFFFFF)
        val destaque = ColorProvider(Color(0xFF5EEAD4))
        val pilula = Color(0x1FFFFFFF)
        val hoje = Color(0xFFFBBF24)
        val textoHoje = ColorProvider(Color(0xFF633806))

        fun etapa(e: Etapa): Color = when (e) {
            Etapa.ENTREGUE -> Color(0xFF4ADE80)
            Etapa.SAIU -> Color(0xFFFBBF24)
            Etapa.RETIRAR -> Color(0xFFC084FC)
            Etapa.TRANSITO -> Color(0xFF60A5FA)
            Etapa.PREPARANDO -> Color(0xFFA5A1B8)
            Etapa.PROBLEMA -> Color(0xFFF87171)
            Etapa.CONSULTANDO -> Color(0xFF7E7894)
        }
    }

    @Composable
    private fun Conteudo(context: Context, lista: List<PacoteEntity>, atualizadoEm: Long, atualizando: Boolean) {
        val abrirApp = Intent(context, MainActivity::class.java)
        Column(
            GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_fundo_noite)).cornerRadius(24.dp).padding(14.dp),
        ) {
            // O toque que abre o app fica só no título: na linha inteira ele "engolia" o toque do botão
            // de atualizar (abria o app em vez de atualizar).
            Row(
                GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(GlanceModifier.defaultWeight().clickable(actionStartActivity(abrirApp))) {
                    Text(
                        "Próximas entregas",
                        style = TextStyle(color = Cores.texto, fontSize = 16.sp, fontWeight = FontWeight.Bold),
                    )
                    Text(
                        when {
                            atualizando -> "Atualizando…"
                            atualizadoEm > 0 -> "${lista.size} a caminho · atualizado ${Formatos.curto(atualizadoEm)}"
                            else -> "${lista.size} a caminho"
                        },
                        style = TextStyle(color = Cores.secundario, fontSize = 11.sp),
                    )
                }
                // Seta circular: atualiza na hora.
                Box(
                    GlanceModifier.size(32.dp).background(Cores.botao).cornerRadius(16.dp)
                        .clickable(actionRunCallback<AtualizarAgora>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        ImageProvider(R.drawable.ic_widget_atualizar),
                        contentDescription = "Atualizar agora",
                        colorFilter = ColorFilter.tint(if (atualizando) Cores.secundario else Cores.destaque),
                        modifier = GlanceModifier.size(18.dp),
                    )
                }
            }
            Spacer(GlanceModifier.height(8.dp))
            if (lista.isEmpty()) {
                Text(
                    "Nada a caminho no momento.",
                    style = TextStyle(color = Cores.secundario, fontSize = 13.sp),
                    modifier = GlanceModifier.clickable(actionStartActivity(abrirApp)),
                )
            } else {
                LazyColumn {
                    items(lista, itemId = { it.id }) { p -> Linha(context, p) }
                }
            }
        }
    }

    @Composable
    private fun Linha(context: Context, p: PacoteEntity) {
        val abrir = Intent(context, MainActivity::class.java)
            .setAction("pacote-${p.id}") // intents diferentes por pedido
            .putExtra(MainActivity.EXTRA_PACOTE, p.id)
        val etapa = p.etapa
        val selo = Lojas.selo(p.transportadora)
        Column(GlanceModifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Row(
                GlanceModifier.fillMaxWidth().background(Cores.vidro).cornerRadius(14.dp)
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .clickable(actionStartActivity(abrir)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val icone = Icones.icone(p.transportadora)
                if (icone != null) {
                    Image(
                        ImageProvider(icone),
                        contentDescription = p.transportadora,
                        contentScale = ContentScale.Fit,
                        modifier = GlanceModifier.size(28.dp).background(Color.White).cornerRadius(8.dp),
                    )
                } else {
                    Box(
                        GlanceModifier.size(28.dp).background(selo.fundo).cornerRadius(8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(selo.sigla, style = TextStyle(color = ColorProvider(selo.texto), fontSize = 13.sp, fontWeight = FontWeight.Bold))
                    }
                }
                Spacer(GlanceModifier.width(10.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Text(
                        p.nome,
                        maxLines = 1,
                        style = TextStyle(color = Cores.texto, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    )
                    // Bolinha na cor da etapa + último status.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(GlanceModifier.size(7.dp).background(Cores.etapa(etapa)).cornerRadius(4.dp)) {}
                        Spacer(GlanceModifier.width(5.dp))
                        Text(p.textoStatus, maxLines = 1, style = TextStyle(color = Cores.status, fontSize = 12.sp))
                    }
                }
                val quando = quando(p)
                if (quando != null) {
                    Spacer(GlanceModifier.width(8.dp))
                    val ehHoje = quando == "hoje"
                    Box(
                        GlanceModifier.background(if (ehHoje) Cores.hoje else Cores.pilula).cornerRadius(10.dp)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text(
                            quando,
                            style = TextStyle(color = if (ehHoje) Cores.textoHoje else Cores.texto, fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
        }
    }

    /** Previsão curta para a pílula: "hoje", "amanhã" ou "dd/mm" (o último dia da faixa); null se não há. */
    private fun quando(p: PacoteEntity): String? {
        if (p.etapa == Etapa.SAIU) return "hoje"
        val fim = p.previsaoFim ?: p.previsaoInicio ?: return null
        val dia = java.time.Instant.ofEpochMilli(fim).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val hoje = java.time.LocalDate.now()
        return when {
            dia.isBefore(hoje) -> null
            dia == hoje -> "hoje"
            dia == hoje.plusDays(1) -> "amanhã"
            else -> dia.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM"))
        }
    }
}

/** Toque na seta: pede a atualização e mostra "Atualizando…" até terminar. */
class AtualizarAgora : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        AtualizacaoWorker.rodarAgora(context)
        EntregasWidget.atualizar(context)
    }
}

class EntregasWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = EntregasWidget()
}
