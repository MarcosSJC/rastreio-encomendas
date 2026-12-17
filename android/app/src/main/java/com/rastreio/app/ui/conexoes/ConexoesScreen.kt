package com.rastreio.app.ui.conexoes

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.data.conexoes.Navegador
import com.rastreio.app.ui.comum.Selo
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.rastreio.app.data.Cofre
import com.rastreio.app.data.fontes.ConsultaException
import com.rastreio.app.data.fontes.Correios
import com.rastreio.app.work.AtualizacaoWorker

/** Os botões "Conectar" do PC, agrupados como lá (Marketplaces, Farmácias, Transportadoras, Condomínio). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConexoesScreen(aoVoltar: () -> Unit, aoConectar: (Loja) -> Unit) {
    val repo = appContainer().config
    val config by repo.config.collectAsState(initial = null)
    val escopo = rememberCoroutineScope()
    var desconectando by remember { mutableStateOf<Loja?>(null) }
    var restaurando by remember { mutableStateOf(false) }
    var restaurado by remember { mutableStateOf(false) }
    var correios by remember { mutableStateOf(false) }
    var desconectandoCorreios by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Conectar lojas") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
            )
        },
    ) { padding ->
        val c = config ?: return@Scaffold
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Entre na sua conta de cada loja uma vez: o app passa a trazer as compras sozinho, como no PC. " +
                    "Sua senha vai direto para o site da loja — o app não vê nem guarda a senha.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Loja.entries.groupBy { it.grupo }.forEach { (grupo, lojas) ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(grupo, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                        lojas.forEachIndexed { i, loja ->
                            if (i > 0) HorizontalDivider()
                            LinhaLoja(loja, c.conectada(loja), loja.name in c.verificar, { aoConectar(loja) }, { desconectando = loja })
                        }
                        if (grupo == "Transportadoras") {
                            HorizontalDivider()
                            LinhaCorreios(c.pacoteVicioChave.isNotEmpty(), { correios = true }, { desconectandoCorreios = true })
                        }
                    }
                }
            }
            if (c.ignorados.isNotEmpty()) {
                // Compra de loja excluída não volta sozinha (o app guarda o pedido para não trazê-lo de novo).
                OutlinedButton(onClick = { restaurando = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("Trazer de volta compras excluídas")
                }
            } else if (restaurado) {
                Text(
                    "✔ Pronto. Toque em atualizar na lista para as compras excluídas voltarem.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }

    if (restaurando) {
        AlertDialog(
            onDismissRequest = { restaurando = false },
            title = { Text("Trazer de volta compras excluídas?") },
            text = {
                Text(
                    "As compras das lojas que você excluiu da lista voltam na próxima atualização " +
                        "(só as que a loja ainda mostra). Você pode excluir de novo as que não quiser.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    escopo.launch { repo.esquecerIgnorados() }
                    restaurando = false
                    restaurado = true
                }) { Text("Trazer de volta") }
            },
            dismissButton = { TextButton(onClick = { restaurando = false }) { Text("Cancelar") } },
        )
    }

    if (correios) CorreiosDialogo(aoFechar = { correios = false })

    if (desconectandoCorreios) {
        AlertDialog(
            onDismissRequest = { desconectandoCorreios = false },
            title = { Text("Desconectar Correios?") },
            text = { Text("O app esquece a chave do PacoteVício e para de consultar os códigos dos Correios.") },
            confirmButton = {
                TextButton(onClick = {
                    escopo.launch { repo.pacoteVicio("") }
                    desconectandoCorreios = false
                }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { desconectandoCorreios = false }) { Text("Cancelar") } },
        )
    }

    desconectando?.let { loja ->
        AlertDialog(
            onDismissRequest = { desconectando = null },
            title = { Text("Desconectar ${loja.nome}?") },
            text = {
                Text(
                    "O app sai da sua conta ${if (loja == Loja.PORTARIA) "do CPRO" else "da ${loja.nome}"} e para de ler " +
                        "${if (loja == Loja.PORTARIA) "a portaria" else "as compras"}. As que já estão na lista continuam lá.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    escopo.launch {
                        repo.conectada(loja, false)
                        Navegador.sair(loja)
                    }
                    desconectando = null
                }) { Text("Desconectar") }
            },
            dismissButton = { TextButton(onClick = { desconectando = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LinhaLoja(loja: Loja, conectada: Boolean, verificar: Boolean, aoConectar: () -> Unit, aoDesconectar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Selo(loja.nome)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(loja.nome, style = MaterialTheme.typography.titleSmall)
            if (conectada && verificar) {
                // A loja pediu captcha: só a pessoa resolve, abrindo a loja aqui.
                Text(
                    "⚠ Precisa de verificação — toque em Verificar",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else {
                Text(
                    if (conectada) "✔ Conectado" else "Não conectado",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (conectada) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!conectada) {
                loja.aviso?.let {
                    Text("⚠ $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        if (conectada && verificar) {
            Button(onClick = aoConectar) { Text("Verificar") }
        } else if (conectada) {
            OutlinedButton(onClick = aoDesconectar) { Text("Desconectar") }
        } else {
            Button(onClick = aoConectar) { Text("Conectar") }
        }
    }
}

@Composable
private fun LinhaCorreios(conectado: Boolean, aoConectar: () -> Unit, aoDesconectar: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Selo("Correios")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Correios", style = MaterialTheme.typography.titleSmall)
            Text(
                if (conectado) "✔ Conectado (PacoteVício)" else "Não conectado",
                style = MaterialTheme.typography.bodySmall,
                color = if (conectado) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (conectado) {
            OutlinedButton(onClick = aoDesconectar) { Text("Desconectar") }
        } else {
            Button(onClick = aoConectar) { Text("Conectar") }
        }
    }
}

/** Como o CorreiosForm do PC: a pessoa cria a conta no PacoteVício e cola a chave dela aqui. */
@Composable
private fun CorreiosDialogo(aoFechar: () -> Unit) {
    val container = appContainer()
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val escopo = rememberCoroutineScope()
    var chave by remember { mutableStateOf("") }
    var conferindo by remember { mutableStateOf(false) }
    var erro by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!conferindo) aoFechar() },
        title = { Text("Conectar Correios") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Os Correios são consultados pelo PacoteVício, com uma chave da sua conta (grátis: 1.000 consultas " +
                        "por mês; o app consulta cada código no máximo de hora em hora). Crie a conta, confirme o telefone, " +
                        "gere uma chave e cole aqui. Se já colou no PC, use a mesma.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = { uri.openUri(Correios.PAGINA_CADASTRO) }) { Text("Abrir painel.pacotevicio.dev ↗") }
                OutlinedTextField(
                    value = chave,
                    onValueChange = { chave = it; erro = null },
                    label = { Text("Chave (API key)") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    enabled = !conferindo,
                    modifier = Modifier.fillMaxWidth(),
                )
                erro?.let { Text("⚠ $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            Button(
                enabled = chave.isNotBlank() && !conferindo,
                onClick = {
                    conferindo = true
                    escopo.launch {
                        try {
                            Correios.conferirChave(chave.trim())
                            container.config.pacoteVicio(Cofre.proteger(chave.trim()))
                            AtualizacaoWorker.rodarAgora(context) // consulta os códigos já
                            aoFechar()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: ConsultaException) {
                            erro = e.message
                        } catch (_: Exception) {
                            erro = "Sem resposta do PacoteVício. Tente de novo."
                        } finally {
                            conferindo = false
                        }
                    }
                },
            ) { Text(if (conferindo) "Conferindo…" else "Conectar") }
        },
        dismissButton = { TextButton(onClick = aoFechar, enabled = !conferindo) { Text("Cancelar") } },
    )
}
