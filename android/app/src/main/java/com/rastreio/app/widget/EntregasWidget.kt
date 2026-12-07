package com.rastreio.app.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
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
        val lista = proximas(app.container.pacotes.observarTodos().first())
        val atualizadoEm = app.container.config.atual().atualizadoEm
        val atualizando = AtualizacaoWorker.rodandoAgora(context)
        provideContent { Conteudo(context, lista, atualizadoEm, atualizando) }
    }

    companion object {
        /** Redesenha todos os widgets na tela (depois de atualizar, arquivar, excluir…). */
        suspend fun atualizar(context: Context) = EntregasWidget().updateAll(context)

        private val ORDEM = listOf(Etapa.SAIU, Etapa.RETIRAR, Etapa.PROBLEMA, Etapa.TRANSITO, Etapa.PREPARANDO, Etapa.CONSULTANDO)

        fun proximas(todos: List<PacoteEntity>): List<PacoteEntity> =
            todos.filter { !it.arquivado && !it.entregue }
                .sortedWith(compareBy<PacoteEntity> { ORDEM.indexOf(it.etapa) }.thenByDescending { it.ultimoEventoEm ?: 0L })

        private val FUNDO = Color(0xFF1F1A30)
        private val CARTAO = Color(0xFF312847)
        private val TEXTO = Color(0xFFECEAF4)
        private val SECUNDARIO = Color(0xFFA9A3BC)
        private val CIANO = Color(0xFF09F8E3)

        fun cor(e: Etapa): Color = when (e) {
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
            GlanceModifier.fillMaxSize().background(FUNDO).cornerRadius(20.dp).padding(12.dp),
        ) {
            Row(
                GlanceModifier.fillMaxWidth().clickable(actionStartActivity(abrirApp)),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "📦 Próximas entregas",
                    style = TextStyle(color = ColorProvider(TEXTO), fontSize = 15.sp, fontWeight = FontWeight.Bold),
                    modifier = GlanceModifier.defaultWeight(),
                )
                Text(
                    lista.size.toString(),
                    style = TextStyle(color = ColorProvider(CIANO), fontSize = 15.sp, fontWeight = FontWeight.Bold),
                )
                Spacer(GlanceModifier.width(10.dp))
                // Seta circular: atualiza na hora.
                Box(
                    GlanceModifier.size(32.dp).background(CARTAO).cornerRadius(16.dp)
                        .clickable(actionRunCallback<AtualizarAgora>()),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        ImageProvider(R.drawable.ic_widget_atualizar),
                        contentDescription = "Atualizar agora",
                        colorFilter = ColorFilter.tint(ColorProvider(if (atualizando) SECUNDARIO else CIANO)),
                        modifier = GlanceModifier.size(18.dp),
                    )
                }
            }
            Text(
                when {
                    atualizando -> "Atualizando…"
                    atualizadoEm > 0 -> "Atualizado ${Formatos.curto(atualizadoEm)}"
                    else -> ""
                },
                style = TextStyle(color = ColorProvider(SECUNDARIO), fontSize = 11.sp),
            )
            Spacer(GlanceModifier.height(8.dp))
            if (lista.isEmpty()) {
                Text(
                    "Nada a caminho no momento.",
                    style = TextStyle(color = ColorProvider(SECUNDARIO), fontSize = 13.sp),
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
                GlanceModifier.fillMaxWidth().background(CARTAO).cornerRadius(12.dp)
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
                        style = TextStyle(color = ColorProvider(TEXTO), fontSize = 14.sp, fontWeight = FontWeight.Medium),
                    )
                    Text(
                        etapa.texto.uppercase() + " · " + p.textoStatus,
                        maxLines = 1,
                        style = TextStyle(color = ColorProvider(cor(etapa)), fontSize = 12.sp),
                    )
                }
            }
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
