package com.rastreio.app.ui.comum

import android.content.ClipData
import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import com.rastreio.app.data.local.PacoteEntity
import com.rastreio.app.modelo.nome
import com.rastreio.app.modelo.podeArquivar
import com.rastreio.app.modelo.textoStatus
import kotlinx.coroutines.launch

/** O que dá para fazer com uma encomenda: o mesmo no menu ⋮ do detalhe e no apertar e segurar da lista. */
class AcoesPacote(
    val copiar: (String) -> Unit,
    val compartilhar: (PacoteEntity) -> Unit,
    val abrirLink: (String) -> Unit,
    val renomear: (PacoteEntity) -> Unit,
    val arquivar: (PacoteEntity) -> Unit,
    val excluir: (PacoteEntity) -> Unit,
)

/** Copiar (com aviso na [snackbar]), compartilhar e abrir link; o resto vem de quem usa. */
@Composable
fun acoesDoPacote(
    snackbar: SnackbarHostState,
    renomear: (PacoteEntity) -> Unit,
    arquivar: (PacoteEntity) -> Unit,
    excluir: (PacoteEntity) -> Unit,
): AcoesPacote {
    val escopo = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val uri = LocalUriHandler.current
    return AcoesPacote(
        copiar = { codigo ->
            escopo.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("Código de rastreio", codigo)))
                snackbar.showSnackbar("Código copiado.")
            }
        },
        compartilhar = { p ->
            val texto = "${p.nome} (${p.codigo}): ${p.textoStatus}"
            context.startActivity(
                Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, texto), "Compartilhar"),
            )
        },
        abrirLink = { uri.openUri(it) },
        renomear = renomear,
        arquivar = arquivar,
        excluir = excluir,
    )
}

/** Os itens do menu de uma encomenda (dentro de um DropdownMenu); [fechar] fecha o menu antes da ação. */
@Composable
fun ItensDoPacote(p: PacoteEntity, acoes: AcoesPacote, fechar: () -> Unit) {
    DropdownMenuItem(text = { Text("Copiar código") }, onClick = { fechar(); acoes.copiar(p.codigo) })
    DropdownMenuItem(text = { Text("Compartilhar") }, onClick = { fechar(); acoes.compartilhar(p) })
    p.link?.let { link ->
        DropdownMenuItem(text = { Text("Abrir página do pedido") }, onClick = { fechar(); acoes.abrirLink(link) })
    }
    p.linkRastreio?.let { link ->
        DropdownMenuItem(text = { Text("Rastrear na transportadora") }, onClick = { fechar(); acoes.abrirLink(link) })
    }
    p.rastreio?.let { codigo ->
        DropdownMenuItem(text = { Text("Copiar código da transportadora ($codigo)") }, onClick = { fechar(); acoes.copiar(codigo) })
    }
    DropdownMenuItem(text = { Text("Renomear") }, onClick = { fechar(); acoes.renomear(p) })
    val pode = p.arquivado || p.podeArquivar
    DropdownMenuItem(
        text = { Text(if (p.arquivado) "Desarquivar" else if (pode) "Arquivar" else "Arquivar — só entregues ou faturados") },
        enabled = pode,
        onClick = { fechar(); acoes.arquivar(p) },
    )
    DropdownMenuItem(text = { Text("Excluir") }, onClick = { fechar(); acoes.excluir(p) })
}

/** Caixa "Apelido" do Renomear. */
@Composable
fun DialogoRenomear(atual: String, aoSalvar: (String) -> Unit, aoFechar: () -> Unit) {
    var texto by rememberSaveable { mutableStateOf(atual) }
    AlertDialog(
        onDismissRequest = aoFechar,
        title = { Text("Apelido") },
        text = { OutlinedTextField(value = texto, onValueChange = { texto = it }, singleLine = true) },
        confirmButton = { TextButton(onClick = { aoFechar(); aoSalvar(texto) }) { Text("Salvar") } },
        dismissButton = { TextButton(onClick = aoFechar) { Text("Cancelar") } },
    )
}
