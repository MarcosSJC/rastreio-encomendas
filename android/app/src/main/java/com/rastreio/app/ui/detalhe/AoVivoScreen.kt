package com.rastreio.app.ui.detalhe

import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.rastreio.app.data.conexoes.Navegador
import com.rastreio.app.modelo.nome
import com.rastreio.app.ui.comum.appContainer
import com.rastreio.app.ui.comum.coresDaBarra
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlin.coroutines.resume

/**
 * "Ver ao vivo": o mapa do entregador do Mercado Livre (a janela ao lado do app no PC).
 *
 * O mapa só existe no layout largo da página da compra (/status). Então a página "tem" 1400 px de largura
 * (viewport width=1400 na escala 1, mais innerWidth/screen/matchMedia respondendo 1400), sem diminuir a página:
 * quando o mapa aparece, ele é isolado (o resto da página fica invisível) e preso no canto, do tamanho real da
 * tela, então as letras ficam no tamanho normal. A cada segundo isso é refeito, se a página refizer a tela.
 * O ML trava o zoom do mapa (minZoom = maxZoom = 15): o script do começo da página pega a instância do Google Maps
 * e destrava o zoom a cada segundo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AoVivoScreen(id: Long, aoVoltar: () -> Unit) {
    val context = LocalContext.current
    val c = appContainer()
    val pacote by remember(id) { c.pacotes.observar(id) }.collectAsState(initial = null)
    var fase by remember { mutableStateOf(Fase.PROCURANDO) }
    var carregando by remember { mutableStateOf(true) }
    var recarregar by remember { mutableIntStateOf(0) }
    /** Conta as páginas carregadas: quando a página recarrega, a procura recomeça do zero. */
    var paginas by remember { mutableIntStateOf(0) }

    val web = remember {
        WebView(context).apply {
            Navegador.configurar(this) {}
            settings.setSupportMultipleWindows(false) // links que abririam janela nova ficam aqui
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(this, SCRIPT_INICIO, ORIGENS)
            }
        }
    }
    DisposableEffect(web) {
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                carregando = true
                paginas++
            }

            override fun onPageFinished(view: WebView, url: String?) {
                carregando = false
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.url.scheme !in setOf("http", "https") // app do ML, intent:… — fica na página
        }
        onDispose {
            Navegador.guardarLogin()
            web.stopLoading()
            web.destroy()
        }
    }

    val link = pacote?.link
    LaunchedEffect(link, recarregar) {
        if (link == null) return@LaunchedEffect
        fase = Fase.PROCURANDO
        web.loadUrl(link)
        // Às vezes a página carrega sem o mapa e só mostra ao abrir de novo (como no PC): depois de ~30 s
        // seguidos sem mapa, recarrega; a contagem recomeça a cada página carregada.
        var semMapa = 0
        var pagina = paginas
        while (true) {
            delay(1000)
            if (pagina != paginas) {
                pagina = paginas
                semMapa = 0
            }
            // Tamanho real da tela em px de CSS (a página está na escala 1: 1 px de CSS = 1 dp).
            val d = web.resources.displayMetrics.density
            val info = web.rodar("window.__rastreioTela = { w: ${(web.width / d).toInt()}, h: ${(web.height / d).toInt()} };" + SCRIPT_ISOLAR)
            if (info == null) continue // a página não respondeu (trocando de página): não conta como "sem mapa"
            val isolado = info.get("isolado")?.let { (it as? JsonPrimitive)?.booleanOrNull } == true
            val nova = when {
                isolado -> Fase.MAPA.also { semMapa = 0 }
                fase == Fase.MAPA -> {
                    // De tempo em tempo a página se refaz sem o mapa: recarrega na hora, como no PC.
                    semMapa = 0
                    web.reload()
                    Fase.ATUALIZANDO
                }
                ++semMapa >= SEM_MAPA_RECARREGA -> {
                    semMapa = 0
                    web.reload()
                    Fase.SEM_MAPA // fica com "Tentando de novo…" enquanto recarrega, sem piscar
                }
                fase == Fase.SEM_MAPA || fase == Fase.ATUALIZANDO -> fase
                else -> Fase.PROCURANDO
            }
            if (nova != fase) Log.i("AoVivo", "$nova mapas=${info.num("mapas")} zoom=${info.num("zoom")} min=${info.num("min")} max=${info.num("max")}")
            fase = nova
        }
    }

    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Ao vivo", maxLines = 1)
                        Text(
                            pacote?.nome.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                colors = coresDaBarra(),
                navigationIcon = {
                    IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Voltar") }
                },
                actions = {
                    IconButton(onClick = { recarregar++ }) { Icon(Icons.Outlined.Refresh, contentDescription = "Recarregar") }
                },
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AndroidView(factory = { web }, modifier = Modifier.fillMaxSize())
            if (fase != Fase.MAPA) {
                // Cobre a página enquanto o mapa não está isolado (ela aparece minúscula, no layout largo).
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        when (fase) {
                            Fase.SEM_MAPA -> "O Mercado Livre ainda não mostra o mapa desta entrega. Ele aparece quando o entregador está perto. Tentando de novo…"
                            Fase.ATUALIZANDO -> "Atualizando o mapa…"
                            else -> "Procurando o mapa…"
                        },
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(32.dp),
                    )
                }
            }
            if (carregando) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
        }
    }
}

