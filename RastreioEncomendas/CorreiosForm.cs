namespace RastreioEncomendas;

/// <summary>Liga os Correios pelo PacoteVício: a pessoa cria a conta no site e cola aqui a chave.</summary>
internal sealed class CorreiosForm : Form
{
  private readonly Configuracoes _config;
  private readonly TextBox _chave = new () { UseSystemPasswordChar = true };
  private readonly Button _conectar = new () { Text = "Conectar" };
  private readonly Button _desligar = new () { Text = "Desligar" };
  private readonly Button _fechar = new () { Text = "Fechar" };
  private readonly Label _situacao = new ();

  /// <summary>A chave foi salva agora: vale atualizar a lista.</summary>
  public bool Conectou { get; private set; }

  public CorreiosForm (Icon? icone, Configuracoes config)
  {
    _config = config;
    Text = "Correios pelo PacoteVício";
    Icon = icone;
    Font = new Font ("Segoe UI", 10f);
    AutoScaleMode = AutoScaleMode.None;
    var k = DeviceDpi / 96.0;
    int Px (int v) => (int)Math.Round (v * k);
    FormBorderStyle = FormBorderStyle.FixedDialog;
    MaximizeBox = MinimizeBox = false;
    ShowInTaskbar = false;
    StartPosition = FormStartPosition.CenterParent;
    BackColor = Color.White;
    AutoSize = true;
    AutoSizeMode = AutoSizeMode.GrowAndShrink;

    var largura = Px (560);
    var raiz = new TableLayoutPanel
    {
      AutoSize = true, ColumnCount = 1, Padding = new Padding (Px (20), Px (16), Px (20), Px (16)), Dock = DockStyle.Fill
    };
    raiz.Controls.Add (new Label
    {
      Text = "📦  Rastrear Correios pelo PacoteVício", AutoSize = true, ForeColor = Theme.Primary,
      Font = new Font ("Segoe UI Semibold", 13f), Margin = new Padding (0, 0, 0, Px (10))
    });
    raiz.Controls.Add (new Label
    {
      AutoSize = true, MaximumSize = new Size (largura, 0), Margin = new Padding (0, 0, 0, Px (6)),
      Text = "1. Crie a conta grátis em painel.pacotevicio.dev e confirme o telefone."
             + Environment.NewLine + "2. No painel, clique em criar chave e copie a chave."
             + Environment.NewLine + "3. Cole a chave abaixo e clique em Conectar."
    });
    var link = new LinkLabel { Text = "Abrir o PacoteVício", AutoSize = true, Margin = new Padding (0, 0, 0, Px (12)), LinkColor = Theme.Primary };
    link.LinkClicked += (_, _) =>
        System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (Correios.PaginaCadastro) { UseShellExecute = true });
    raiz.Controls.Add (link);
    raiz.Controls.Add (new Label { Text = "Chave", AutoSize = true, Margin = new Padding (0, 0, 0, Px (2)) });
    _chave.Width = largura;
    _chave.Margin = new Padding (0, 0, 0, Px (12));
    raiz.Controls.Add (_chave);
    _situacao.AutoSize = true;
    _situacao.MaximumSize = new Size (largura, 0);
    _situacao.Margin = new Padding (0, 0, 0, Px (14));
    raiz.Controls.Add (_situacao);

    var botoes = new FlowLayoutPanel { AutoSize = true, WrapContents = false, Margin = new Padding (0) };
    foreach (var b in new[] { _conectar, _desligar, _fechar })
    {
      b.AutoSize = true;
      b.Padding = new Padding (Px (10), Px (2), Px (10), Px (2));
      b.Margin = new Padding (0, 0, Px (8), 0);
      botoes.Controls.Add (b);
    }
    Theme.StylePrimaryButton (_conectar);
    Theme.StyleOutlineButton (_desligar);
    Theme.StyleOutlineButton (_fechar);
    raiz.Controls.Add (botoes);
    Controls.Add (raiz);

    _conectar.Click += async (_, _) => await ConectarAsync ();
    _desligar.Click += (_, _) =>
    {
      _config.PacoteVicioChaveProtegida = Correios.ChaveProtegida = "";
      _config.Salvar ();
      Mostrar ();
    };
    _fechar.Click += (_, _) => Close ();
    AcceptButton = _conectar;
    CancelButton = _fechar;
    Mostrar ();
  }

  private void Mostrar (string? mensagem = null)
  {
    var ligado = _config.PacoteVicioChaveProtegida.Length > 0;
    _desligar.Enabled = ligado;
    _situacao.ForeColor = ligado ? Theme.Delivered : Theme.Muted;
    _situacao.Text = mensagem ?? (ligado ? "✔ Ligado: a chave está guardada neste PC." : "Desligado.");
  }

  private async Task ConectarAsync ()
  {
    var chave = _chave.Text.Trim ();
    if (chave.Length == 0)
    {
      Mostrar ("Cole a chave do PacoteVício.");
      return;
    }
    _conectar.Enabled = false;
    try
    {
      Mostrar ("Conferindo a chave…");
      await Correios.ConferirChaveAsync (chave);
      _config.PacoteVicioChaveProtegida = Correios.ChaveProtegida = Correios.Proteger (chave);
      _config.Salvar ();
      Conectou = true;
      _chave.Clear ();
      Mostrar ("✔ Conectado.");
    }
    catch (Exception ex)
    {
      Mostrar (ex is HttpRequestException or TaskCanceledException ? "Sem resposta do PacoteVício. Tente de novo." : ex.Message);
    }
    finally
    {
      _conectar.Enabled = true;
    }
  }
}
