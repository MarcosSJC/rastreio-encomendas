package com.rastreio.app.data.conexoes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.rastreio.app.data.fontes.ConsultaException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.selects.onTimeout
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

/** Uma resposta que a própria página recebeu (Shopee, Rastreaê). */
data class Resposta(val url: String, val status: Int, val corpo: String)

/**
 * O navegador interno escondido (o WebView2 do PC): abre as páginas das lojas com o login que o usuário fez
 * na tela "Conectar" e lê o que elas mostram. O login fica guardado nos cookies do próprio WebView, que são
 * os mesmos da tela de conexão. Tudo aqui roda na thread principal (exigência do WebView).
 */
class Navegador private constructor(private val web: WebView) {
    private val respostas = Channel<Resposta>(Channel.UNLIMITED)
    private var carregou: CompletableDeferred<Unit>? = null

    /** O WebView do celular consegue ler as respostas que a página recebe (Shopee, Rastreaê). */
    var temCaptura = false
        private set

    /** Endereço atual da página. */
    val url: Uri? get() = web.url?.let(Uri::parse)

    /** Abre a página e espera terminar de carregar (até 40 s). Devolve false se não carregou. */
    suspend fun navegar(endereco: String): Boolean {
        val pronto = CompletableDeferred<Unit>()
        carregou = pronto
        web.loadUrl(endereco)
        return withTimeoutOrNull(40_000) { pronto.await() } != null
    }

    /** Roda um script na página e devolve o texto que ele retornar (null se retornar null). */
    suspend fun js(script: String): String? {
        val pronto = CompletableDeferred<String?>()
        web.evaluateJavascript(script) { pronto.complete(it) }
        val bruto = withTimeoutOrNull(20_000) { pronto.await() } ?: return null
        val v = runCatching { Json.parseToJsonElement(bruto) }.getOrNull() as? JsonPrimitive ?: return null
        return if (v.isString) v.content else if (bruto == "null") null else v.content
    }

    /**
     * Faz um GET de dentro da página, com o login dela (Samsung). O resultado fica numa variável da
     * página e é lido depois, porque evaluateJavascript não espera promessas. "ERRO 401" etc. em caso de erro.
     */
    suspend fun buscar(endereco: String): String {
        val chave = "__rastreio" + UUID.randomUUID().toString().replace("-", "")
        js(
            """
            window.$chave = null;
            fetch(${Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(endereco))}, { credentials: 'include', headers: { 'Accept': 'application/json' } })
              .then(r => r.ok ? r.text() : 'ERRO ' + r.status)
              .then(t => window.$chave = t, e => window.$chave = 'ERRO ' + e);
            null
            """.trimIndent(),
        )
        repeat(60) {
            delay(300)
            val r = js("window.$chave")
            if (r != null) {
                js("delete window.$chave; null")
                return r
            }
        }
        throw java.io.InterruptedIOException("sem resposta")
    }

    /**
     * Abre a página e devolve a primeira resposta capturada que passe no [filtro] assim que ela chegar, sem esperar
     * a página terminar de carregar (a Shopee: a lista de compras chega bem antes do fim da página). Se a página
     * carregar antes, espera mais [depois] ms, a não ser que [desistir] diga que não adianta (caiu no login).
     */
    suspend fun abrirECapturar(endereco: String, depois: Long, desistir: () -> Boolean, filtro: (String) -> Boolean): Resposta? {
        limparRespostas()
        val pronto = CompletableDeferred<Unit>()
        carregou = pronto
        web.loadUrl(endereco)
        // Até a página carregar (no máximo 40 s): a resposta, ou null quando carregou primeiro.
        var carregouPrimeiro = false
        val r = withTimeoutOrNull(40_000) {
            while (true) {
                val proxima = select<Resposta?> {
                    respostas.onReceive { it }
                    pronto.onAwait { null }
                }
                if (proxima == null) {
                    carregouPrimeiro = true
                    break
                }
                if (filtro(proxima.url) && proxima.status == 200) return@withTimeoutOrNull proxima
            }
            null
        }
        if (r != null) return r
        if (!carregouPrimeiro) return null
        // Carregou sem a resposta: espera mais um pouco, conferindo a cada meio segundo se a página foi parar
        // onde a resposta nunca vem (a Shopee carrega as compras e só depois pula para a verificação).
        val limite = System.currentTimeMillis() + depois
        while (System.currentTimeMillis() < limite) {
            if (desistir()) return null
            val proxima = select<Resposta?> {
                respostas.onReceive { it }
                onTimeout(500) { null }
            }
            if (proxima != null && filtro(proxima.url) && proxima.status == 200) return proxima
        }
        return null
    }