private enum class Fase { PROCURANDO, MAPA, ATUALIZANDO, SEM_MAPA }

/** Segundos seguidos sem mapa até recarregar a página (o PC: 20 tentativas de 1,5 s). */
private const val SEM_MAPA_RECARREGA = 30

private fun JsonObject.num(nome: String): Double? = (get(nome) as? JsonPrimitive)?.doubleOrNull

/** Roda um script que devolve um texto JSON e lê o objeto (null se a página não respondeu). */
private suspend fun WebView.rodar(script: String): JsonObject? = suspendCancellableCoroutine { cont ->
    evaluateJavascript(script) { r ->
        // evaluateJavascript devolve o texto como JSON (entre aspas): primeiro tira as aspas, depois lê o objeto.
        val texto = runCatching { (Json.parseToJsonElement(r ?: "null") as? JsonPrimitive)?.content }.getOrNull()
        cont.resume(texto?.let { runCatching { Json.parseToJsonElement(it) as? JsonObject }.getOrNull() })
    }
}

private val ORIGENS = setOf("https://*.mercadolivre.com.br", "https://mercadolivre.com.br")

/**
 * Roda antes da página: força a largura de 1300 px (o mapa só existe no layout largo) e pega as instâncias do
 * Google Maps trocando métodos do prototype (pega também o mapa já criado, que chama get/set o tempo todo);
 * a cada segundo destrava o zoom que o ML trava em 15.
 */
private val SCRIPT_INICIO = """
(function () {
  if (window.__rastreioAoVivo) return;
  window.__rastreioAoVivo = true;

  // Página larga na escala normal: o layout tem 1400 px, a tela mostra o canto esquerdo (onde o mapa fica preso).
  var VIEWPORT = 'width=1400, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no';
  function viewport() {
    var ms = document.querySelectorAll('meta[name="viewport"]');
    if (!ms.length && document.head) {
      var m = document.createElement('meta');
      m.name = 'viewport';
      document.head.appendChild(m);
      ms = [m];
    }
    for (var i = 0; i < ms.length; i++) if (ms[i].content !== VIEWPORT) ms[i].content = VIEWPORT;
  }
  window.__rastreioViewport = viewport;

  // A página acha que a tela tem 1400 px (como no PC): assim ela não troca para o layout de celular, que não tem
  // o mapa, quando a largura volta à do celular para as letras ficarem nítidas.
  var LARGURA = 1400;
  function fixa(obj, nome) {
    try { Object.defineProperty(obj, nome, { get: function () { return LARGURA; }, configurable: true }); } catch (e) {}
  }
  fixa(window, 'innerWidth');
  fixa(window, 'outerWidth');
  if (window.Screen) { fixa(Screen.prototype, 'width'); fixa(Screen.prototype, 'availWidth'); }
  var mmOriginal = window.matchMedia;
  window.matchMedia = function (q) {
    var partes = String(q).toLowerCase().split(/\s+and\s+/);
    var so = true, ok = true;
    for (var i = 0; i < partes.length; i++) {
      var t = partes[i].trim();
      if (t === 'screen' || t === 'all' || t === 'only screen') continue;
      var m = /^\(\s*(min|max)-width\s*:\s*([\d.]+)px\s*\)$/.exec(t);
      if (!m) { so = false; break; }
      var n = parseFloat(m[2]);
      if (m[1] === 'min' ? LARGURA < n : LARGURA > n) ok = false;
    }
    if (!so) return mmOriginal.call(window, q);
    var nada = function () {};
    return { matches: ok, media: String(q), onchange: null, addListener: nada, removeListener: nada,
             addEventListener: nada, removeEventListener: nada, dispatchEvent: function () { return false; } };
  };
  new MutationObserver(function (lista) {
    for (var i = 0; i < lista.length; i++) {
      var n = lista[i].target;
      if (n === document.head || n === document.documentElement || (n.tagName === 'META')) { viewport(); return; }
    }
  }).observe(document, { childList: true, subtree: true, attributes: true, attributeFilter: ['content'] });
  document.addEventListener('DOMContentLoaded', viewport);

  window.__rastreioMapas = [];
  var procura = setInterval(function () {
    var G = window.google && window.google.maps && window.google.maps.Map;
    if (!G) return;
    clearInterval(procura);
    var P = G.prototype;
    ['get', 'set', 'setCenter', 'panTo', 'fitBounds', 'setZoom', 'setOptions', 'getZoom', 'getCenter', 'getBounds', 'notify']
      .forEach(function (nome) {
        var original = P[nome];
        if (typeof original !== 'function') return;
        P[nome] = function () {
          if (this instanceof G && window.__rastreioMapas.indexOf(this) < 0) window.__rastreioMapas.push(this);
          return original.apply(this, arguments);
        };
      });
    setInterval(function () {
      window.__rastreioMapas.forEach(function (m) {
        try {
          if (m.get('minZoom') !== 3 || m.get('maxZoom') !== 21 || m.get('gestureHandling') !== 'greedy')
            m.setOptions({ minZoom: 3, maxZoom: 21, gestureHandling: 'greedy', zoomControl: true,
                           scrollwheel: true, disableDoubleClickZoom: false, draggable: true });
        } catch (e) {}
      });
    }, 1000);
  }, 100);
})();
""".trimIndent()

