namespace RastreioEncomendas;

internal sealed class MainForm : Form
{
  private readonly List<Pacote> _pacotes;

  private readonly TextBox _codigo = new ();
  private readonly TextBox _apelido = new ();
  private readonly Button _adicionar = new ();
  private readonly ListView _lista = new ();
  private readonly ListView _historico = new ();
  private readonly Label _tituloHistorico = new ();
  private readonly Button _atualizar = new ();
  private readonly Button _remover = new ();
  private readonly Label _status = new ();
  private readonly System.Windows.Forms.Timer _timer = new () { Interval = 60 * 60 * 1000 }; // 1 hora

  private readonly NotifyIcon _bandeja = new ();
  private readonly CheckBox _iniciarComWindows = new ();
  private readonly CheckBox _iniciarMinimizado = new ();
  private readonly Configuracoes _config = Configuracoes.Carregar ();
  private bool _escondidoNoInicio;
  private bool _atualizando;
  private bool _sair;
  private bool _avisouBandeja;

  /// <summary>Converte pixels de 100% de escala para a escala atual da tela.</summary>
  private int Px (int v) => (int)Math.Round (v * DeviceDpi / 96.0);

  public MainForm ()
  {
    _pacotes = Armazenamento.Carregar ();

    Text = "Rastreio de Encomendas";
    Font = new Font ("Segoe UI", 10f);
    ForeColor = Theme.OnSurface;
    AutoScaleMode = AutoScaleMode.None;
    ClientSize = new Size (Px (900), Px (640));
    MinimumSize = new Size (Px (700), Px (480));
    StartPosition = FormStartPosition.CenterScreen;
    DoubleBuffered = true;
    using (var s = typeof (MainForm).Assembly.GetManifestResourceStream ("Rastreio.ico"))
      if (s is not null)
        Icon = new Icon (s);

    MontarTela ();
    MontarBandeja ();
    _escondidoNoInicio = _config.IniciarMinimizado;
    Inicializacao.Sincronizar ();
    PreencherLista ();

    _timer.Tick += async (_, _) => await AtualizarTudoAsync ();
    _timer.Start ();
    Shown += async (_, _) => { _lista.Focus (); await AtualizarTudoAsync (); };
  }

  protected override void OnHandleCreated (EventArgs e)
  {
    base.OnHandleCreated (e);
    Theme.ApplyTitleBar (this);
  }

  // ---------------------------------------------------------------- bandeja (perto do relógio)

  private void MontarBandeja ()
  {
    var menu = new ContextMenuStrip ();
    var abrir = menu.Items.Add ("Abrir", null, (_, _) => MostrarJanela ());
    abrir.Font = new Font (menu.Font, FontStyle.Bold);
    menu.Items.Add ("Atualizar agora", null, async (_, _) => await AtualizarTudoAsync ());
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Sair", null, (_, _) => Sair ());

    _bandeja.Icon = Icon;
    _bandeja.Text = "Rastreio de Encomendas";
    _bandeja.ContextMenuStrip = menu;
    _bandeja.MouseClick += (_, e) => { if (e.Button == MouseButtons.Left) MostrarJanela (); };
    _bandeja.BalloonTipClicked += (_, _) => MostrarJanela ();
    _bandeja.Visible = true;
  }

  protected override void SetVisibleCore (bool value)
  {
    // "Iniciar minimizado": na primeira vez a janela não aparece, só o ícone perto do relógio.
    if (_escondidoNoInicio && value)
    {
      _escondidoNoInicio = false;
      if (!IsHandleCreated)
        CreateHandle ();
      base.SetVisibleCore (false);
      BeginInvoke (async () => await AtualizarTudoAsync ());
      return;
    }
    base.SetVisibleCore (value);
  }

  internal void MostrarJanela ()
  {
    Show ();
    if (WindowState == FormWindowState.Minimized)
      WindowState = FormWindowState.Normal;
    Activate ();
    BringToFront ();
  }

  private void Sair ()
  {
    _sair = true;
    Close ();
  }

  protected override void OnFormClosing (FormClosingEventArgs e)
  {
    // O X da janela só esconde: o app continua perto do relógio verificando os pacotes.
    if (!_sair && e.CloseReason == CloseReason.UserClosing)
    {
      e.Cancel = true;
      Hide ();
      if (!_avisouBandeja)
      {
        _avisouBandeja = true;
        _bandeja.ShowBalloonTip (4000, "Rastreio de Encomendas",
            "Continuo aqui perto do relógio, de olho nos seus pacotes. Para fechar de vez, clique com o botão direito em mim e escolha Sair.",
            ToolTipIcon.Info);
      }
      return;
    }
    _bandeja.Visible = false;
    base.OnFormClosing (e);
  }