    /** Esquece as respostas capturadas até agora. */
    fun limparRespostas() {
        while (respostas.tryReceive().isSuccess) continue
    }

    /** Espera a próxima resposta capturada cujo endereço satisfaça o filtro. */
    suspend fun esperarResposta(milis: Long, filtro: (String) -> Boolean): Resposta? = withTimeoutOrNull(milis) {
        var r: Resposta
        do {
            r = respostas.receive()
        } while (!filtro(r.url) || r.status != 200)
        r
    }

    companion object {
        /**
         * Respostas que a página recebe e o app quer ler (a API que a própria loja chama). Só as páginas
         * destes sites conseguem mandar respostas para o app.
         */
        private val CAPTURAR = listOf(
            "/api/v4/order/get_all_order_and_checkout_list",
            "/api/v4/order/get_order_detail",
            "rastreae.api.mandae.com.br/v2/",
        )
        private val ORIGENS = setOf(
            "https://shopee.com.br", "https://*.shopee.com.br",
            "https://rastreae.com.br", "https://*.rastreae.com.br",
        )

        /** Avisa as respostas das APIs para o app (fetch e XMLHttpRequest), antes da página rodar. */
        private val SCRIPT_CAPTURA = """
            (() => {
              if (window.__rastreioCaptura || !window.RastreioPonte) return;
              window.__rastreioCaptura = true;
              const filtros = ${CAPTURAR.joinToString(",", "[", "]") { "'$it'" }};
              const quer = u => { u = String(u || ''); return filtros.some(f => u.indexOf(f) >= 0); };
              const enviar = (u, s, t) => { try { RastreioPonte.postMessage(JSON.stringify({ u: String(u), s, t: String(t || '') })); } catch (e) {} };
              const f0 = window.fetch;
              if (f0) window.fetch = function (...a) {
                const p = f0.apply(this, a);
                try {
                  const u = a[0] && a[0].url ? a[0].url : a[0];
                  if (quer(u)) p.then(r => r.clone().text().then(t => enviar(r.url || u, r.status, t))).catch(() => {});
                } catch (e) {}
                return p;
              };
              const abrir = XMLHttpRequest.prototype.open, mandar = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function (m, u) { this.__rastreioUrl = u; return abrir.apply(this, arguments); };
              XMLHttpRequest.prototype.send = function () {
                if (quer(this.__rastreioUrl)) this.addEventListener('load', () => {
                  try {
                    const t = this.responseType === 'json' ? JSON.stringify(this.response)
                      : (this.responseType === '' || this.responseType === 'text') ? this.responseText : '';
                    enviar(this.responseURL || this.__rastreioUrl, this.status, t);
                  } catch (e) {}
                });
                return mandar.apply(this, arguments);
              };
            })();
        """.trimIndent()

        private var agente: String? = null

        /**
         * Navegador "de computador", com a versão do Chrome do próprio celular: as lojas mostram as mesmas
         * páginas que no PC (os leitores foram feitos para elas).
         */
        fun agente(context: Context): String = agente ?: run {
            val padrao = WebSettings.getDefaultUserAgent(context)
            val chrome = Regex("Chrome/([\\d.]+)").find(padrao)?.groupValues?.get(1) ?: "131.0.0.0"
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/$chrome Safari/537.36"
                .also { agente = it }
        }

        /** Mesmas configurações para a tela de conexão e para as leituras escondidas. */
        @SuppressLint("SetJavaScriptEnabled")
        fun configurar(web: WebView, janelas: Boolean = false, aoResponder: (Resposta) -> Unit): Boolean {
            web.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                userAgentString = agente(web.context)
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                // Tela de conexão: o login de algumas lojas abre numa janela (Samsung Account).
                setSupportMultipleWindows(janelas)
                javaScriptCanOpenWindowsAutomatically = janelas
            }
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(web, true)
            }
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
            ) {
                return false // WebView antigo: Shopee e Rastreaê não conseguem ler as compras
            }
            WebViewCompat.addWebMessageListener(web, "RastreioPonte", ORIGENS) { _, mensagem, _, _, _ ->
                val o = runCatching { Json.parseToJsonElement(mensagem.data ?: "") as JsonObject }.getOrNull()
                    ?: return@addWebMessageListener
                val url = o["u"]?.jsonPrimitive?.content ?: return@addWebMessageListener
                if (CAPTURAR.none { url.contains(it) }) return@addWebMessageListener
                aoResponder(
                    Resposta(url, runCatching { o["s"]!!.jsonPrimitive.int }.getOrDefault(0), o["t"]?.jsonPrimitive?.content ?: ""),
                )
            }
            WebViewCompat.addDocumentStartJavaScript(web, SCRIPT_CAPTURA, ORIGENS)
            return true
        }

        /**
         * Sai da conta da loja neste app: expira os cookies dos sites dela (no próprio site e no domínio
         * principal) e apaga o que a página guardou (localStorage, onde o Rastreaê guarda o login).
         */
        suspend fun sair(loja: Loja) = withContext(Dispatchers.Main) {
            val cm = CookieManager.getInstance()
            // O login pode estar num caminho do site (Samsung: cookies em "/br"): olha também a página da loja.
            for (endereco in loja.sites + loja.pagina) {
                val u = Uri.parse(endereco)
                val host = u.host.orEmpty()
                val partes = host.split('.')
                // "shop.samsung.com" → "samsung.com"; "www.amazon.com.br" → "amazon.com.br"
                val dominio = (if (partes.size > 2 && host.endsWith(".com.br")) partes.takeLast(3) else partes.takeLast(2))
                    .joinToString(".")
                val caminhos = mutableListOf("/")
                u.pathSegments.fold("") { acc, seg -> "$acc/$seg".also { caminhos += it } }
                val nomes = cm.getCookie(endereco).orEmpty().split(';')
                    .map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.toSet()
                for (nome in nomes) {
                    for (caminho in caminhos) {
                        for (dom in listOf("", "; Domain=$host", "; Domain=.$dominio")) {
                            cm.setCookie("${u.scheme}://$host$caminho", "$nome=; Max-Age=0; Path=$caminho$dom")
                        }
                    }
                }
                android.webkit.WebStorage.getInstance().deleteOrigin("${u.scheme}://$host")
            }
            cm.flush()
        }

        /**
         * Grava os cookies (o login) no disco. Chamado ao conectar e depois de cada leitura de loja.
         *
         * Diferente do PC: lá o WebView2 apaga os cookies "de sessão" ao fechar, e o app regrava cada um com
         * validade de 400 dias. O WebView do Android guarda os de sessão em disco também — conferido em 07/12/2026:
         * os 41 cookies de sessão das lojas continuaram iguais depois de fechar o app à força. Não regravar
         * aqui: o Android só mostra nome e valor (sem domínio, caminho, HttpOnly), então a cópia ficaria
         * duplicada ao lado do original e, quando o site trocasse o original, a cópia velha estragaria o login.
         */
        fun guardarLogin() = CookieManager.getInstance().flush()

        /** Abre um navegador escondido, roda [bloco] e fecha. */
        suspend fun <T> usar(context: Context, bloco: suspend Navegador.() -> T): T = withContext(Dispatchers.Main) {
            val web = WebView(context.applicationContext)
            // Sem janela: dá um tamanho de tela de computador para a página montar como no PC.
            web.measure(
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, 1280, 2400)
            val nav = Navegador(web)
            nav.temCaptura = configurar(web) { nav.respostas.trySend(it) }
            web.webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) = Unit
                override fun onPageFinished(view: WebView?, url: String?) {
                    nav.carregou?.complete(Unit)
                }
            }
            try {
                nav.bloco()
            } finally {
                guardarLogin()
                web.stopLoading()
                web.destroy()
            }
        }

        /** Para os leitores: "login expirou" e "não respondeu" viram mensagens para o usuário. */
        fun naoRespondeu(loja: String): Nothing = throw java.io.IOException("$loja não respondeu")

        fun erro(mensagem: String): Nothing = throw ConsultaException(mensagem)

        /** A loja pediu verificação (captcha): o app avisa uma vez e marca a loja até a pessoa resolver. */
        fun verificacao(mensagem: String): Nothing = throw com.rastreio.app.data.fontes.VerificacaoException(mensagem)
    }
}
