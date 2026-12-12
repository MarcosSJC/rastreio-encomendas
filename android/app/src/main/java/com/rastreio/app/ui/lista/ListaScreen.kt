package com.rastreio.app.ui.lista

import com.rastreio.app.modelo.etapa
import com.rastreio.app.modelo.Etapa
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import com.rastreio.app.data.conexoes.Loja
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.first
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.SelectAll
import androidx.compose.material.icons.outlined.Unarchive
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.rastreio.app.data.Config
import com.rastreio.app.data.Ordem
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.entregue
import com.rastreio.app.modelo.icone
import com.rastreio.app.modelo.nome
import com.rastreio.app.modelo.textoStatus
import com.rastreio.app.ui.comum.AcoesPacote
import com.rastreio.app.ui.comum.DialogoRenomear
import com.rastreio.app.ui.comum.Formatos
import com.rastreio.app.ui.comum.ItensDoPacote
import com.rastreio.app.ui.comum.acoesDoPacote
import com.rastreio.app.ui.comum.Selo
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.ui.theme.LocalCoresExtras

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListaScreen(
    aoAdicionar: () -> Unit,
    aoEscanear: () -> Unit,
    aoAbrir: (Long) -> Unit,
    aoAbrirAvisos: () -> Unit,
    aoAbrirConfiguracoes: () -> Unit,
    aoAbrirConexoes: () -> Unit = {},
    aoAbrirPortaria: () -> Unit = {},
) {
    val c = appContainer()
    val vm: ListaViewModel = viewModel(
        factory = viewModelFactory { initializer { ListaViewModel(c.pacotes, c.avisos, c.config, c.portaria) } },
    )
    val estado by vm.estado.collectAsStateWithLifecycle()
    val atualizando by vm.atualizando.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { vm.mensagens.collect { snackbar.showSnackbar(it) } }

    // Voltou para o app e a última atualização já passou do intervalo (o Android atrasou com a tela apagada):
    // atualiza na hora em vez de mostrar dados velhos.
    val ciclo = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ciclo) {
        ciclo.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val c = vm.estado.first { it.carregado }.config
            if (System.currentTimeMillis() - c.atualizadoEm >= c.intervaloMinutos.coerceAtLeast(10) * 60_000L) vm.atualizar(manual = false)
        }
    }

    // Android 13+: pede para mostrar notificações.
    val permissao = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33) permissao.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    ListaConteudo(
        estado, atualizando, snackbar, vm, aoAdicionar, aoEscanear, aoAbrir, aoAbrirAvisos, aoAbrirConfiguracoes,
        aoAbrirConexoes, aoAbrirPortaria,
    )
}

