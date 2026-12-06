package com.rastreio.app.ui.adicionar

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.google.mlkit.common.MlKitException
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.rastreio.app.data.fontes.ConsultaException
import com.rastreio.app.ui.comum.CodigoLido
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdicionarScreen(
    textoInicial: String,
    abrirCamera: Boolean,
    aoVoltar: () -> Unit,
    aoAdicionar: (Long) -> Unit,
) {
    val repo = appContainer().pacotes
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val escopo = rememberCoroutineScope()
    val foco = remember { FocusRequester() }
    var codigo by rememberSaveable { mutableStateOf(textoInicial) }
    var apelido by rememberSaveable { mutableStateOf("") }
    var erro by remember { mutableStateOf<String?>(null) }
    var salvando by remember { mutableStateOf(false) }

    val escanear = {
        abrirLeitor(context, { codigo = CodigoLido.extrair(it); erro = null }, { erro = it })
    }
    LaunchedEffect(Unit) { if (abrirCamera) escanear() else foco.requestFocus() }

    fun adicionar() {
        if (salvando) return
        escopo.launch {
            salvando = true
            try {
                aoAdicionar(repo.adicionar(codigo, apelido))
            } catch (e: CancellationException) {
                throw e
            } catch (e: ConsultaException) {
                erro = e.message
            } finally {
                salvando = false
            }
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Nova encomenda") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = codigo,
                onValueChange = { codigo = it; erro = null },
                label = { Text("Código ou link de rastreio") },
                placeholder = { Text("ex.: BR123456789012A") },
                isError = erro != null,
                supportingText = {
                    Text(erro ?: "Correios (AB123456789BR), Shopee (BR…) ou o link \"Acompanhe seu pedido\" da Samsung.")
                },
                trailingIcon = {
                    IconButton(onClick = {
                        escopo.launch {
                            clipboard.getClipEntry()?.clipData?.getItemAt(0)?.text?.toString()?.let {
                                codigo = it.trim()
                                erro = null
                            }
                        }
                    }) { Icon(Icons.Outlined.ContentPaste, contentDescription = "Colar") }
                },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Characters,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Next,
                ),
                maxLines = 3,
                modifier = Modifier.fillMaxWidth().focusRequester(foco),
            )
            OutlinedTextField(
                value = apelido,
                onValueChange = { apelido = it },
                label = { Text("Apelido (opcional)") },
                placeholder = { Text("ex.: Fone novo") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { adicionar() }),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = escanear, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Escanear a etiqueta")
            }
            Button(
                onClick = ::adicionar,
                enabled = codigo.isNotBlank() && !salvando,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (salvando) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    Spacer(Modifier.width(10.dp))
                    Text("Consultando…")
                } else {
                    Text("Adicionar")
                }
            }
        }
    }
}

/** Leitor de códigos do Google Play Services: roda fora do app, sem pedir permissão de câmera. */
private fun abrirLeitor(context: Context, aoLer: (String) -> Unit, aoFalhar: (String) -> Unit) {
    val opcoes = GmsBarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_QR_CODE, Barcode.FORMAT_DATA_MATRIX)
        .enableAutoZoom()
        .build()
    GmsBarcodeScanning.getClient(context, opcoes).startScan()
        .addOnSuccessListener { b -> b.rawValue?.let(aoLer) }
        .addOnFailureListener { e ->
            aoFalhar(
                if (e is MlKitException && e.errorCode == MlKitException.UNAVAILABLE) {
                    "O leitor ainda está sendo baixado. Tente de novo em instantes."
                } else {
                    "Não consegui abrir a câmera."
                },
            )
        }
}
