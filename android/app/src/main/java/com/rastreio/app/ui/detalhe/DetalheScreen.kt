package com.rastreio.app.ui.detalhe

import android.content.ClipData
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rastreio.app.data.local.EventoEntity
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.icone
import com.rastreio.app.modelo.nome
import com.rastreio.app.modelo.podeArquivar
import com.rastreio.app.modelo.textoStatus
import com.rastreio.app.ui.comum.Formatos
import com.rastreio.app.ui.comum.Selo
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.ui.theme.LocalCoresExtras
import kotlinx.coroutines.launch

@Composable
fun DetalheScreen(id: Long, aoVoltar: () -> Unit) {
    val c = appContainer()
    val pacote by remember(id) { c.pacotes.observar(id) }.collectAsState(initial = null)
    val eventos by remember(id) { c.pacotes.observarEventos(id) }.collectAsState(initial = emptyList())
    val escopo = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val uri = LocalUriHandler.current
    val snackbar = remember { SnackbarHostState() }
    var atualizando by remember { mutableStateOf(false) }
    var renomear by rememberSaveable { mutableStateOf(false) }
    var excluir by rememberSaveable { mutableStateOf(false) }

    // Abrir a encomenda conta como "aviso lido".
    LaunchedEffect(id) { c.avisos.marcarLidosDoPacote(id) }

    DetalheConteudo(
        pacote = pacote,
        eventos = eventos,
        atualizando = atualizando,
        snackbar = snackbar,
        aoVoltar = aoVoltar,
        aoAtualizar = {
            if (!atualizando) {
                escopo.launch {
                    atualizando = true
                    c.pacotes.atualizarUma(id)
                    atualizando = false
                }
            }
        },
        aoCopiar = { codigo ->
            escopo.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Código de rastreio", codigo)))
                snackbar.showSnackbar("Código copiado.")
            }
        },
        aoCompartilhar = { p ->
            val texto = "${p.nome} (${p.codigo}): ${p.textoStatus}"
            context.startActivity(
                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartilhar"),
            )
        },
        aoAbrirLink = { uri.openUri(it) },
        aoRenomear = { renomear = true },
        aoArquivar = { p ->
            escopo.launch {
                c.pacotes.arquivar(listOf(p.id), !p.arquivado)
                snackbar.showSnackbar(if (p.arquivado) "Compra desarquivada." else "Compra arquivada.")
            }
        },
        aoExcluir = { excluir = true },
    )

    if (renomear) {
        var texto by rememberSaveable { mutableStateOf(pacote?.apelido.orEmpty()) }
        AlertDialog(
            onDismissRequest = { renomear = false },
            title = { Text("Apelido") },
            text = { OutlinedTextField(value = texto, onValueChange = { texto = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    renomear = false
                    escopo.launch { c.pacotes.renomear(id, texto) }
                }) { Text("Salvar") }
            },
            dismissButton = { TextButton(onClick = { renomear = false }) { Text("Cancelar") } },
        )
    }
    if (excluir) {
        AlertDialog(
            onDismissRequest = { excluir = false },
            title = { Text("Excluir \"${pacote?.nome}\" da lista?") },
            confirmButton = {
                TextButton(onClick = {
                    excluir = false
                    escopo.launch {
                        c.pacotes.excluir(listOf(id))
                        aoVoltar()
                    }
                }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { excluir = false }) { Text("Cancelar") } },
        )
    }
}

