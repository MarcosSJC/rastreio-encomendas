package com.rastreio.app.ui.conexoes

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.data.conexoes.Navegador
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import com.rastreio.app.ui.theme.LocalCoresExtras
import com.rastreio.app.work.AtualizacaoWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * O site da loja dentro do app (a ConexaoForm do PC). O usuário entra na conta dele ali — a senha vai só
 * para a loja — e o login fica guardado nos cookies do navegador interno. Fecha sozinha quando a página de
 * pedidos abre.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginLojaScreen(loja: Loja, aoVoltar: () -> Unit) {
    val context = LocalContext.current
    val config = appContainer().config
    val escopo = rememberCoroutineScope()
    var conectado by remember { mutableStateOf(false) }
    var carregando by remember { mutableStateOf(true) }
    var podeVoltar by remember { mutableStateOf(false) }
    /** Tentou "Entrar com Google" no Rastreaê: o Google recusa dentro de apps. */
    var googleBloqueado by remember { mutableStateOf(false) }
    /** Janela aberta pelo site (o login da Samsung Account abre numa). */
    var janela by remember { mutableStateOf<WebView?>(null) }

    val detector = remember { DetectorDeLogin(loja) }
    val web = remember {
        WebView(context).apply {
            Navegador.configurar(this, janelas = true) { r ->
                if (loja.porResposta && loja.logado(r)) detector.conectou()
            }
        }
    }
    detector.navegar = { web.loadUrl(it) }
    detector.aoConectar = {
        if (!conectado) {
            conectado = true
            escopo.launch {
                config.conectada(loja, true)
                config.verificar(loja, false) // a página de pedidos abriu: verificação feita (se havia)
                Navegador.guardarLogin()
                // Busca as compras da loja recém-conectada (no PC: AtualizarTudoAsync depois de conectar).
                AtualizacaoWorker.rodarAgora(context)
                delay(900) // dá para ver a confirmação
                aoVoltar()
            }
        }
    }

    DisposableEffect(web) {
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                carregando = true
                // O Google mostra "navegador não seguro" e não deixa seguir: volta e explica.
                if (loja.aviso != null && Uri.parse(url.orEmpty()).host.orEmpty().endsWith("accounts.google.com")) {
                    googleBloqueado = true
                    view.stopLoading()
                    view.loadUrl(loja.pagina)
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                carregando = false
                podeVoltar = view.canGoBack()
                url?.let { detector.aoCarregar(Uri.parse(it)) }
            }

            // Sites de página única (Shopee) trocam de endereço sem recarregar.
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                podeVoltar = view.canGoBack()
                url?.let { detector.aoCarregar(Uri.parse(it)) }
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                val nova = WebView(context).apply {
                    Navegador.configurar(this, janelas = true) {}
                    webViewClient = WebViewClient()
                    webChromeClient = object : WebChromeClient() {
                        override fun onCloseWindow(window: WebView) {
                            janela = null
                            window.destroy()
                            // Login feito na janela: a página da loja nem sempre percebe sozinha (Samsung).
                            // Abre a página de pedidos de novo, que agora vem logada.
                            if (!conectado) view.loadUrl(loja.pagina)
                        }
                    }
                }
                (resultMsg.obj as WebView.WebViewTransport).webView = nova
                resultMsg.sendToTarget()
                janela?.destroy()
                janela = nova
                return true
            }

            override fun onCloseWindow(window: WebView) = Unit
        }
        onDispose {
            janela?.destroy()
            Navegador.guardarLogin()
            web.stopLoading()
            web.destroy()
        }
    }
    LaunchedEffect(web) { web.loadUrl(loja.pagina) }

    BackHandler(enabled = janela != null) {
        val j = janela
        if (j != null && j.canGoBack()) {
            j.goBack()
        } else {
            janela = null
            j?.destroy()
            if (!conectado) web.loadUrl(loja.pagina)
        }
    }
    BackHandler(enabled = janela == null && podeVoltar && !conectado) { web.goBack() }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Conectar ${loja.nome}") },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
                actions = {
                    IconButton(onClick = { web.reload() }) { Icon(Icons.Outlined.Refresh, contentDescription = "Recarregar") }
                },
            )
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val extras = LocalCoresExtras.current
            Text(
                if (conectado) {
                    "✔ Conectado! Buscando seus pedidos…"
                } else if (googleBloqueado) {
                    "⚠ O Google não permite entrar com a conta Google dentro de apps. " +
                        "Entre com e-mail e senha (se a sua conta só tem Google, crie uma senha no site do ${loja.nome} pelo navegador)."
                } else if (loja.aviso != null) {
                    "Entre na sua conta da ${loja.nome}. ${loja.aviso} Sua senha vai direto para o site."
                } else {
                    "Entre na sua conta ${if (loja == Loja.PORTARIA) "do CPRO" else "da ${loja.nome}"} com e-mail e senha. " +
                        "Sua senha vai direto para o site — o app não vê nem guarda a senha."
                },
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        when {
                            conectado -> MaterialTheme.colorScheme.secondary
                            googleBloqueado -> Color(0xFFB3261E)
                            else -> extras.barra
                        },
                    )
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
            if (carregando) LinearProgressIndicator(Modifier.fillMaxWidth())
            Box(Modifier.fillMaxSize()) {
                AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
                janela?.let { j ->
                    // key: uma janela nova troca a view.
                    androidx.compose.runtime.key(j) { AndroidView(factory = { j }, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
    }
}

/**
 * Como a ConexaoForm do PC sabe que o login terminou: a página de pedidos abriu. Depois do login alguns
 * sites voltam para a página inicial: abre a página de pedidos de novo (até 3 vezes).
 */
private class DetectorDeLogin(private val loja: Loja) {
    var navegar: (String) -> Unit = {}
    var aoConectar: () -> Unit = {}
    private var feito = false
    private var paginaLogin: String? = null
    private var ultimaVolta: String? = null
    private var voltas = 0

    fun conectou() {
        if (feito) return
        feito = true
        aoConectar()
    }

    fun aoCarregar(u: Uri) {
        if (feito) return
        if (loja.logado(u)) {
            conectou()
            return
        }
        // A primeira página fora da de pedidos é a de login (mesmo sem "login" no endereço);
        // quando o endereço sai dela, o login terminou.
        val caminho = u.path.orEmpty()
        if (Regex("login|signin|sign-in|verify|captcha|ap/|otp", RegexOption.IGNORE_CASE).containsMatchIn(u.toString())) {
            if (paginaLogin == null) paginaLogin = caminho
        } else if (paginaLogin == null) {
            paginaLogin = caminho
        } else if (caminho != paginaLogin && u.host.orEmpty().endsWith(loja.dominio, true) && voltas < 3 && caminho != ultimaVolta) {
            voltas++
            ultimaVolta = caminho
            navegar(loja.pagina)
        }
    }
}
