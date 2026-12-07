namespace RastreioEncomendas;

/// <summary>
///     Liga os avisos ao e-mail: a pessoa informa a conta dela e uma "senha de app" (criada na própria conta);
///     o app manda os avisos dessa conta para ela mesma (ou para outro endereço).
/// </summary>
internal sealed class EmailForm : Form
{
  private readonly Configuracoes _config;
  private readonly TextBox _conta = new ();
  private readonly TextBox _senha = new ();
  private readonly TextBox _para = new ();
  private readonly Button _conectar = new ();
  private readonly Button _teste = new ();
  private readonly Button _desligar = new ();
  private readonly Button _fechar = new ();
  private readonly Label _situacao = new ();
  private readonly double _k;

  private int Px (int v) => (int)Math.Round (v * _k);

  public EmailForm (Icon? icone, Configuracoes config)
  {
    _config = config;
    Text = "Avisos por e-mail";
    Icon = icone;
    Font = new Font ("Segoe UI", 10f);
    AutoScaleMode = AutoScaleMode.None;
    _k = DeviceDpi / 96.0;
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
      Text = "✉  Receber os avisos por e-mail", AutoSize = true, ForeColor = Theme.Primary,
      Font = new Font ("Segoe UI Semibold", 13f), Margin = new Padding (0, 0, 0, Px (10))
    });
    raiz.Controls.Add (new Label
    {
      AutoSize = true, MaximumSize = new Size (largura, 0), Margin = new Padding (0, 0, 0, Px (6)),
      Text = "Os avisos saem da sua própria conta de e-mail. A conta precisa de uma \"senha de app\" (não a senha normal):"
             + Environment.NewLine + "1. Na Conta Google, ative a verificação em duas etapas (se ainda não tiver)."
             + Environment.NewLine + "2. Abra \"Senhas de app\", crie uma com o nome Rastreio e copie as 16 letras."
             + Environment.NewLine + "3. Cole abaixo e clique em Conectar. A senha fica só neste PC, protegida pelo Windows."
    });
    var link = new LinkLabel { Text = "Abrir \"Senhas de app\" do Google", AutoSize = true, Margin = new Padding (0, 0, 0, Px (12)), LinkColor = Theme.Primary };
    link.LinkClicked += (_, _) =>
        System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (Email.PaginaSenhaGmail) { UseShellExecute = true });
    raiz.Controls.Add (link);

    void Campo (string rotulo, TextBox t, string valor, string exemplo)
    {
      raiz.Controls.Add (new Label { Text = rotulo, AutoSize = true, Margin = new Padding (0, 0, 0, Px (2)) });
      t.Width = largura;
      t.Margin = new Padding (0, 0, 0, Px (10));
      t.Text = valor;
      t.PlaceholderText = exemplo;
      raiz.Controls.Add (t);
    }
    Campo ("Seu e-mail (a conta que envia)", _conta, config.EmailConta, "ex.: voce@gmail.com");
    _senha.UseSystemPasswordChar = true;
    Campo ("Senha de app", _senha, "", Email.Ligado (config) ? "(guardada — cole outra só se quiser trocar)" : "16 letras");
    Campo ("Mandar para (deixe vazio para mandar para você mesmo)", _para, config.EmailPara, "");

    _situacao.AutoSize = true;
    _situacao.MaximumSize = new Size (largura, 0);
    _situacao.Margin = new Padding (0, Px (2), 0, Px (14));
    raiz.Controls.Add (_situacao);

    var botoes = new FlowLayoutPanel { AutoSize = true, WrapContents = false, Margin = new Padding (0) };
    foreach (var (b, texto) in new[] { (_conectar, "Conectar"), (_teste, "Enviar teste"), (_desligar, "Desligar"), (_fechar, "Fechar") })
    {
      b.Text = texto;
      b.AutoSize = true;
      b.Padding = new Padding (Px (10), Px (2), Px (10), Px (2));
      b.Margin = new Padding (0, 0, Px (8), 0);
      botoes.Controls.Add (b);
    }
    Theme.StylePrimaryButton (_conectar);
    Theme.StyleOutlineButton (_teste);
    Theme.StyleOutlineButton (_desligar);
    Theme.StyleOutlineButton (_fechar);
    raiz.Controls.Add (botoes);
    Controls.Add (raiz);

    _conectar.Click += async (_, _) => await ConectarAsync ();
    _teste.Click += async (_, _) => await TestarAsync ();
    _desligar.Click += (_, _) =>
    {
      _config.EmailAtivo = false;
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
    var ligado = Email.Ligado (_config);
    _teste.Enabled = _desligar.Enabled = ligado;
    _situacao.ForeColor = mensagem is not null && !mensagem.StartsWith ('✔') ? Theme.Error : ligado ? Theme.Delivered : Theme.Muted;
    _situacao.Text = mensagem ?? (ligado
        ? $"✔ Ligado: os avisos também vão para {(_config.EmailPara.Length > 0 ? _config.EmailPara : _config.EmailConta)}."
        : "Desligado: os avisos aparecem só aqui no PC.");
  }

  private async Task ConectarAsync ()
  {
    var conta = _conta.Text.Trim ();
    var para = _para.Text.Trim ();
    var senha = _senha.Text.Trim ();
    if (!conta.Contains ('@') || (para.Length > 0 && !para.Contains ('@')))
    {
      Mostrar ("Confira o e-mail.");
      return;
    }
    // Sem senha nova: reaproveita a guardada (só se a conta for a mesma).
    var reaproveitar = senha.Length == 0 && _config.EmailSenhaProtegida.Length > 0
                       && conta.Equals (_config.EmailConta, StringComparison.OrdinalIgnoreCase);
    if (senha.Length == 0 && !reaproveitar)
    {
      Mostrar ("Cole a senha de app.");
      return;
    }
    _conectar.Enabled = false;
    _situacao.ForeColor = Theme.Muted;
    _situacao.Text = "Enviando e-mail de confirmação…";
    try
    {
      var protegida = reaproveitar ? _config.EmailSenhaProtegida : Email.Proteger (senha);
      var teste = new Configuracoes { EmailConta = conta, EmailPara = para, EmailSenhaProtegida = protegida };
      var erro = await Email.EnviarAsync (teste, "✅ Rastreio de Encomendas conectado",
          "Os avisos das suas encomendas vão chegar neste e-mail.");
      if (erro is not null)
      {
        Mostrar ("Não consegui enviar: " + erro);
        return;
      }
      _config.EmailConta = conta;
      _config.EmailPara = para;
      _config.EmailSenhaProtegida = protegida;
      _config.EmailAtivo = true;
      _config.Salvar ();
      _senha.Clear ();
      _senha.PlaceholderText = "(guardada — cole outra só se quiser trocar)";
      Mostrar ($"✔ Conectado. Mandei um e-mail de confirmação para {(para.Length > 0 ? para : conta)}.");
    }
    finally
    {
      _conectar.Enabled = true;
    }
  }

  private async Task TestarAsync ()
  {
    _teste.Enabled = false;
    var erro = await Email.EnviarAsync (_config, "📦 Teste do Rastreio de Encomendas", "Os avisos estão chegando.");
    Mostrar (erro is null ? "✔ E-mail de teste enviado." : "Não consegui enviar: " + erro);
  }
}