/** A tela em si, só com o estado (usada também nas prévias). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetalheConteudo(
    pacote: PacoteEntity?,
    eventos: List<EventoEntity>,
    atualizando: Boolean,
    snackbar: SnackbarHostState,
    aoVoltar: () -> Unit,
    aoAtualizar: () -> Unit,
    aoCopiar: (String) -> Unit,
    aoCompartilhar: (PacoteEntity) -> Unit,
    aoAbrirLink: (String) -> Unit,
    aoRenomear: () -> Unit,
    aoArquivar: (PacoteEntity) -> Unit,
    aoExcluir: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text(pacote?.nome ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
                actions = {
                    IconButton(onClick = aoAtualizar, enabled = !atualizando) {
                        if (atualizando) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalCoresExtras.current.noBarra)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Atualizar")
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Mais opções") }
                        val p = pacote
                        DropdownMenu(expanded = menu && p != null, onDismissRequest = { menu = false }) {
                            if (p == null) return@DropdownMenu
                            DropdownMenuItem(text = { Text("Copiar código") }, onClick = { menu = false; aoCopiar(p.codigo) })
                            DropdownMenuItem(text = { Text("Compartilhar") }, onClick = { menu = false; aoCompartilhar(p) })
                            p.link?.let { link ->
                                DropdownMenuItem(text = { Text("Abrir página do pedido") }, onClick = { menu = false; aoAbrirLink(link) })
                            }
                            p.linkRastreio?.let { link ->
                                DropdownMenuItem(text = { Text("Rastrear na transportadora") }, onClick = { menu = false; aoAbrirLink(link) })
                            }
                            p.rastreio?.let { codigo ->
                                DropdownMenuItem(text = { Text("Copiar código da transportadora ($codigo)") }, onClick = { menu = false; aoCopiar(codigo) })
                            }
                            DropdownMenuItem(text = { Text("Renomear") }, onClick = { menu = false; aoRenomear() })
                            val pode = p.arquivado || p.podeArquivar
                            DropdownMenuItem(
                                text = { Text(if (p.arquivado) "Desarquivar" else if (pode) "Arquivar" else "Arquivar — só entregues ou faturados") },
                                enabled = pode,
                                onClick = { menu = false; aoArquivar(p) },
                            )
                            DropdownMenuItem(text = { Text("Excluir") }, onClick = { menu = false; aoExcluir() })
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        val p = pacote ?: return@Scaffold
        PullToRefreshBox(
            isRefreshing = atualizando,
            onRefresh = aoAtualizar,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(14.dp)) {
                item(key = "cabecalho") {
                    Cabecalho(p, aoCopiar = { aoCopiar(p.codigo) })
                    Spacer(Modifier.height(18.dp))
                    Text("Histórico", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp))
                    Spacer(Modifier.height(8.dp))
                }
                if (eventos.isEmpty()) {
                    item(key = "sem-eventos") {
                        Text(
                            if (p.consultadoEm == null) "Consultando…" else "Ainda sem eventos.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(4.dp),
                        )
                    }
                }
                itemsIndexed(eventos, key = { _, e -> e.id }) { i, e ->
                    ItemDoHistorico(e, primeiro = i == 0, ultimo = i == eventos.lastIndex, entregue = p.entregue)
                }
            }
        }
    }
}

@Composable
private fun Cabecalho(p: PacoteEntity, aoCopiar: () -> Unit) {
    val extras = LocalCoresExtras.current
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Selo(p.transportadora, tamanho = 48.dp)
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(p.nome, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${p.codigo}  ⧉",
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clickable(onClick = aoCopiar).padding(vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "${p.icone} ${p.textoStatus}",
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    p.erro != null -> MaterialTheme.colorScheme.error
                    p.entregue -> extras.entregue
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Info("Loja", p.transportadora)
                Formatos.previsao(p).takeIf { it.isNotEmpty() }?.let { Info("Previsão de entrega", it) }
                p.dataCompra?.let { Info("Data da compra", Formatos.data(it)) }
                Formatos.diasPassados(p).takeIf { it.isNotEmpty() }?.let { Info("Tempo decorrido", it) }
                p.consultadoEm?.let { Info("Última consulta", Formatos.curto(it)) }
            }
        }
    }
}

@Composable
private fun Info(rotulo: String, valor: String) {
    Row {
        Text("$rotulo: ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(valor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ItemDoHistorico(e: EventoEntity, primeiro: Boolean, ultimo: Boolean, entregue: Boolean) {
    val linha = MaterialTheme.colorScheme.outlineVariant
    val ponto = when {
        primeiro && entregue -> LocalCoresExtras.current.entregue
        primeiro -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outline
    }
    Row(Modifier.height(IntrinsicSize.Min)) {
        Column(Modifier.width(24.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(2.dp).height(6.dp).background(if (primeiro) Color.Transparent else linha))
            Box(Modifier.size(if (primeiro) 14.dp else 10.dp).background(ponto, CircleShape))
            Box(Modifier.width(2.dp).weight(1f).background(if (ultimo) Color.Transparent else linha))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.padding(bottom = 18.dp)) {
            Text(
                e.descricao,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (primeiro) FontWeight.SemiBold else FontWeight.Normal,
            )
            Text(
                // Só o dia quando a transportadora não informa a hora (sem horário inventado).
                if (e.semHora) Formatos.data(e.quando) else Formatos.dataHora(e.quando),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