  protected override void WndProc (ref Message m)
  {
    if (m.Msg == Program.MensagemMostrar && Program.MensagemMostrar != 0)
    {
      MostrarJanela ();
      return;
    }
    base.WndProc (ref m);
  }

  private void AtualizarDicaBandeja ()
  {
    var aCaminho = _pacotes.Count (p => !p.Entregue);
    var texto = _pacotes.Count == 0 ? "Rastreio de Encomendas"
        : aCaminho == 0 ? "Rastreio de Encomendas — tudo entregue"
        : $"Rastreio de Encomendas — {aCaminho} a caminho";
    _bandeja.Text = texto.Length > 127 ? texto[..127] : texto;
  }

  protected override void OnPaintBackground (PaintEventArgs e) => Theme.PaintGradient (e.Graphics, ClientRectangle);

  protected override void OnResize (EventArgs e)
  {
    base.OnResize (e);
    Invalidate (true);
    AjustarColunas ();
  }

  // ---------------------------------------------------------------- tela

  private void MontarTela ()
  {
    var raiz = new TableLayoutPanel
    {
      Dock = DockStyle.Fill, BackColor = Color.Transparent, Padding = new Padding (18, 14, 18, 14),
      ColumnCount = 1, RowCount = 7
    };
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // título
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // adicionar
    raiz.RowStyles.Add (new RowStyle (SizeType.Percent, 35));   // lista
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // título histórico
    raiz.RowStyles.Add (new RowStyle (SizeType.Percent, 65));   // histórico
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // opções
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // rodapé
    Controls.Add (raiz);

    var titulo = new Label
    {
      Text = "📦  Minhas encomendas", AutoSize = true, BackColor = Color.Transparent,
      Font = new Font ("Segoe UI Semibold", 16f), ForeColor = Theme.Primary, Margin = new Padding (0, 0, 0, 8)
    };
    raiz.Controls.Add (titulo);

    // linha "adicionar"
    var add = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 3, RowCount = 1,
      Margin = new Padding (0, 0, 0, 10)
    };
    add.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 45));
    add.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 55));
    add.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    _codigo.PlaceholderText = "Código de rastreio (ex.: BR123456789012A)";
    _codigo.CharacterCasing = CharacterCasing.Upper;
    _codigo.Dock = DockStyle.Fill;
    _codigo.Margin = new Padding (0, 2, 8, 2);
    _apelido.PlaceholderText = "Apelido (ex.: Fone da Shopee)";
    _apelido.Dock = DockStyle.Fill;
    _apelido.Margin = new Padding (0, 2, 8, 2);
    _adicionar.Text = "Adicionar";
    _adicionar.AutoSize = true;
    _adicionar.Padding = new Padding (14, 2, 14, 2);
    _adicionar.Font = new Font ("Segoe UI Semibold", 10f);
    _adicionar.Margin = new Padding (0);
    Theme.StyleAccentButton (_adicionar);
    _adicionar.Click += async (_, _) => await AdicionarAsync ();
    _codigo.KeyDown += async (_, e) => { if (e.KeyCode == Keys.Enter) { e.SuppressKeyPress = true; await AdicionarAsync (); } };
    _apelido.KeyDown += async (_, e) => { if (e.KeyCode == Keys.Enter) { e.SuppressKeyPress = true; await AdicionarAsync (); } };
    add.Controls.Add (_codigo, 0, 0);
    add.Controls.Add (_apelido, 1, 0);
    add.Controls.Add (_adicionar, 2, 0);
    raiz.Controls.Add (add);

    // lista de pacotes
    ConfigurarLista (_lista);
    _lista.Columns.Add ("Apelido", Px (190));
    _lista.Columns.Add ("Código", Px (150));
    _lista.Columns.Add ("Último status", Px (380));
    _lista.Columns.Add ("Quando", Px (100));
    _lista.SelectedIndexChanged += (_, _) => MostrarHistorico ();
    _lista.KeyDown += (_, e) => { if (e.KeyCode == Keys.Delete) Remover (); };
    raiz.Controls.Add (_lista);

    _tituloHistorico.Text = "Histórico";
    _tituloHistorico.AutoSize = true;
    _tituloHistorico.BackColor = Color.Transparent;
    _tituloHistorico.Font = new Font ("Segoe UI Semibold", 11.5f);
    _tituloHistorico.ForeColor = Theme.PrimaryVariant;
    _tituloHistorico.Margin = new Padding (0, 12, 0, 6);
    raiz.Controls.Add (_tituloHistorico);

    ConfigurarLista (_historico);
    _historico.Columns.Add ("Data", Px (100));
    _historico.Columns.Add ("Status", Px (640));
    raiz.Controls.Add (_historico);

    // opções
    var opcoes = new FlowLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, WrapContents = true,
      Margin = new Padding (0, 10, 0, 0)
    };
    _iniciarComWindows.Text = "Iniciar com o Windows";
    _iniciarComWindows.Checked = Inicializacao.Ativo;
    _iniciarMinimizado.Text = "Iniciar minimizado (perto do relógio)";
    _iniciarMinimizado.Checked = _config.IniciarMinimizado;
    foreach (var cb in new[] { _iniciarComWindows, _iniciarMinimizado })
    {
      cb.AutoSize = true;
      cb.BackColor = Color.Transparent;
      cb.Cursor = Cursors.Hand;
      cb.Margin = new Padding (0, 0, Px (28), 0);
      Theme.StyleToggle (cb, Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
      opcoes.Controls.Add (cb);
    }
    _iniciarComWindows.CheckedChanged += (_, _) =>
    {
      try
      {
        Inicializacao.Ativo = _iniciarComWindows.Checked;
      }
      catch (Exception ex)
      {
        _status.Text = "Não consegui mudar o início com o Windows: " + ex.Message;
      }
    };
    _iniciarMinimizado.CheckedChanged += (_, _) =>
    {
      _config.IniciarMinimizado = _iniciarMinimizado.Checked;
      _config.Salvar ();
    };
    raiz.Controls.Add (opcoes);

    // rodapé
    var rodape = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 3, RowCount = 1,
      Margin = new Padding (0, 10, 0, 0)
    };
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 100));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    _status.AutoSize = true;
    _status.BackColor = Color.Transparent;
    _status.ForeColor = Theme.Muted;
    _status.Anchor = AnchorStyles.Left;
    _remover.Text = "Remover";
    _remover.AutoSize = true;
    _remover.Padding = new Padding (10, 2, 10, 2);
    _remover.Margin = new Padding (0, 0, 8, 0);
    Theme.StyleOutlineButton (_remover);
    _remover.Click += (_, _) => Remover ();
    _atualizar.Text = "Atualizar agora";
    _atualizar.AutoSize = true;
    _atualizar.Padding = new Padding (12, 2, 12, 2);
    _atualizar.Margin = new Padding (0);
    Theme.StylePrimaryButton (_atualizar);
    _atualizar.Click += async (_, _) => await AtualizarTudoAsync ();
    rodape.Controls.Add (_status, 0, 0);
    rodape.Controls.Add (_remover, 1, 0);
    rodape.Controls.Add (_atualizar, 2, 0);
    raiz.Controls.Add (rodape);
  }

  private static void ConfigurarLista (ListView lv)
  {
    lv.Dock = DockStyle.Fill;
    lv.View = View.Details;
    lv.FullRowSelect = true;
    lv.MultiSelect = false;
    lv.HideSelection = false;
    lv.HeaderStyle = ColumnHeaderStyle.Nonclickable;
    lv.BorderStyle = BorderStyle.FixedSingle;
    lv.Margin = new Padding (0);
  }

  private void AjustarColunas ()
  {
    if (_lista.Columns.Count == 4)
    {
      var resto = _lista.ClientSize.Width - _lista.Columns[0].Width - _lista.Columns[1].Width - _lista.Columns[3].Width;
      _lista.Columns[2].Width = Math.Max (Px (150), resto);
    }
    if (_historico.Columns.Count == 2)
      _historico.Columns[1].Width = Math.Max (Px (200), _historico.ClientSize.Width - _historico.Columns[0].Width);
  }

  // ---------------------------------------------------------------- dados

  private void PreencherLista ()
  {
    var selecionado = (_lista.SelectedItems.Count > 0 ? _lista.SelectedItems[0].Tag as Pacote : null)?.Codigo;
    _lista.BeginUpdate ();
    _lista.Items.Clear ();
    foreach (var p in _pacotes)
    {
      var ultimo = p.Eventos.FirstOrDefault ();
      var texto = p.Erro ?? ultimo?.Descricao ?? "Consultando…";
      var item = new ListViewItem (new[]
      {
        string.IsNullOrWhiteSpace (p.Apelido) ? p.Transportadora : p.Apelido,
        p.Codigo,
        (p.Entregue ? "✅ " : "🚚 ") + texto,
        ultimo is null ? "" : ultimo.Quando.ToString ("dd/MM HH:mm")
      }) { Tag = p };
      if (p.Erro is not null)
        item.ForeColor = Theme.Error;
      else if (p.Entregue)
        item.ForeColor = Theme.Delivered;
      _lista.Items.Add (item);
    }
    _lista.EndUpdate ();
    AtualizarDicaBandeja ();
    var alvo = _lista.Items.Cast<ListViewItem> ().FirstOrDefault (i => ((Pacote)i.Tag!).Codigo == selecionado)
               ?? (_lista.Items.Count > 0 ? _lista.Items[0] : null);
    if (alvo is not null)
    {
      alvo.Selected = true;
      alvo.Focused = true;
    }
    AjustarColunas ();
    MostrarHistorico ();
  }

  private void MostrarHistorico ()
  {
    _historico.BeginUpdate ();
    _historico.Items.Clear ();
    if (_lista.SelectedItems.Count > 0 && _lista.SelectedItems[0].Tag is Pacote p)
    {
      _tituloHistorico.Text = $"Histórico — {(string.IsNullOrWhiteSpace (p.Apelido) ? p.Codigo : p.Apelido)} ({p.Transportadora})";
      foreach (var ev in p.Eventos)
        _historico.Items.Add (new ListViewItem (new[] { ev.Quando.ToString ("dd/MM HH:mm"), ev.Descricao }));
    }
    else
    {
      _tituloHistorico.Text = "Histórico";
    }
    _historico.EndUpdate ();
    AjustarColunas ();
  }

  private async Task AdicionarAsync ()
  {
    var codigo = _codigo.Text.Trim ().Replace (" ", "");
    if (codigo.Length == 0)
    {
      _codigo.Focus ();
      return;
    }
    if (_pacotes.Any (p => p.Codigo == codigo))
    {
      _status.Text = "Esse código já está na lista.";
      return;
    }
    var pacote = new Pacote { Codigo = codigo, Apelido = _apelido.Text.Trim () };
    _pacotes.Insert (0, pacote);
    _codigo.Clear ();
    _apelido.Clear ();
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
    _lista.Items[0].Selected = true;
    await ConsultarAsync (pacote);
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
  }

  private void Remover ()
  {
    if (_lista.SelectedItems.Count == 0 || _lista.SelectedItems[0].Tag is not Pacote p)
      return;
    var nome = string.IsNullOrWhiteSpace (p.Apelido) ? p.Codigo : p.Apelido;
    if (MessageBox.Show (this, $"Remover \"{nome}\" da lista?", "Rastreio de Encomendas",
            MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
      return;
    _pacotes.Remove (p);
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
  }

  private async Task AtualizarTudoAsync ()
  {
    if (_atualizando || _pacotes.Count == 0)
    {
      if (_pacotes.Count == 0)
        _status.Text = "Cole um código da Shopee acima para começar.";
      return;
    }
    _atualizando = true;
    _atualizar.Enabled = false;
    _status.Text = "Atualizando…";
    foreach (var p in _pacotes.ToList ())
      await ConsultarAsync (p);
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
    _status.Text = $"Atualizado às {DateTime.Now:HH:mm} · verifica de novo a cada 1 hora";
    _atualizar.Enabled = true;
    _atualizando = false;
  }

  private static async Task ConsultarAsync (Pacote p)
  {
    try
    {
      p.Eventos = await Shopee.ConsultarAsync (p.Codigo);
      p.Erro = null;
    }
    catch (HttpRequestException)
    {
      p.Erro = "Sem conexão com a Shopee — tento de novo depois.";
    }
    catch (TaskCanceledException)
    {
      p.Erro = "A Shopee não respondeu — tento de novo depois.";
    }
    catch (Exception ex)
    {
      p.Erro = ex.Message;
    }
    p.ConsultadoEm = DateTime.Now;
  }
}