/** A tela em si, só com o estado (usada também nas prévias). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListaConteudo(
    estado: EstadoLista,
    atualizando: Boolean,
    snackbar: SnackbarHostState,
    vm: AcoesLista,
    aoAdicionar: () -> Unit,
    aoEscanear: () -> Unit,
    aoAbrir: (Long) -> Unit,
    aoAbrirAvisos: () -> Unit,
    aoAbrirConfiguracoes: () -> Unit,
    aoAbrirConexoes: () -> Unit = {},
    aoAbrirPortaria: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    var menuOrdem by remember { mutableStateOf(false) }
    var excluindo by remember { mutableStateOf<List<PacoteEntity>?>(null) }
    var renomeando by remember { mutableStateOf<PacoteEntity?>(null) }
    // Apertar e segurar: marca a encomenda (abre as caixas em todas) e mostra o menu ⋮ do detalhe.
    var marcados by remember { mutableStateOf(emptySet<Long>()) }
    val selecionados = estado.visiveis.filter { it.id in marcados }
    val selecionando = selecionados.isNotEmpty()
    BackHandler(enabled = selecionando) { marcados = emptySet() }
    val acoes = acoesDoPacote(
        snackbar,
        renomear = { renomeando = it },
        arquivar = { vm.arquivar(listOf(it), !it.arquivado); marcados = emptySet() },
        excluir = { excluindo = listOf(it) },
    )

    val listState = rememberLazyListState()
    val fabAberto by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            if (selecionando) {
                BarraDeSelecao(
                    selecionados,
                    todos = estado.visiveis,
                    aoCancelar = { marcados = emptySet() },
                    aoMarcarTodos = { marcados = estado.visiveis.map { it.id }.toSet() },
                    aoArquivar = { arquivar -> vm.arquivar(selecionados, arquivar); marcados = emptySet() },
                    aoExcluir = { excluindo = selecionados },
                )
            } else TopAppBar(
                title = { Text(if (estado.filtros.mostrarArquivados) "📁 Arquivadas" else "Minhas encomendas", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                colors = coresDaBarra(),
                actions = {
                    IconButton(onClick = aoAbrirAvisos) {
                        BadgedBox(badge = {
                            if (estado.avisosNaoLidos > 0) Badge { Text("${estado.avisosNaoLidos}") }
                        }) { Icon(Icons.Outlined.Notifications, contentDescription = "Avisos") }
                    }
                    IconButton(onClick = vm::atualizar, enabled = !atualizando) {
                        if (atualizando) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = LocalCoresExtras.current.noBarra)
                        } else {
                            Icon(Icons.Outlined.Refresh, contentDescription = "Atualizar agora")
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "Mais opções") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text("Ordenar por…") },
                                onClick = { menu = false; menuOrdem = true },
                            )
                            DropdownMenuItem(
                                text = { Text("Mostrar arquivados (${estado.totalArquivados})") },
                                trailingIcon = { Checkbox(checked = estado.filtros.mostrarArquivados, onCheckedChange = null) },
                                onClick = { menu = false; vm.mostrarArquivados(!estado.filtros.mostrarArquivados) },
                            )
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Configurações") }, onClick = { menu = false; aoAbrirConfiguracoes() })
                        }
                        DropdownMenu(expanded = menuOrdem, onDismissRequest = { menuOrdem = false }) {
                            Ordem.entries.forEach { o ->
                                val atual = estado.config.ordem == o
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            o.texto + if (atual) (if (estado.config.ordemCrescente) "  ↑" else "  ↓") else "",
                                            fontWeight = if (atual) FontWeight.Bold else FontWeight.Normal,
                                        )
                                    },
                                    onClick = { menuOrdem = false; vm.ordenar(o) },
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!estado.filtros.mostrarArquivados && !selecionando) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SmallFloatingActionButton(onClick = aoEscanear) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Escanear etiqueta")
                    }
                    ExtendedFloatingActionButton(
                        onClick = aoAdicionar,
                        expanded = fabAberto,
                        icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        text = { Text("Adicionar") },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = atualizando,
            onRefresh = vm::atualizar,
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(key = "status") { LinhaDeStatus(estado, atualizando) }
                if (!estado.filtros.mostrarArquivados) {
                    item(key = "atalhos") { Atalhos(estado, aoAbrirConexoes, aoAbrirPortaria) }
                }
                if (estado.lojas.size > 1 || estado.filtros.lojas.isNotEmpty()) {
                    item(key = "filtros") { Filtros(estado, vm) }
                }
                if (!estado.filtros.mostrarArquivados && estado.entreguesParaArquivar.isNotEmpty()) {
                    item(key = "arquivar-entregues") {
                        PerguntaArquivar(
                            estado.entreguesParaArquivar,
                            aoArquivar = { vm.arquivar(estado.entreguesParaArquivar, true) },
                            aoRecusar = { vm.naoArquivarAgora(estado.entreguesParaArquivar) },
                        )
                    }
                }
                if (estado.carregado && estado.visiveis.isEmpty()) {
                    item(key = "vazio") { Vazio(estado) }
                }
                items(estado.visiveis, key = { it.id }) { p ->
                    CartaoPacote(
                        p,
                        novidade = p.id in estado.novidades,
                        aoAbrir = { if (selecionando) marcados = marcados.alternar(p.id) else aoAbrir(p.id) },
                        acoes = acoes,
                        selecionando = selecionando,
                        marcado = p.id in marcados,
                        aoMarcar = { marcados = marcados + p.id },
                        modifier = Modifier.animateItem(),
                    )
                }
            }
        }
    }

    excluindo?.let { ps ->
        AlertDialog(
            onDismissRequest = { excluindo = null },
            title = { Text(if (ps.size == 1) "Excluir \"${ps[0].nome}\" da lista?" else "Excluir ${ps.size} compras da lista?") },
            confirmButton = {
                TextButton(onClick = { vm.excluir(ps); excluindo = null; marcados = marcados - ps.map { it.id }.toSet() }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { excluindo = null }) { Text("Cancelar") } },
        )
    }
    renomeando?.let { p ->
        DialogoRenomear(p.apelido, { vm.renomear(p, it) }, { renomeando = null })
    }
}

private fun Set<Long>.alternar(id: Long) = if (id in this) this - id else this + id

/** Barra no lugar da de cima enquanto há encomendas marcadas: quantas, marcar todas, arquivar e excluir. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BarraDeSelecao(
    selecionados: List<PacoteEntity>,
    todos: List<PacoteEntity>,
    aoCancelar: () -> Unit,
    aoMarcarTodos: () -> Unit,
    aoArquivar: (Boolean) -> Unit,
    aoExcluir: () -> Unit,
) {
    TopAppBar(
        navigationIcon = { IconButton(onClick = aoCancelar) { Icon(Icons.Outlined.Close, contentDescription = "Cancelar seleção") } },
        title = { Text(if (selecionados.size == 1) "1 selecionada" else "${selecionados.size} selecionadas") },
        colors = coresDaBarra(),
        actions = {
            if (selecionados.size < todos.size) {
                IconButton(onClick = aoMarcarTodos) { Icon(Icons.Outlined.SelectAll, contentDescription = "Selecionar todas") }
            }
            // Desarquivar quando todas as marcadas já estão arquivadas; senão, arquivar (qualquer uma).
            if (selecionados.all { it.arquivado }) {
                IconButton(onClick = { aoArquivar(false) }) { Icon(Icons.Outlined.Unarchive, contentDescription = "Desarquivar") }
            } else {
                IconButton(onClick = { aoArquivar(true) }) { Icon(Icons.Outlined.Archive, contentDescription = "Arquivar") }
            }
            IconButton(onClick = aoExcluir) { Icon(Icons.Outlined.Delete, contentDescription = "Excluir") }
        },
    )
}

@Composable
private fun LinhaDeStatus(estado: EstadoLista, atualizando: Boolean) {
    val c = estado.config
    val texto = when {
        atualizando -> "Atualizando…"
        estado.filtros.mostrarArquivados ->
            if (estado.totalArquivados == 0) "Nenhuma compra arquivada." else "Mostrando só as arquivadas (${estado.totalArquivados})."
        c.atualizadoEm > 0 ->
            "Atualizado às ${Formatos.hora(c.atualizadoEm)} · verifica de novo a cada ${Config.textoIntervalo(c.intervaloMinutos)}"
        else -> ""
    }
    if (texto.isNotEmpty()) {
        Text(
            texto,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
    }
}

/** Botões "Conectar lojas" e "Portaria" (no lugar dos filtros A caminho / Entregues). */
@Composable
private fun Atalhos(estado: EstadoLista, aoAbrirConexoes: () -> Unit, aoAbrirPortaria: () -> Unit) {
    // No padrão do botão Adicionar: cheios na cor principal, cantos arredondados.
    val cores = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
    )
    val forma = RoundedCornerShape(16.dp)
    val sombra = ButtonDefaults.buttonElevation(defaultElevation = 3.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(onClick = aoAbrirConexoes, modifier = Modifier.weight(1f).height(52.dp), colors = cores, shape = forma, elevation = sombra) {
            val conectadas = Loja.entries.count { estado.config.conectada(it) }
            // ⚠: alguma loja pediu verificação (captcha) e espera a pessoa resolver.
            val alerta = if (estado.config.verificar.any { n -> Loja.entries.any { it.name == n && estado.config.conectada(it) } }) " ⚠" else ""
            Text(if (conectadas > 0) "🛍️ Lojas ($conectadas)$alerta" else "🛍️ Conectar lojas", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
        val coresPortaria = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.secondary,
            contentColor = MaterialTheme.colorScheme.onSecondary,
        )
        Button(onClick = aoAbrirPortaria, modifier = Modifier.weight(1f).height(52.dp), colors = coresPortaria, shape = forma, elevation = sombra) {
            Text(if (estado.portariaAguardando > 0) "📬 Portaria (${estado.portariaAguardando})" else "📬 Portaria", maxLines = 1, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun Filtros(estado: EstadoLista, vm: AcoesLista) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        estado.lojas.forEach { loja ->
            FilterChip(
                selected = loja in estado.filtros.lojas,
                onClick = { vm.alternarLoja(loja) },
                label = { Text(loja) },
                leadingIcon = { Selo(loja, tamanho = 18.dp) },
            )
        }
    }
}

@Composable
private fun PerguntaArquivar(entregues: List<PacoteEntity>, aoArquivar: () -> Unit, aoRecusar: () -> Unit) {
    val qtd = entregues.size
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                if (qtd == 1) "✅ \"${entregues[0].nome}\" foi entregue. Quer arquivar?" else "✅ $qtd compras entregues ainda na lista. Quer arquivar?",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = aoRecusar) { Text("Agora não") }
                TextButton(onClick = aoArquivar) { Text("Arquivar") }
            }
        }
    }
}

