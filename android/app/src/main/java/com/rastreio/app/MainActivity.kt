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
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.receiveAsFlow

class MainActivity : ComponentActivity() {
    private val destinos = Channel<Destino>(Channel.BUFFERED)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A barra de cima é roxa: ícones de status sempre claros.
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        if (savedInstanceState == null) tratar(intent)

        val config = (application as RastreioApp).container.config.config
        val fluxo = destinos.receiveAsFlow()
        setContent {
            val c by config.collectAsStateWithLifecycle(initialValue = Config())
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
    }
}
