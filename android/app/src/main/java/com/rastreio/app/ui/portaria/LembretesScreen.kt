package com.rastreio.app.ui.portaria

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.modelo.LembreteRetirada
import com.rastreio.app.modelo.Lembretes
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.ui.theme.LocalCoresExtras
import kotlinx.coroutines.launch

/** Horários de retirada da portaria (o LembretesForm do PC). Tudo salva na hora; só tem "Fechar". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LembretesScreen(aoVoltar: () -> Unit) {
    val repo = appContainer().config
    val config by repo.config.collectAsState(initial = null)
    val escopo = rememberCoroutineScope()

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Horários de retirada") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
            )
        },
    ) { padding ->
        val c = config ?: return@Scaffold
        LembretesConteudo(
            lembretes = c.lembretes,
            soComEncomenda = c.lembrarSoComEncomenda,
            portariaConectada = c.conectada(Loja.PORTARIA),
            aoIncluir = { hora, dias -> escopo.launch { repo.incluirLembrete(hora, dias) } },
            aoApagar = { hora -> escopo.launch { repo.apagarLembrete(hora) } },
            aoMudarSoComEncomenda = { v -> escopo.launch { repo.lembrarSoComEncomenda(v) } },
            aoFechar = aoVoltar,
            modifier = Modifier.padding(padding),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LembretesConteudo(
    lembretes: List<LembreteRetirada>,
    soComEncomenda: Boolean,
    portariaConectada: Boolean,
    aoIncluir: (String, List<Int>) -> Unit,
    aoApagar: (String) -> Unit,
    aoMudarSoComEncomenda: (Boolean) -> Unit,
    aoFechar: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extras = LocalCoresExtras.current
    var hora by remember { mutableStateOf("08:00") }
    // Colunas marcadas (Seg … Dom); padrão Seg a Sáb. Continuam marcadas depois de Incluir.
    val marcados = remember { mutableStateListOf(true, true, true, true, true, true, false) }
    var situacao by remember { mutableStateOf<Pair<String, Boolean>?>(null) } // texto, é erro
    var escolhendoHora by remember { mutableStateOf(false) }

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "⏰ Lembretes de retirada na portaria",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "Em cada horário salvo o app avisa que já dá para retirar (aqui, no Telegram e no e-mail, se estiverem ligados). " +
                "Em feriados, confira se a portaria muda os horários.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (!portariaConectada) {
            Text(
                "⚠ A portaria não está conectada: os lembretes só tocam com o CPRO conectado em Conectar lojas.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        // horários salvos
        Text("Horários salvos", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            val lista = lembretes.sortedBy { it.hora }
            if (lista.isEmpty()) {
                Text(
                    "Nenhum ainda — monte no quadro abaixo e toque em Incluir.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
            lista.forEachIndexed { i, l ->
                if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(l.hora, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(16.dp))
                    Text(Lembretes.textoDias(l.dias), Modifier.weight(1f))
                    IconButton(onClick = {
                        aoApagar(l.hora)
                        situacao = "Horário das ${l.hora} apagado." to false
                    }) { Text("✕", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }

        // quadro do horário novo
        Card(
            colors = CardDefaults.cardColors(containerColor = extras.novidade, contentColor = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("➕ Novo horário", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Horário", Modifier.width(72.dp))
                    OutlinedButton(
                        onClick = { escolhendoHora = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                        ),
                    ) {
                        Text(hora, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Lembretes.NOMES.forEachIndexed { i, nome ->
                        val sim = marcados[i]
                        Box(
                            Modifier
                                .weight(1f)
                                .height(40.dp)
                                .background(
                                    if (sim) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                                    RoundedCornerShape(10.dp),
                                )
                                .clickable { marcados[i] = !sim },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                nome,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (sim) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Button(
                    onClick = {
                        val dias = Lembretes.NOMES.indices.filter { marcados[it] }.map { Lembretes.DIA_DA_COLUNA[it] }
                        situacao = if (dias.isEmpty()) {
                            "Marque pelo menos um dia." to true
                        } else {
                            aoIncluir(hora, dias)
                            "✔ Horário das $hora salvo. Pode montar o próximo no quadro." to false
                        }
                    },
                    modifier = Modifier.align(Alignment.End),
                ) { Text("Incluir") }
            }
        }
        situacao?.let { (texto, erro) ->
            Text(
                texto,
                style = MaterialTheme.typography.bodyMedium,
                color = if (erro) MaterialTheme.colorScheme.error else extras.entregue,
            )
        }

        Row(
            Modifier.fillMaxWidth().clickable { aoMudarSoComEncomenda(!soComEncomenda) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = soComEncomenda, onCheckedChange = aoMudarSoComEncomenda)
            Text("Só lembrar quando tiver encomenda para retirar")
        }

        OutlinedButton(onClick = aoFechar) { Text("Fechar") }
    }

    if (escolhendoHora) {
        val (h, m) = hora.split(':').map { it.toInt() }
        val estado = rememberTimePickerState(initialHour = h, initialMinute = m, is24Hour = true)
        AlertDialog(
            onDismissRequest = { escolhendoHora = false },
            title = { Text("Horário") },
            text = { TimePicker(estado) },
            confirmButton = {
                TextButton(onClick = {
                    hora = "%02d:%02d".format(estado.hour, estado.minute)
                    escolhendoHora = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { escolhendoHora = false }) { Text("Cancelar") } },
        )
    }
}