@Composable
private fun Vazio(estado: EstadoLista) {
    Text(
        when {
            estado.filtros.mostrarArquivados -> "Nenhuma compra arquivada."
            estado.vazio -> "Cole um código de rastreio (Correios ou Shopee) ou o link da Samsung no botão Adicionar, ou conecte suas lojas no botão Conectar lojas."
            else -> "Nada com esses filtros."
        },
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().padding(top = 64.dp, start = 24.dp, end = 24.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoPacote(
    p: PacoteEntity,
    novidade: Boolean,
    aoAbrir: () -> Unit,
    acoes: AcoesPacote,
    modifier: Modifier = Modifier,
    selecionando: Boolean = false,
    marcado: Boolean = false,
    aoMarcar: () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    val extras = LocalCoresExtras.current
    Box(modifier) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (novidade) extras.novidade else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            // Cartão de vidro (tema Noite) sem sombra: ela aparecia através do vidro.
            elevation = CardDefaults.cardElevation(defaultElevation = if (MaterialTheme.colorScheme.surface.alpha < 1f) 0.dp else 1.dp),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = aoAbrir, onLongClick = { aoMarcar(); menu = true }),
        ) {
            val cor = corDaEtapa(p.etapa)
            // Faixa na cor da etapa, desenhada atrás da linha (sem medir o cartão duas vezes na rolagem).
            Row(
                Modifier
                    .drawBehind { drawRect(cor, size = Size(5.dp.toPx(), size.height)) }
                    .padding(start = 19.dp, top = 14.dp, end = 14.dp, bottom = 14.dp),
                verticalAlignment = Alignment.Top,
            ) {
                if (selecionando) {
                    // O toque no cartão é que marca/desmarca (a caixa só mostra).
                    Checkbox(checked = marcado, onCheckedChange = null, modifier = Modifier.padding(top = 12.dp, end = 10.dp))
                }
                Selo(p.transportadora)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        p.apelido.ifBlank { p.transportadora },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = if (novidade) FontWeight.Bold else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Código e etapa na mesma linha (o código encurta com "…" se faltar espaço).
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            p.codigo,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Spacer(Modifier.width(8.dp))
                        EtiquetaEtapa(p.etapa)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "${p.icone} ${p.textoStatus}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = when {
                            p.erro != null -> MaterialTheme.colorScheme.error
                            p.entregue -> extras.entregue
                            else -> MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val detalhes = listOfNotNull(
                        Formatos.previsao(p).takeIf { it.isNotEmpty() }?.let { "Previsão $it" },
                        // Hora em que o app consultou de fato (não a do último evento do histórico).
                        (p.consultadoEm ?: p.ultimoEventoEm)?.let { "Atualizado ${Formatos.curto(it)}" },
                        p.dataCompra?.let { "Compra ${Formatos.data(it)}" },
                        Formatos.diasPassados(p).takeIf { it.isNotEmpty() },
                    )
                    if (detalhes.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            detalhes.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            ItensDoPacote(p, acoes, fechar = { menu = false })
        }
    }
}

/** Cor de cada etapa; no escuro, tons mais claros para ler sobre o fundo roxo. */
@Composable
private fun corDaEtapa(e: Etapa): Color {
    val escuro = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return when (e) {
        Etapa.ENTREGUE -> if (escuro) Color(0xFF4ADE80) else Color(0xFF16A34A)
        Etapa.SAIU -> if (escuro) Color(0xFFFBBF24) else Color(0xFFD97706)
        Etapa.RETIRAR -> if (escuro) Color(0xFFC084FC) else Color(0xFF9333EA)
        Etapa.TRANSITO -> if (escuro) Color(0xFF60A5FA) else Color(0xFF2563EB)
        Etapa.PREPARANDO -> if (escuro) Color(0xFFA5A1B8) else Color(0xFF6B6680)
        Etapa.PROBLEMA -> if (escuro) Color(0xFFF87171) else Color(0xFFDC2626)
        Etapa.CONSULTANDO -> if (escuro) Color(0xFF7E7894) else Color(0xFF9A95AD)
    }
}

@Composable
private fun EtiquetaEtapa(e: Etapa) {
    val cor = corDaEtapa(e)
    Text(
        e.texto.uppercase(),
        color = cor,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .background(cor.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}
