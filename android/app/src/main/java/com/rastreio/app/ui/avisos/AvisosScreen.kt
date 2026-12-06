package com.rastreio.app.ui.avisos

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.rastreio.app.data.local.AvisoEntity
import com.rastreio.app.ui.comum.Formatos
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.ui.theme.LocalCoresExtras
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvisosScreen(aoVoltar: () -> Unit, aoAbrirPacote: (Long) -> Unit) {
    val c = appContainer()
    val avisos by c.avisos.todos.collectAsState(initial = null)
    val pacotes by c.pacotes.observarTodos().collectAsState(initial = emptyList())
    val escopo = rememberCoroutineScope()
    var limparTudo by remember { mutableStateOf(false) }
    // Os não lidos desta abertura continuam destacados até sair da tela.
    var destacados by remember { mutableStateOf<Set<Long>?>(null) }

    LaunchedEffect(avisos != null) {
        val lista = avisos ?: return@LaunchedEffect
        if (destacados == null) {
            destacados = lista.filter { !it.lido }.map { it.id }.toSet()
            c.avisos.marcarTodosLidos()
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("🔔  Histórico de avisos") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
                actions = {
                    if (!avisos.isNullOrEmpty()) {
                        IconButton(onClick = { limparTudo = true }) {
                            Icon(Icons.Outlined.DeleteSweep, contentDescription = "Excluir todos")
                        }
                    }
                },
            )
        },
    ) { padding ->
        val lista = avisos ?: return@Scaffold
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (lista.isEmpty()) {
                item {
                    Text(
                        "Nenhum aviso ainda. Quando uma encomenda tiver novidade, ela aparece aqui.",
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(top = 64.dp, start = 24.dp, end = 24.dp),
                    )
                }
            }
            items(lista, key = { it.id }) { a ->
                val existentes = a.pacoteIds.filter { id -> pacotes.any { it.id == id } }
                CartaoAviso(
                    a,
                    novo = destacados?.contains(a.id) == true,
                    aoAbrir = existentes.singleOrNull()?.let { id -> { aoAbrirPacote(id) } },
                    aoExcluir = { escopo.launch { c.avisos.excluir(a.id) } },
                )
            }
        }
    }

    if (limparTudo) {
        AlertDialog(
            onDismissRequest = { limparTudo = false },
            title = { Text("Excluir todos os avisos?") },
            confirmButton = {
                TextButton(onClick = { limparTudo = false; escopo.launch { c.avisos.excluirTodos() } }) { Text("Excluir") }
            },
            dismissButton = { TextButton(onClick = { limparTudo = false }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CartaoAviso(a: AvisoEntity, novo: Boolean, aoAbrir: (() -> Unit)?, aoExcluir: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = if (novo) LocalCoresExtras.current.novidade else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = { aoAbrir?.invoke() }, onLongClick = { menu = true }),
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(Formatos.curto(a.quando), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(a.titulo, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(a.texto, style = MaterialTheme.typography.bodyMedium)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("Excluir aviso") }, onClick = { menu = false; aoExcluir() })
        }
    }
}
