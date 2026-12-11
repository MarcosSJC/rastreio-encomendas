using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.WinForms;

namespace RastreioEncomendas;

/// <summary>
///     Janela com o site de uma loja. O usuário entra na conta dele ali (a senha vai só para a loja);
///     o login fica guardado em %APPDATA%\RastreioEncomendas\navegador para as próximas consultas.
///     Fecha sozinha quando a página de pedidos abre.
/// </summary>
internal sealed class ConexaoForm : Form
{
  private readonly WebView2 _web = new () { Dock = DockStyle.Fill };
  private readonly Label _aviso = new ();
  private readonly string _pagina;
  private readonly Func<Uri, bool> _logado;
  private string? _paginaLogin, _ultimaVolta;
  private int _voltas;

  /// <summary>"www.amazon.com.br" → "amazon.com.br" (o login pode ser em outro subdomínio).</summary>
  private static string Dominio (string host) =>
      host.StartsWith ("www.", StringComparison.OrdinalIgnoreCase) || host.StartsWith ("acessar.", StringComparison.OrdinalIgnoreCase)
          ? host[(host.IndexOf ('.') + 1)..]
          : host;

  internal bool Conectado { get; private set; }

  /// <summary>
  ///     Guarda os cookies de sessão do site por 30 dias ao conectar (sites como o CPRO só têm cookie de
  ///     sessão, que some quando o navegador fecha).
  /// </summary>
  [System.ComponentModel.DesignerSerializationVisibility (System.ComponentModel.DesignerSerializationVisibility.Hidden)]
  internal bool ManterSessao { get; init; }

  /// <summary>
  ///     Para sites que mostram a página de pedidos por um instante antes de mandar para o login ou a verificação
  ///     (Shopee): em vez do endereço, o login é reconhecido por uma resposta (endereço, conteúdo) que a página recebe.
  /// </summary>
  [System.ComponentModel.DesignerSerializationVisibility (System.ComponentModel.DesignerSerializationVisibility.Hidden)]
  internal Func<string, string, bool>? LogadoPelaResposta { get; init; }

  public ConexaoForm (Icon? icone, string loja, string pagina, Func<Uri, bool> logado)
  {
    _pagina = pagina;
    _logado = logado;
    Text = "Conectar " + loja;
    Icon = icone;
    Font = new Font ("Segoe UI", 10f);
    AutoScaleMode = AutoScaleMode.None;
    var k = DeviceDpi / 96.0;
    ClientSize = new Size ((int)(1000 * k), (int)(760 * k));
    StartPosition = FormStartPosition.CenterScreen;

    _aviso.Dock = DockStyle.Top;
    _aviso.AutoSize = false;
    _aviso.Height = (int)(44 * k);
    _aviso.TextAlign = ContentAlignment.MiddleLeft;
    _aviso.Padding = new Padding ((int)(12 * k), 0, 0, 0);
    _aviso.BackColor = Theme.PrimaryVariant;
    _aviso.ForeColor = Color.White;
    _aviso.Text = $"Entre na sua conta da {loja}. Sua senha vai direto para o site deles — o app não vê nem guarda a senha.";

    Controls.Add (_web);
    Controls.Add (_aviso);
  }

  protected override void OnHandleCreated (EventArgs e)
  {
    base.OnHandleCreated (e);
    Theme.ApplyTitleBar (this);
  }

  protected override async void OnShown (EventArgs e)
  {
    base.OnShown (e);
    try
    {
      await _web.EnsureCoreWebView2Async (await MercadoLivre.AmbienteAsync ());
      _web.CoreWebView2.NavigationCompleted += (_, _) => AoCarregar ();
      // Sites de página única (Shopee) trocam de endereço sem recarregar.
      _web.CoreWebView2.SourceChanged += (_, _) => AoCarregar ();
      if (LogadoPelaResposta is not null)
        _web.CoreWebView2.WebResourceResponseReceived += AoReceber;
      _web.CoreWebView2.Navigate (_pagina);
    }
    catch (Exception ex)
    {
      _aviso.Text = "Não consegui abrir o navegador interno: " + ex.Message;
    }
  }

  private async void AoReceber (object? s, Microsoft.Web.WebView2.Core.CoreWebView2WebResourceResponseReceivedEventArgs e)
  {
    try
    {
      // Só as APIs: imagens e scripts da página não interessam.
      if (Conectado || e.Response.StatusCode != 200 || !e.Request.Uri.Contains ("/api/", StringComparison.OrdinalIgnoreCase))
        return;
      using var fluxo = await e.Response.GetContentAsync ();
      if (fluxo is null)
        return;
      using var leitor = new StreamReader (fluxo);
      if (LogadoPelaResposta! (e.Request.Uri, await leitor.ReadToEndAsync ()) && !Conectado && !IsDisposed)
        Conectou (new Uri (_pagina));
    }
    catch
    {
      // resposta sem conteúdo ou janela fechada: espera a próxima
    }
  }

  private void AoCarregar ()
  {
    if (Conectado || _web.Source is not { } u)
      return;
    if (LogadoPelaResposta is not null || !_logado (u))
    {
      // Depois do login alguns sites voltam para a página inicial: abre a página de pedidos de novo.
      // A primeira página fora dela é a de login (mesmo sem "login" no endereço); quando o endereço
      // sai dela, o login terminou.
      var pedido = new Uri (_pagina);
      if (Regex.IsMatch (u.AbsoluteUri, "login|signin|sign-in|verify|captcha|ap/|otp", RegexOptions.IgnoreCase))
        _paginaLogin ??= u.AbsolutePath;
      else if (_paginaLogin is null)
        _paginaLogin = u.AbsolutePath;
      else if (u.AbsolutePath != _paginaLogin && u.Host.EndsWith (Dominio (pedido.Host), StringComparison.OrdinalIgnoreCase)
               && _voltas < 3 && u.AbsolutePath != _ultimaVolta)
      {
        _voltas++;
        _ultimaVolta = u.AbsolutePath;
        _web.CoreWebView2.Navigate (_pagina);
      }
      return;
    }
    Conectou (u);
  }

  private void Conectou (Uri u)
  {
    Conectado = true;
    _aviso.Text = "✔ Conectado! Buscando seus pedidos…";
    _aviso.BackColor = Theme.SecondaryDark;
    if (ManterSessao)
      _ = GuardarSessaoAsync (u);
    var t = new System.Windows.Forms.Timer { Interval = 900 };
    t.Tick += (_, _) => { t.Dispose (); Close (); };
    t.Start ();
  }

  private Task GuardarSessaoAsync (Uri u) => GuardarSessaoAsync (_web.CoreWebView2.CookieManager, u);

  /// <summary>
  ///     Torna permanentes os cookies de sessão do site. Chamado ao conectar e depois de cada consulta: alguns
  ///     sites (Ultrafarma) trocam o cookie de login a cada visita, e o novo também nasce "de sessão".
  /// </summary>
  internal static async Task GuardarSessaoAsync (Microsoft.Web.WebView2.Core.CoreWebView2CookieManager cookies, Uri u)
  {
    try
    {
      foreach (var c in await cookies.GetCookiesAsync (u.GetLeftPart (UriPartial.Authority)))
        if (c.IsSession)
        {
          // 400 dias é o máximo que o navegador aceita para um cookie.
          c.Expires = DateTime.Now.AddDays (400);
          cookies.AddOrUpdateCookie (c);
        }
    }
    catch
    {
      // sem cookies para guardar: o login vale enquanto o app estiver aberto
    }
  }
}
