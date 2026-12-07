using Microsoft.Web.WebView2.WinForms;

namespace RastreioEncomendas;

/// <summary>
///     Janela com o site do Mercado Livre. O usuário entra na conta dele ali (a senha vai só para o Mercado Livre);
///     o login fica guardado em %APPDATA%\RastreioEncomendas\navegador para as próximas consultas.
/// </summary>
internal sealed class MercadoLivreForm : Form
{
  private readonly WebView2 _web = new () { Dock = DockStyle.Fill };
  private readonly Label _aviso = new ();

  /// <summary>Verdadeiro quando a página de compras abriu (login feito).</summary>
  internal bool Conectado { get; private set; }

  public MercadoLivreForm (Icon? icone)
  {
    Text = "Conectar Mercado Livre";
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
    _aviso.Text = "Entre na sua conta do Mercado Livre. Sua senha vai direto para o site deles — o app não vê nem guarda a senha.";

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
      _web.CoreWebView2.Navigate (MercadoLivre.PaginaCompras);
    }
    catch (Exception ex)
    {
      _aviso.Text = "Não consegui abrir o navegador interno: " + ex.Message;
    }
  }

  private bool NaPaginaDeCompras =>
      _web.Source is { } u && u.Host.StartsWith ("myaccount.mercadolivre", StringComparison.OrdinalIgnoreCase)
                           && u.AbsolutePath.Contains ("my_purchases", StringComparison.OrdinalIgnoreCase);

  private void AoCarregar ()
  {
    if (!NaPaginaDeCompras)
      return;
    if (Conectado)
      return;
    Conectado = true;
    _ = ConexaoForm.GuardarSessaoAsync (_web.CoreWebView2.CookieManager, _web.Source);
    _aviso.Text = "✔ Conectado! Buscando suas compras…";
    _aviso.BackColor = Theme.SecondaryDark;
    // Login detectado: fecha sozinha depois de um instante (dá para ver a confirmação).
    var t = new System.Windows.Forms.Timer { Interval = 900 };
    t.Tick += (_, _) => { t.Dispose (); Close (); };
    t.Start ();
  }
}
