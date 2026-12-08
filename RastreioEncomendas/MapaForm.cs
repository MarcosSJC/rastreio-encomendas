using Microsoft.Web.WebView2.WinForms;

namespace RastreioEncomendas;

/// <summary>
///     Entregador ao vivo: a página do envio do Mercado Livre (com o login do app) numa janela estreita colada
///     à direita da janela principal, mostrando só o mapa da página da compra.
/// </summary>
internal sealed class MapaForm : Form
{
  private readonly Form _dono;
  private readonly WebView2 _web = new () { Dock = DockStyle.Fill };
  private readonly string _pagina;

  /// <summary>
  ///     Procura o mapa (Google Maps: ".gm-style", também dentro de shadow DOM) e deixa só ele na tela: esconde os
  ///     irmãos de cada nível até o body e estica a cadeia de containers para a janela inteira.
  /// </summary>
  private const string SoMapa = """
    (() => {
      const achar = (raiz) => {
        const m = raiz.querySelector('.gm-style, [aria-roledescription="mapa"], [aria-roledescription="map"]');
        if (m) return m;
        for (const e of raiz.querySelectorAll('*')) if (e.shadowRoot) { const r = achar(e.shadowRoot); if (r) return r; }
        return null;
      };
      let mapa = achar(document);
      if (!mapa) return 'nao';
      // sobe até o container do mapa que tem tamanho próprio (o .gm-style fica dentro de alguns divs do componente)
      while (mapa.parentElement && mapa.parentElement !== document.body
             && mapa.parentElement.getBoundingClientRect().height - mapa.getBoundingClientRect().height < 4) mapa = mapa.parentElement;
      // a página "acha" que a tela tem 1400 px: o mapa ocupa só a largura real da janela
      const w = (window.__rastreioLargura || innerWidth) + 'px';
      if (mapa.dataset.rastreio === 'sozinho') {
        if (mapa.style.width !== w) { mapa.style.setProperty('width', w, 'important'); dispatchEvent(new Event('resize')); }
        return 'ok';
      }
      mapa.dataset.rastreio = 'sozinho';
      const cheio = (e) => { for (const [k, v] of [['display','block'],['position','fixed'],['inset','0'],['width',w],['height','100vh'],['max-width','none'],['max-height','none'],['margin','0'],['padding','0'],['z-index','2147483647'],['border-radius','0']]) e.style.setProperty(k, v, 'important'); };
      let e = mapa;
      while (e && e !== document.body) {
        if (e.parentElement) for (const irmao of e.parentElement.children) if (irmao !== e && irmao.tagName !== 'SCRIPT' && irmao.tagName !== 'STYLE') irmao.style.setProperty('visibility', 'hidden', 'important');
        e.style.setProperty('visibility', 'visible', 'important');
        e = e.parentElement;
      }
      cheio(mapa);
      document.documentElement.style.setProperty('overflow', 'hidden', 'important');
      dispatchEvent(new Event('resize'));
      return 'ok';
    })()
    """;

  /// <summary>
  ///     Roda antes da página: guarda cada mapa do Google criado nela (o Mercado Livre não deixa dar zoom; com o
  ///     mapa em mãos o app liga roda do mouse e botões + / −).
  /// </summary>
  private const string Captura = """
    (() => {
      window.__rastreioMapas = [];
      const t = setInterval(() => {
        const M = window.google && google.maps && google.maps.Map;
        if (!M || M.prototype.__rastreio) return;
        M.prototype.__rastreio = true;
        for (const n of ['get', 'set', 'setCenter', 'panTo', 'fitBounds', 'setZoom', 'setOptions', 'getZoom', 'getCenter', 'getBounds', 'notify']) {
          const o = M.prototype[n];
          if (typeof o !== 'function') continue;
          M.prototype[n] = function (...a) { if (!window.__rastreioMapas.includes(this)) window.__rastreioMapas.push(this); return o.apply(this, a); };
        }
        clearInterval(t);
      }, 100);
    })()
    """;

  /// <summary>Liga o zoom (roda do mouse sem Ctrl, duplo clique, botões + / −) nos mapas guardados.</summary>
  private const string Zoom = """
    (() => {
      let n = 0;
      for (const m of (window.__rastreioMapas || []))
        try {
          // O Mercado Livre trava o zoom (mínimo = máximo): destrava, mas sem mexer no zoom atual.
          if (m.get('minZoom') !== 3 || m.get('maxZoom') !== 21 || m.get('gestureHandling') !== 'greedy')
            m.setOptions({ minZoom: 3, maxZoom: 21, gestureHandling: 'greedy', zoomControl: true, scrollwheel: true, disableDoubleClickZoom: false, draggable: true });
          n++;
        } catch (e) { }
      return n;
    })()
    """;

  private readonly Label _aviso = new ()
  {
    Text = "Procurando o mapa…", Dock = DockStyle.Fill, TextAlign = ContentAlignment.MiddleCenter,
    BackColor = Color.White, Font = new Font ("Segoe UI", 11f)
  };

  private readonly System.Windows.Forms.Timer _procura = new () { Interval = 1500 };
  private int _tentativas;
  private bool _achou;        // o mapa já apareceu nesta página

