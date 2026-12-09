package com.rastreio.app.ui.portaria

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rastreio.app.data.conexoes.EncomendaPortaria
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.data.conexoes.Navegador
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

private val FORMATO = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

/** Encomendas que chegaram na portaria do condomínio (a tela "Portaria" do PC). */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PortariaScreen(aoVoltar: () -> Unit, aoConectar: () -> Unit, aoAbrirHorarios: () -> Unit) {
    val c = appContainer()
    val encomendas by c.portaria.encomendas.collectAsState()
    val config by c.config.config.collectAsState(initial = null)
    val escopo = rememberCoroutineScope()
    var soAguardando by remember { mutableStateOf(true) }
    var excluindo by remember { mutableStateOf<EncomendaPortaria?>(null) }
    var desconectando by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("📬 Portaria") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
            )
        },
    ) { padding ->
        val conectada = config?.conectada(Loja.PORTARIA) == true
        val lista = encomendas
            .filter { !soAguardando || !it.retirado }
            .sortedByDescending { it.recebidoEm }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!conectada) {
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "Conecte o CPRO (site da administradora do condomínio) para ver as encomendas que chegaram na portaria " +
                                "e ser avisado quando chegar alguma.",
                            textAlign = TextAlign.Center,
                        )
                        Button(onClick = aoConectar, modifier = Modifier.padding(top = 12.dp)) { Text("Conectar portaria") }
                    }
                }
            }
            if (conectada) {
                item { SituacaoCpro(config?.portariaLidaEm ?: 0, config?.portariaErro, aoConectar, aoDesconectar = { desconectando = true }) }
            }
            item {
                // Mesmo padrão dos botões de cima da lista (Lojas, Portaria).
                Button(
                    onClick = aoAbrirHorarios,
                    shape = RoundedCornerShape(16.dp),
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 3.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    Text(
                        "⏰ Horários de retirada (${config?.lembretes?.size ?: 0})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            item {
                Box(Modifier.fillMaxWidth()) {
                    FilterChip(
                        selected = soAguardando,
                        onClick = { soAguardando = !soAguardando },
                        label = { Text("Só as que aguardam retirada (${encomendas.count { !it.retirado }})") },
                    )
                }
            }
            if (lista.isEmpty()) {
                item {
                    Text(
                        if (soAguardando) "Nada esperando na portaria." else "Nenhuma encomenda registrada.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(24.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            items(lista, key = { it.chave }) { e ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .combinedClickable(onClick = {}, onLongClick = { excluindo = e }),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            (if (e.retirado) "✅ " else "📬 ") + e.descricao.ifBlank { "Encomenda" },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Recebida em ${e.recebidoEm.format(FORMATO)}" + (e.porteiro?.let { " por $it" } ?: ""),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        e.destinatario?.let { Text("Para: $it", style = MaterialTheme.typography.bodySmall) }
                        Text(
                            if (e.retirado) {
                                "Retirada" + (e.baixaEm?.let { " em ${it.format(FORMATO)}" } ?: "") + (e.retiradoPor?.let { " por $it" } ?: "")
                            } else {
                                "Aguardando retirada"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (e.retirado) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }

    if (desconectando) {
        AlertDialog(
            onDismissRequest = { desconectando = false },
            title = { Text("Desconectar a portaria?") },
            text = { Text("O app sai da sua conta do CPRO e para de ler a portaria. As encomendas que já estão aqui continuam.") },
            confirmButton = {
                TextButton(onClick = {
                    escopo.launch {
                        c.config.conectada(Loja.PORTARIA, false)
                        Navegador.sair(Loja.PORTARIA)
                    }
                    desconectando = false
                }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { desconectando = false }) { Text("Cancelar") } },
        )
    }

    excluindo?.let { e ->
        AlertDialog(
            onDismissRequest = { excluindo = null },
            title = { Text("Excluir \"${e.descricao}\" da lista da portaria?") },
            text = { Text("Isso só tira do app; no CPRO continua igual.") },
            confirmButton = {
                TextButton(onClick = {
                    escopo.launch {
                        c.config.portariaExcluir(listOf(e.chave))
                        c.portaria.salvar(encomendas.filter { it.chave != e.chave })
                    }
                    excluindo = null
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { excluindo = null }) { Text("Cancelar") } },
        )
    }
}

/** Situação da conexão com o CPRO: lida há pouco, ou o erro da última leitura (com Reconectar e Desconectar). */
@Composable
private fun SituacaoCpro(lidaEm: Long, erro: String?, aoConectar: () -> Unit, aoDesconectar: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("CPRO (portaria)", style = MaterialTheme.typography.titleSmall)
                if (erro != null) {
                    Text("⚠ $erro", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                } else {
                    Text("✔ Conectado", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                }
                Text(
                    if (lidaEm > 0) "Última leitura certa: ${quando(lidaEm)}" else "Ainda não leu — toque em atualizar na lista.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                if (erro != null) TextButton(onClick = aoConectar) { Text("Reconectar") }
                OutlinedButton(onClick = aoDesconectar) { Text("Desconectar") }
            }
        }
    }
}

private fun quando(millis: Long): String {
    val d = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault())
    val hoje = java.time.LocalDate.now()
    val hora = d.format(DateTimeFormatter.ofPattern("HH:mm"))
    return when (d.toLocalDate()) {
        hoje -> "hoje às $hora"
        hoje.minusDays(1) -> "ontem às $hora"
        else -> d.format(FORMATO)
    }
}
