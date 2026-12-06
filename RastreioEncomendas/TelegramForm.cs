namespace RastreioEncomendas;

/// <summary>
///     Liga os avisos ao Telegram: a pessoa cria um bot no @BotFather, cola o token aqui e manda uma mensagem
///     para o bot; o app descobre a conversa e passa a mandar os avisos para ela.
/// </summary>
internal sealed class TelegramForm : Form
{
  private readonly Configuracoes _config;
  private readonly TextBox _token = new ();
  private readonly Button _conectar = new ();
  private readonly Button _teste = new ();
  private readonly Button _desligar = new ();
  private readonly Button _fechar = new ();
  private readonly Label _situacao = new ();
  private readonly double _k;

  private int Px (int v) => (int)Math.Round (v * _k);

  public TelegramForm (Icon? icone, Configuracoes config)
  {
    _config = config;
    Text = "Avisos pelo Telegram";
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

    var titulo = new Label
    {
      Text = "✈  Receber os avisos no Telegram", AutoSize = true, ForeColor = Theme.Primary,
      Font = new Font ("Segoe UI Semibold", 13f), Margin = new Padding (0, 0, 0, Px (10))
    };
    raiz.Controls.Add (titulo);

    var passos = new Label
    {
      AutoSize = true, MaximumSize = new Size (largura, 0), Margin = new Padding (0, 0, 0, Px (6)),
      Text = "1. No Telegram, abra o @BotFather, mande /newbot e escolha um nome para o seu bot."
             + Environment.NewLine + "2. Ele responde com um token (um texto comprido). Cole o token abaixo."
             + Environment.NewLine + "3. Abra o bot que você criou e mande qualquer mensagem (por exemplo /start)."
             + Environment.NewLine + "4. Clique em Conectar."
    };
    raiz.Controls.Add (passos);

    var link = new LinkLabel { Text = "Abrir o @BotFather", AutoSize = true, Margin = new Padding (0, 0, 0, Px (12)), LinkColor = Theme.Primary };
    link.LinkClicked += (_, _) =>
        System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (Telegram.BotFather) { UseShellExecute = true });
    raiz.Controls.Add (link);

    raiz.Controls.Add (new Label { Text = "Token do bot", AutoSize = true, Margin = new Padding (0, 0, 0, Px (2)) });
    _token.Width = largura;
    _token.Margin = new Padding (0, 0, 0, Px (12));
    _token.Text = config.TelegramToken;
    _token.PlaceholderText = "ex.: 123456789:AAE…";
    raiz.Controls.Add (_token);

    _situacao.AutoSize = true;
    _situacao.MaximumSize = new Size (largura, 0);
    _situacao.Margin = new Padding (0, 0, 0, Px (14));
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
      _config.TelegramAtivo = false;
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
    var ligado = _config.TelegramAtivo && _config.TelegramChat != 0 && _config.TelegramToken.Length > 0;
    _teste.Enabled = _desligar.Enabled = ligado;
    _situacao.ForeColor = ligado ? Theme.Delivered : Theme.Muted;
    _situacao.Text = mensagem ?? (ligado
        ? "✔ Ligado: os avisos também vão para o Telegram."
        : "Desligado: os avisos aparecem só aqui no PC.");
  }

  private async Task ConectarAsync ()
  {
    var token = _token.Text.Trim ();
    if (token.Length == 0)
    {
      Mostrar ("Cole o token que o @BotFather mandou.");
      return;
    }
    _conectar.Enabled = false;
    try
    {
      Mostrar ("Conferindo o token…");
      var bot = await Telegram.NomeDoBotAsync (token);
      if (bot is null)
      {
        Mostrar ("Esse token não funcionou. Confira se copiou inteiro (número, dois-pontos e o resto).");
        return;
      }
      // Espera até 1 minuto pela mensagem para o bot.
      (long Chat, string Nome)? conversa = null;
      for (var i = 0; i < 30 && conversa is null; i++)
      {
        conversa = await Telegram.UltimaConversaAsync (token);
        if (conversa is null)
        {
          Mostrar ($"Agora abra o @{bot} no Telegram e mande qualquer mensagem (por exemplo /start)… esperando.");
          await Task.Delay (2000);
        }
      }
      if (conversa is not { } c)
      {
        Mostrar ($"Não chegou mensagem para o @{bot}. Mande uma mensagem para ele e clique em Conectar de novo.");
        return;
      }
      if (!await Telegram.EnviarAsync (token, c.Chat,
              "✅ Rastreio de Encomendas conectado. Os avisos das suas encomendas vão chegar aqui."))
      {
        Mostrar ("Achei a conversa, mas não consegui mandar a mensagem. Tente de novo.");
        return;
      }
      _config.TelegramToken = token;
      _config.TelegramChat = c.Chat;
      _config.TelegramAtivo = true;
      _config.Salvar ();
      Mostrar ($"✔ Conectado ao @{bot}{(c.Nome.Length > 0 ? $" (conversa com {c.Nome})" : "")}. Mandei uma mensagem de confirmação.");
    }
    finally
    {
      _conectar.Enabled = true;
    }
  }

  private async Task TestarAsync ()
  {
    _teste.Enabled = false;
    var ok = await Telegram.EnviarAsync (_config.TelegramToken, _config.TelegramChat,
        "📦 Teste do Rastreio de Encomendas: os avisos estão chegando.");
    Mostrar (ok ? "✔ Mensagem de teste enviada." : "Não consegui enviar. Confira a internet ou conecte de novo.");
  }
}