  internal MapaForm (Form dono, Icon? icone, string titulo, string pagina)
  {
    _dono = dono;
    _pagina = pagina;
    Text = "📍 " + titulo;
    Icon = icone;
    ShowInTaskbar = false;
    FormBorderStyle = FormBorderStyle.SizableToolWindow;
    StartPosition = FormStartPosition.Manual;
    Owner = dono;
    Controls.Add (_aviso);
    Controls.Add (_web);
    _aviso.BringToFront ();
    Colar ();
    _procura.Tick += async (_, _) => await ProcurarMapaAsync ();
    dono.LocationChanged += AoMexer;
    dono.SizeChanged += AoMexer;
    FormClosed += (_, _) =>
    {
      _procura.Dispose ();
      dono.LocationChanged -= AoMexer;
      dono.SizeChanged -= AoMexer;
    };
  }

  private void AoMexer (object? s, EventArgs e)
  {
    if (_dono.WindowState == FormWindowState.Minimized || !_dono.Visible)
      Close ();
    else
      Colar ();
  }

  /// <summary>Encostado na borda direita da janela principal, com a mesma altura (ou por dentro, se não couber na tela).</summary>
  private void Colar ()
  {
    var largura = (int)(460 * DeviceDpi / 96.0);
    var tela = Screen.FromControl (_dono).WorkingArea;
    var b = _dono.Bounds;
    var x = b.Right + largura <= tela.Right ? b.Right : b.Right - largura;
    Bounds = new Rectangle (x, b.Top, largura, b.Height);
  }

  protected override async void OnShown (EventArgs e)
  {
    base.OnShown (e);
    try
    {
      await _web.EnsureCoreWebView2Async (await MercadoLivre.AmbienteAsync ());
      _web.CoreWebView2.NewWindowRequested += (_, a) => a.Handled = true; // links ficam aqui dentro
      await _web.CoreWebView2.AddScriptToExecuteOnDocumentCreatedAsync (Captura);
      // O mapa só existe no layout largo da página: o navegador da janela finge uma tela de 1400 px (sem diminuir
      // nada); depois o mapa é esticado só até a largura real da janela.
      await Emular ();
      _web.SizeChanged += async (_, _) => await Emular ();
      _web.CoreWebView2.NavigationCompleted += (_, _) =>
      {
        _tentativas = 0;
        _achou = false;
        _procura.Interval = 1500;
        _aviso.Visible = true;
        _procura.Start ();
      };
      _web.CoreWebView2.Navigate (_pagina);
    }
    catch (Exception ex)
    {
      _aviso.Text = "Não consegui abrir o mapa: " + ex.Message;
    }
  }

  /// <summary>Tela "larga" para a página (1400 px), com a altura real da janela, sem zoom.</summary>
  private async Task Emular ()
  {
    if (_web.CoreWebView2 is null || _web.ClientSize.Width == 0)
      return;
    var escala = DeviceDpi / 96.0;
    var largura = (int)(_web.ClientSize.Width / escala);
    var altura = (int)(_web.ClientSize.Height / escala);
    await _web.CoreWebView2.CallDevToolsProtocolMethodAsync ("Emulation.setDeviceMetricsOverride",
        $"{{\"width\":1400,\"height\":{altura},\"deviceScaleFactor\":0,\"mobile\":false,\"screenWidth\":1400,\"screenHeight\":{altura}}}");
    await _web.CoreWebView2.ExecuteScriptAsync ($"window.__rastreioLargura = {largura}");
  }

  /// <summary>Vigia o mapa o tempo todo: isola quando aparece e de novo se a página refizer a tela.</summary>
  private async Task ProcurarMapaAsync ()
  {
    if (_web.CoreWebView2 is null)
      return;
    await _web.CoreWebView2.ExecuteScriptAsync ($"window.__rastreioLargura = {(int)(_web.ClientSize.Width / (DeviceDpi / 96.0))}");
    var r = await _web.CoreWebView2.ExecuteScriptAsync (SoMapa);
    if (r.Contains ("ok"))
    {
      // Zoom liberado (a página trava de novo ao atualizar a posição do entregador: confere a cada segundo).
      await _web.CoreWebView2.ExecuteScriptAsync (Zoom);
      _procura.Interval = 1000;
      _tentativas = 0;
      _achou = true;
      _aviso.Visible = false;
      return;
    }
    if (_achou)
    {
      // O mapa sumiu (a página se refez sem ele): recarrega logo, que é o que traz o mapa de volta.
      _achou = false;
      _aviso.Text = "Atualizando o mapa…";
      _aviso.Visible = true;
      _web.CoreWebView2.Reload ();
      return;
    }
    // Às vezes a página carrega sem o mapa e só mostra ao abrir de novo: sem mapa por ~30 s, recarrega.
    if (++_tentativas == 20)
    {
      _aviso.Text = "O Mercado Livre ainda não mostra o mapa desta entrega." + Environment.NewLine
                    + "Ele aparece quando o entregador está perto. Tentando de novo…";
      _web.CoreWebView2.Reload ();
    }
  }
}
