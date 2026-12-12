package com.rastreio.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rastreio.app.data.Config
import com.rastreio.app.ui.Destino
import com.rastreio.app.ui.Navegacao
import com.rastreio.app.ui.comum.CodigoLido
import com.rastreio.app.ui.theme.RastreioTheme
import com.rastreio.app.ui.theme.temaEscuro
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val destinos = Channel<Destino>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) tratar(intent)

        val container = (application as RastreioApp).container
        val config = container.config.config
        // Com o app na tela, a conta (lista igual no PC) é conferida ao abrir e a cada 2 minutos.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    container.pacotes.sincronizarConta()
                    delay(2 * 60_000)
                }
            }
        }
        val fluxo = destinos.receiveAsFlow()
        setContent {
            val c by config.collectAsStateWithLifecycle(initialValue = Config())
            // Ícones da barra de status: escuros sobre o degradê claro; claros no escuro e nas cores do sistema
            // (lá a barra de cima é colorida).
            val iconesEscuros = !temaEscuro(c.tema) && !c.coresDoSistema
            DisposableEffect(iconesEscuros) {
                val transparente = android.graphics.Color.TRANSPARENT
                enableEdgeToEdge(
                    statusBarStyle = if (iconesEscuros) SystemBarStyle.light(transparente, transparente) else SystemBarStyle.dark(transparente),
                )
                onDispose {}
            }
            RastreioTheme(tema = c.tema, coresDoSistema = c.coresDoSistema) {
                Navegacao(fluxo)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        tratar(intent)
    }

    private fun tratar(intent: Intent?) {
        intent ?: return
        val pacote = intent.getLongExtra(EXTRA_PACOTE, 0)
        when {
            intent.getStringExtra(EXTRA_LOJA) != null -> destinos.trySend(Destino.AbrirLoja(intent.getStringExtra(EXTRA_LOJA)!!))
            pacote > 0 -> destinos.trySend(Destino.Pacote(pacote))
            intent.getBooleanExtra(EXTRA_AVISOS, false) -> destinos.trySend(Destino.Avisos)
            intent.action == Intent.ACTION_SEND -> {
                // Texto compartilhado (ex.: e-mail da Samsung, mensagem com o código).
                val texto = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
                val link = Regex("https?://\\S*samsungscl\\.com\\S*", RegexOption.IGNORE_CASE).find(texto)?.value
                destinos.trySend(Destino.Adicionar(link ?: CodigoLido.extrair(texto)))
            }
        }
    }

    companion object {
        const val EXTRA_PACOTE = "pacote_id"
        const val EXTRA_AVISOS = "abrir_avisos"
        const val EXTRA_LOJA = "abrir_loja"
    }
}