/**
 * Acha o mapa (também dentro de shadow roots), sobe até o container de mesma altura, esconde o resto da página
 * e estica o container na tela toda. Devolve {achou, isolado, mapas, zoom, min, max} para a tela e para depurar.
 */
private val SCRIPT_ISOLAR = """
(function () {
  function acha(raiz) {
    var e = raiz.querySelector('.gm-style, [aria-roledescription="map"], [aria-roledescription="mapa"]');
    if (e) return e;
    var todos = raiz.querySelectorAll('*');
    for (var i = 0; i < todos.length; i++) {
      if (todos[i].shadowRoot) { var r = acha(todos[i].shadowRoot); if (r) return r; }
    }
    return null;
  }
  function pai(e) {
    if (e.parentElement) return e.parentElement;
    var r = e.getRootNode && e.getRootNode();
    return r && r.host ? r.host : null;
  }
  var info = { mapas: (window.__rastreioMapas || []).length };
  try {
    var m0 = window.__rastreioMapas && window.__rastreioMapas[0];
    if (m0) { info.zoom = m0.getZoom(); info.min = m0.get('minZoom'); info.max = m0.get('maxZoom'); }
  } catch (e) {}

  // Com a página larga na escala 1, o WebView calcula 100vh (e o 100% do html) como 0: o layout de mapa do ML
  // (body com height: 100dvh) ficava sem altura e o mapa não aparecia. Fixa a altura real da tela.
  var tela = window.__rastreioTela || { w: window.visualViewport ? visualViewport.width : 400, h: window.visualViewport ? visualViewport.height : 700 };
  var alt = document.getElementById('rastreio-altura');
  if (!alt && document.head) { alt = document.createElement('style'); alt.id = 'rastreio-altura'; document.head.appendChild(alt); }
  var css = 'html, body { height: ' + tela.h + 'px !important; }';
  if (alt && alt.textContent !== css) { alt.textContent = css; window.dispatchEvent(new Event('resize')); }

  var feito = document.querySelector('[data-rastreio-mapa]');
  var SELETOR = '.gm-style, [aria-roledescription="map"], [aria-roledescription="mapa"]';
  var mapa = feito && feito.getBoundingClientRect().height > 50 ? (feito.matches(SELETOR) ? feito : acha(feito)) : null;
  if (!mapa) mapa = acha(document);
  info.achou = !!mapa;
  if (!mapa || mapa.getBoundingClientRect().height < 50) return JSON.stringify(info);

  var c = mapa;
  var p = pai(c);
  if (feito && (feito === mapa || feito.contains(mapa))) { c = feito; p = null; }
  while (p && p !== document.body && p !== document.documentElement &&
         Math.abs(p.getBoundingClientRect().height - c.getBoundingClientRect().height) < 2) {
    c = p; p = pai(c);
  }
  if (feito && feito !== c) feito.removeAttribute('data-rastreio-mapa');
  c.setAttribute('data-rastreio-mapa', '1');

  var el = c;
  while (el && el !== document.body && el !== document.documentElement) {
    var dono = pai(el);
    if (!dono) break;
    var irmaos = (dono.shadowRoot && el.getRootNode() === dono.shadowRoot) ? dono.shadowRoot.children : dono.children;
    for (var i = 0; i < irmaos.length; i++) {
      if (irmaos[i] !== el) irmaos[i].style.setProperty('visibility', 'hidden', 'important');
    }
    el.style.setProperty('visibility', 'visible', 'important');
    el = dono;
  }
  var s = c.style;
  [['position', 'fixed'], ['top', '0'], ['left', '0'], ['right', 'auto'], ['bottom', 'auto'],
   ['width', tela.w + 'px'], ['height', tela.h + 'px'], ['min-width', '0'], ['min-height', '0'],
   ['max-width', 'none'], ['max-height', 'none'], ['margin', '0'], ['padding', '0'], ['z-index', '2147483647'],
   ['transform', 'none']].forEach(function (x) { s.setProperty(x[0], x[1], 'important'); });
  if (!document.getElementById('rastreio-trava')) {
    var st = document.createElement('style');
    st.id = 'rastreio-trava';
    st.textContent = 'html, body { overflow: hidden !important; }';
    document.head.appendChild(st);
  }
  if (window.scrollX || window.scrollY) window.scrollTo(0, 0);
  var tam = tela.w + 'x' + tela.h;
  if (c.__rastreioTam !== tam) {
    c.__rastreioTam = tam;
    window.dispatchEvent(new Event('resize')); // o Google Maps redesenha no tamanho novo
  }
  info.isolado = true;
  return JSON.stringify(info);
})();
""".trimIndent()
