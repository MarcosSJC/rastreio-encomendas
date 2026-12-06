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
  private bool _passouPeloLogin, _voltou;

  internal bool Conectado { get; private set; }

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
      _web.CoreWebView2.Navigate (_pagina);
    }
    catch (Exception ex)
    {
      _aviso.Text = "Não consegui abrir o navegador interno: " + ex.Message;
    }
  }

  private void AoCarregar ()
  {
    if (Conectado || _web.Source is not { } u)
      return;
    if (!_logado (u))
    {
      // Depois do login alguns sites voltam para a página inicial: abre a página de pedidos de novo.
      var pedido = new Uri (_pagina);
      if (Regex.IsMatch (u.AbsoluteUri, "login|signin|sign-in|verify|captcha|ap/|otp", RegexOptions.IgnoreCase))
        _passouPeloLogin = true;
      else if (_passouPeloLogin && u.Host == pedido.Host && !_voltou)
      {
        _voltou = true;
        _web.CoreWebView2.Navigate (_pagina);
      }
      return;
    }
    Conectado = true;
    _aviso.Text = "✔ Conectado! Buscando seus pedidos…";
    _aviso.BackColor = Theme.SecondaryDark;
    var t = new System.Windows.Forms.Timer { Interval = 900 };
    t.Tick += (_, _) => { t.Dispose (); Close (); };
    t.Start ();
  }
}
