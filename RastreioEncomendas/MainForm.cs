namespace RastreioEncomendas;

internal sealed class MainForm : Form
{
  private readonly List<Pacote> _pacotes;

  private readonly TextBox _codigo = new ();
  private readonly TextBox _apelido = new ();
  private readonly Button _adicionar = new ();
  private readonly ListaView _lista = new ();
  private readonly ListaView _historico = new ();

  /// <summary>Listas cujas colunas ele já ajustou: aí a coluna Status para de ocupar o resto sozinha.</summary>
  private readonly HashSet<ListView> _colunasManuais = new ();
  private readonly Dictionary<ListView, int[]> _largurasPadrao = new ();
  private readonly System.Windows.Forms.Timer _salvarColunas = new () { Interval = 600 };
  private bool _ajustandoColunas;
  private readonly Label _tituloHistorico = new ();
  private readonly ToolTip _dicas = new ();
  private readonly Button _botaoAoVivo = new ();
  private MapaForm? _mapa;
  private readonly Button _atualizar = new ();
  private readonly Label _status = new ();
  private readonly System.Windows.Forms.Timer _timer = new ();
  private readonly ComboBox _intervalo = new ();
  private readonly CheckBox _mostrarArquivados = new ();

  // Colunas da lista de cima
  private const int ColLoja = 0, ColApelido = 1, ColCodigo = 2, ColStatus = 3, ColPrevisao = 4, ColAtualizacao = 5, ColCompra = 6, ColTempo = 7;

  /// <summary>Filtro ativo por coluna (valor exato da célula).</summary>
  private readonly Dictionary<int, string> _filtros = new ();
  private int _ordemColuna = -1;
  private bool _ordemCrescente = true;

  /// <summary>Opções de "Atualizar a cada" (minutos).</summary>
  private static readonly (int Minutos, string Texto)[] Intervalos =
    {
      (10, "10 minutos"), (20, "20 minutos"), (30, "30 minutos"), (40, "40 minutos"), (50, "50 minutos"), (60, "1 hora"), (120, "2 horas"), (180, "3 horas"), (360, "6 horas"), (720, "12 horas") };

  private readonly NotifyIcon _bandeja = new ();
  private readonly Button _conectarMl = new ();
  private readonly Button _conectarRastreae = new ();
  private readonly Button _conectarCorreios = new ();
  private readonly LinkLabel _creditoCorreios = new ()
  {
    Text = "Rastreio dos Correios por PacoteVício ↗", Dock = DockStyle.Bottom, AutoSize = false, Height = 32,
    TextAlign = ContentAlignment.MiddleRight, BackColor = Color.White, LinkColor = Theme.Primary, Visible = false
  };
  private readonly Button _conectarAmazon = new ();
  private readonly Button _conectarShopee = new ();
  private readonly Button _conectarUltrafarma = new ();
  private readonly Button _conectarSamsung = new ();

  /// <summary>Botão "Conexões" do rodapé: abre o menu com as lojas por grupo (os botões acima ficam só como estado).</summary>
  private readonly Button _conexoes = new ();

  private readonly Dictionary<Button, Func<Task>> _acaoConectar = new ();

  /// <summary>Rodapé das conexões: "Conexões" → botões dos grupos → botões das lojas do grupo.</summary>
  private readonly FlowLayoutPanel _painelConexoes = new ()
  {
    AutoSize = true, WrapContents = false, BackColor = Color.Transparent, Margin = new Padding (0), Anchor = AnchorStyles.Right
  };

  private readonly List<Button> _botoesGrupo = new ();
  private string? _grupoAberto;
  private bool _conexoesAbertas;
  private readonly Button _botaoPortaria = new ();
  private readonly Label _titulo = new ();
  private readonly ListaView _portaria = new ();
  // histórico dos avisos perto do relógio
  private readonly Button _botaoAvisos = new ();
  private readonly Label _rotuloAvisarDe = new ();
  private TableLayoutPanel? _topo;
  private readonly ComboBox _avisarDe = new ();
  private readonly Button _botaoTelegram = new ();
  private readonly Button _botaoEmail = new ();
  private readonly Button _botaoLimparAvisos = new ();
  private readonly FlowLayoutPanel _acoesAvisos = new ();
  private readonly Button _botaoLembretes = new ();
  private readonly System.Windows.Forms.Timer _relogioLembretes = new () { Interval = 20 * 1000 };

  // Conta do app: a lista igual no PC e no celular. Sincroniza a cada 2 minutos e uns segundos depois de cada mudança gravada.
  private readonly Sincronia _conta = Sincronia.Carregar ();
  private readonly Button _botaoConta = new ();
  private readonly System.Windows.Forms.Timer _relogioConta = new () { Interval = 2 * 60 * 1000 };
  private readonly System.Windows.Forms.Timer _contaLogo = new () { Interval = 4 * 1000 };
  private bool _sincronizando;
  private DateTime _ultimaChecagemLembretes = DateTime.Now;
  private readonly ListaView _avisosLista = new ();
  private readonly List<AvisoSalvo> _avisosSalvos = Avisos.Carregar ();
  private bool _vendoAvisos;
  private readonly Dictionary<int, string> _filtrosAvisos = new ();
  private int _ordemAvisos = -1;
  private bool _ordemAvisosCrescente = true;
  private List<EncomendaPortaria> _encomendasPortaria = Cpro.Carregar ();
  private bool _vendoPortaria;
  private readonly Dictionary<int, string> _filtrosPortaria = new ();
  private int _ordemPortaria = -1;
  private bool _ordemPortariaCrescente = true;

  private TableLayoutPanel? _raiz;
  private bool _mlConectado = MercadoLivre.JaConectou;
  private readonly CheckBox _iniciarComWindows = new ();
  private readonly CheckBox _iniciarMinimizado = new ();
  private readonly Configuracoes _config = Configuracoes.Carregar ();
  private bool _escondidoNoInicio;

  /// <summary>Compras entregues (não arquivadas) esperando a pergunta "Quer arquivar?".</summary>
  /// <summary>Avisos esperando a vez (um de cada vez, para o Windows não engolir nenhum).</summary>
  private readonly Queue<(string Titulo, string Texto)> _avisos = new ();
  private readonly System.Windows.Forms.Timer _proximoAviso = new () { Interval = 2500 };
  private bool _atualizando;
  private bool _sair;

  /// <summary>Converte pixels de 100% de escala para a escala atual da tela.</summary>
  private int Px (int v) => (int)Math.Round (v * DeviceDpi / 96.0);

  public MainForm ()
  {
    _pacotes = Armazenamento.Carregar ();
    // Links da Samsung gravados antes com a chave escapada ("%3D"): a página não achava o pedido.
    foreach (var p in _pacotes.Where (p => p.Transportadora == Samsung.Transportadora && p.Chave is not null))
      p.Link = Samsung.LinkDaChave (p.Chave!);
    // Azul: textos antigos com emoji (o status já tem ícone) — acerta antes de comparar, senão viram avisos repetidos.
    foreach (var p in _pacotes.Where (p => p.Transportadora == AzulCargo.Transportadora))
      p.Eventos = p.Eventos.Select (e => e with
      {
        Descricao = e.Descricao.Replace ("🚚 ", "").Replace ("✈ ", "").Replace ("(transporte ", "(caminhão ")
      }).ToList ();
    _proximoAviso.Tick += (_, _) => MostrarProximoAviso ();

    Text = "Rastreio de Encomendas";
    Font = new Font ("Segoe UI", 10f);
    ForeColor = Theme.OnSurface;
    AutoScaleMode = AutoScaleMode.None;
    ClientSize = new Size (Px (1420), Px (680));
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

    _timer.Interval = Math.Max (5, _config.IntervaloMinutos) * 60 * 1000;
    _timer.Tick += async (_, _) =>
    {
      _proximaAtualizacao = DateTime.Now.AddMilliseconds (_timer.Interval);
      await AtualizarTudoAsync ();
    };
    ReiniciarTimer ();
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
    var menu = new MenuGrande ();
    var abrir = menu.Items.Add ("Abrir", null, (_, _) => MostrarJanela ());
    abrir.Font = new Font (menu.Font, FontStyle.Bold);
    menu.Items.Add ("Atualizar agora", null, async (_, _) => await AtualizarTudoAsync (manual: true));
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Sair", null, (_, _) => Sair ());

    _iconeNormal = IconeBandeja (false) ?? Icon;
    _iconeAlerta = IconeBandeja (true) ?? _iconeNormal;
    _bandeja.Icon = _iconeNormal;
    _bandeja.Text = "Rastreio de Encomendas";
    _bandeja.ContextMenuStrip = menu;
    // Clique no ícone perto do relógio: mostra o app; se já está na tela, esconde.
    _bandeja.MouseClick += (_, e) =>
    {
      if (e.Button != MouseButtons.Left)
        return;
      if (Visible && WindowState != FormWindowState.Minimized)
        Hide ();
      else
        MostrarJanela ();
    };
    _bandeja.BalloonTipClicked += (_, _) => MostrarJanela ();
    if (_avisosSalvos.Any (a => a.Quando > _config.AvisosVistosAte) && _iconeAlerta is not null)
      _bandeja.Icon = _iconeAlerta;
    _bandeja.Visible = true;
  }

  /// <summary>
  ///     Ícone perto do relógio: o mesmo desenho, com o fundo roxo preenchendo o quadrado todo (no ícone
  ///     normal sobra uma borda transparente e ele parece miúdo ali).
  /// </summary>
  private Icon? _iconeNormal, _iconeAlerta;

  private Icon? IconeBandeja (bool alerta)
  {
    try
    {
      using var s = typeof (MainForm).Assembly.GetManifestResourceStream ("Rastreio.ico");
      if (s is null)
        return null;
      using var leitor = new BinaryReader (s);
      s.Position = 4;
      int qtd = leitor.ReadUInt16 (), maior = -1, pos = 0, tam = 0;
      for (var i = 0; i < qtd; i++)
      {
        int l = leitor.ReadByte ();
        leitor.ReadBytes (7);
        var bytes = leitor.ReadInt32 ();
        var onde = leitor.ReadInt32 ();
        l = l == 0 ? 256 : l;
        if (l > maior)
          (maior, tam, pos) = (l, bytes, onde);
      }
      s.Position = pos;
      using var original = new Bitmap (new MemoryStream (leitor.ReadBytes (tam)));
      var lado = Px (16);
      using var bmp = new Bitmap (lado, lado);
      using (var g = Graphics.FromImage (bmp))
      {
        g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
        g.InterpolationMode = System.Drawing.Drawing2D.InterpolationMode.HighQualityBicubic;
        // Fundo roxo (mesmas cores do desenho) ocupando o quadrado todo, com cantos pouco arredondados;
        // por cima, o desenho no tamanho normal.
        using var fundo = new System.Drawing.Drawing2D.LinearGradientBrush (new Rectangle (0, 0, lado, lado),
            original.GetPixel (original.Width / 2, original.Height * 12 / 256),
            original.GetPixel (original.Width / 2, original.Height * 244 / 256), 90f);
        var r = lado / 4f;
        using var caminho = new System.Drawing.Drawing2D.GraphicsPath ();
        caminho.AddArc (0, 0, r, r, 180, 90);
        caminho.AddArc (lado - r, 0, r, r, 270, 90);
        caminho.AddArc (lado - r, lado - r, r, r, 0, 90);
        caminho.AddArc (0, lado - r, r, r, 90, 90);
        caminho.CloseFigure ();
        g.FillPath (fundo, caminho);
        g.DrawImage (original, new Rectangle (0, 0, lado, lado));
        if (alerta)
        {
          // Aviso não lido: bolinha vermelha com "!" no canto de cima, à direita.
          var d = lado * 0.58f;
          var bola = new RectangleF (lado - d, 0, d, d);
          using (var vermelho = new SolidBrush (Color.FromArgb (229, 57, 53)))
            g.FillEllipse (vermelho, bola);
          using (var borda = new Pen (Color.White, Math.Max (1f, lado / 16f)))
            g.DrawEllipse (borda, bola);
          using var fonte = new Font ("Segoe UI", d * 0.62f, FontStyle.Bold, GraphicsUnit.Pixel);
          using var formato = new StringFormat { Alignment = StringAlignment.Center, LineAlignment = StringAlignment.Center };
          g.TextRenderingHint = System.Drawing.Text.TextRenderingHint.AntiAliasGridFit;
          g.DrawString ("!", fonte, Brushes.White, new RectangleF (bola.X, bola.Y + d * 0.03f, bola.Width, bola.Height), formato);
        }
      }
      return Icon.FromHandle (bmp.GetHicon ());
    }
    catch
    {
      return null;
    }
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
    // Se o app começou escondido, o layout ainda não tem a largura real (o título do histórico ficava "Hist…").
    _raiz?.PerformLayout ();
    AjustarColunas ();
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
      return;
    }
    _bandeja.Visible = false;
    if (_fundoGdi != IntPtr.Zero)
    {
      DeleteObject (_fundoGdi);
      _fundoGdi = IntPtr.Zero;
    }
    base.OnFormClosing (e);
  }

  protected override void WndProc (ref Message m)
  {
    if (m.Msg == Program.MensagemMostrar && Program.MensagemMostrar != 0)
    {
      MostrarJanela ();
      return;
    }
    if (m.Msg == Program.MensagemSair && Program.MensagemSair != 0)
    {
      Sair ();
      return;
    }
    base.WndProc (ref m);
  }

  private void AtualizarDicaBandeja ()
  {
    var aCaminho = _pacotes.Count (p => !p.Entregue && !p.Arquivado);
    var texto = _pacotes.Count == 0 ? "Rastreio de Encomendas"
        : aCaminho == 0 ? "Rastreio de Encomendas — tudo entregue"
        : $"Rastreio de Encomendas — {aCaminho} a caminho";
    _bandeja.Text = texto.Length > 127 ? texto[..127] : texto;
  }

  private Bitmap? _fundo;

  /// <summary>O degradê é desenhado uma vez numa imagem e só copiado (bem mais rápido que redesenhar a cada pintura).</summary>
  protected override void OnPaintBackground (PaintEventArgs e)
  {
    var tam = ClientSize;
    if (tam.Width <= 0 || tam.Height <= 0)
      return;
    if (_fundo is null || _fundo.Size != tam || _fundoGdi == IntPtr.Zero)
    {
      _fundo?.Dispose ();
      if (_fundoGdi != IntPtr.Zero)
        DeleteObject (_fundoGdi);
      _fundo = new Bitmap (tam.Width, tam.Height, System.Drawing.Imaging.PixelFormat.Format32bppRgb);
      using (var g = Graphics.FromImage (_fundo))
        Theme.PaintGradient (g, new Rectangle (Point.Empty, tam));
      _fundoGdi = _fundo.GetHbitmap ();
    }
    // Cópia direta pelo Windows (BitBlt): os controles transparentes pedem o fundo da janela inteira
    // várias vezes; pelo GDI+ isso custava ~40 ms cada.
    var area = Rectangle.Intersect (Rectangle.Ceiling (e.Graphics.ClipBounds), new Rectangle (Point.Empty, tam));
    if (area.Width <= 0 || area.Height <= 0)
      return;
    var m = e.Graphics.Transform;
    var (dx, dy) = ((int)m.OffsetX, (int)m.OffsetY);
    m.Dispose ();
    var hdc = e.Graphics.GetHdc ();
    try
    {
      var mem = CreateCompatibleDC (hdc);
      var antigo = SelectObject (mem, _fundoGdi);
      BitBlt (hdc, area.X + dx, area.Y + dy, area.Width, area.Height, mem, area.X, area.Y, 0x00CC0020 /* SRCCOPY */);
      SelectObject (mem, antigo);
      DeleteDC (mem);
    }
    finally
    {
      e.Graphics.ReleaseHdc (hdc);
    }
  }

  private IntPtr _fundoGdi;

  [System.Runtime.InteropServices.DllImport ("gdi32.dll")]
  private static extern IntPtr CreateCompatibleDC (IntPtr hdc);

  [System.Runtime.InteropServices.DllImport ("gdi32.dll")]
  private static extern bool DeleteDC (IntPtr hdc);

  [System.Runtime.InteropServices.DllImport ("gdi32.dll")]
  private static extern IntPtr SelectObject (IntPtr hdc, IntPtr obj);

  [System.Runtime.InteropServices.DllImport ("gdi32.dll")]
  private static extern bool DeleteObject (IntPtr obj);

  [System.Runtime.InteropServices.DllImport ("gdi32.dll")]
  private static extern bool BitBlt (IntPtr dest, int x, int y, int w, int h, IntPtr src, int sx, int sy, int rop);


  protected override void OnResize (EventArgs e)
  {
    base.OnResize (e);
    Invalidate (true);
    AjustarColunas ();
  }

  // ---------------------------------------------------------------- tela

  private void MontarTela ()
  {
    var raiz = _raiz = new TableLayoutPanel
    {
      Dock = DockStyle.Fill, BackColor = Color.Transparent, Padding = new Padding (18, 14, 18, 14),
      ColumnCount = 1, RowCount = 7
    };
    raiz.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 100)); // tudo ocupa a largura inteira
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // título
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // adicionar
    raiz.RowStyles.Add (new RowStyle (SizeType.Percent, 35));   // lista
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // título histórico
    raiz.RowStyles.Add (new RowStyle (SizeType.Percent, 65));   // histórico
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // opções
    raiz.RowStyles.Add (new RowStyle (SizeType.AutoSize));      // rodapé
    Controls.Add (raiz);

    // título + botão que troca para a portaria do condomínio
    var topo = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 7, RowCount = 1,
      Margin = new Padding (0, 0, 0, 8)
    };
    topo.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 100));
    for (var c = 0; c < 6; c++)
      topo.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    _topo = topo;
    _titulo.Text = "📦  Minhas encomendas";
    _titulo.AutoSize = true;
    _titulo.BackColor = Color.Transparent;
    _titulo.Font = new Font ("Segoe UI Semibold", 16f);
    _titulo.ForeColor = Theme.Primary;
    _titulo.Margin = new Padding (0);
    _titulo.Anchor = AnchorStyles.Left;
    _botaoPortaria.AutoSize = true;
    _botaoPortaria.Padding = new Padding (12, 2, 12, 2);
    _botaoPortaria.Font = new Font ("Segoe UI Semibold", 10f);
    _botaoPortaria.Margin = new Padding (0);
    _botaoPortaria.Anchor = AnchorStyles.Right;
    _botaoPortaria.Click += async (_, _) =>
    {
      // Vendo os avisos: o botão da portaria leva para a portaria (ou de volta, se já estava nela).
      if (_vendoAvisos && _config.CproConectado)
      {
        MostrarPortaria (true);
        return;
      }
      await ClicarPortariaAsync ();
    };
    AtualizarBotaoPortaria ();
    topo.Controls.Add (_titulo, 0, 0);
    topo.Controls.Add (_botaoPortaria, 6, 0);
    _botaoAvisos.AutoSize = true;
    _botaoAvisos.Padding = new Padding (12, 2, 12, 2);
    _botaoAvisos.Font = new Font ("Segoe UI Semibold", 10f);
    _botaoAvisos.Margin = new Padding (0, 0, 8, 0);
    _botaoAvisos.Anchor = AnchorStyles.Right;
    _botaoAvisos.Click += (_, _) =>
    {
      if (!_vendoAvisos)
        MostrarAvisos (true);
      else if (_vendoPortaria)
        MostrarPortaria (false); // fecha os avisos e a portaria: volta para as encomendas
      else
        MostrarAvisos (false);
    };
    AtualizarBotaoAvisos ();
    topo.Controls.Add (_botaoAvisos, 5, 0);
    // Tamanho da letra da tabela de cima (encomendas, portaria ou avisos — cada uma guarda o seu).
    topo.Controls.Add (BotoesFonte (() => _vendoAvisos ? _avisosLista : _vendoPortaria ? _portaria : _lista), 1, 0);
    raiz.Controls.Add (topo);

    // linha "adicionar"
    var add = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 3, RowCount = 1,
      Margin = new Padding (0, 0, 0, 10)
    };
    add.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 45));
    add.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 55));
    add.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    _codigo.PlaceholderText = "Código ou link de rastreio (ex.: BR123456789012A)";
    _codigo.CharacterCasing = CharacterCasing.Upper;
    _codigo.Dock = DockStyle.Fill;
    _codigo.Margin = new Padding (0, 2, 8, 2);
    _apelido.PlaceholderText = "Apelido (opcional, ex.: Fone novo)";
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
    _lista.Columns.Add ("Loja", Px (155));
    _lista.Columns.Add ("Apelido", Px (190));
    _lista.Columns.Add ("Código", Px (180));
    _lista.Columns.Add ("Status atual", Px (300));
    _lista.Columns.Add ("Previsão", Px (175));
    _lista.Columns.Add ("Atualizado", Px (178));
    _lista.Columns.Add ("Comprado", Px (155));
    _lista.Columns.Add ("Tempo", Px (165));
    _lista.ItemSelectionChanged += (_, e) => { if (e.IsSelected) MostrarHistorico (); };
    _lista.DoubleClick += (_, _) =>
    {
      // Duplo clique num pedido do Mercado Livre abre a página dele no navegador.
      if (_lista.SelectedItems.Count > 0 && _lista.SelectedItems[0].Tag is Pacote { Link: { } link })
        System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (link) { UseShellExecute = true });
    };
    _lista.KeyDown += (_, e) => { if (e.KeyCode == Keys.Delete) Remover (); };
    // Clique no título ordena (de novo: inverte); botão direito abre ordenar/filtrar.
    _lista.ColumnClick += (_, e) => Ordenar (e.Column, _ordemColuna != e.Column || !_ordemCrescente);
    _lista.TituloCliqueDireito += MostrarMenuFiltro;
    _historico.TituloCliqueDireito += MostrarMenuHistorico;
    // A largura certa só existe depois que a janela aparece (pode começar escondida).
    _lista.ClientSizeChanged += (_, _) => AjustarColunas ();
    _lista.DivisoriaDuploClique += c => CaberTexto (_lista, c);
    _historico.DivisoriaDuploClique += c => CaberTexto (_historico, c);
    // Crédito exigido pelo plano grátis do PacoteVício: link abaixo do rastreamento dos Correios.
    _creditoCorreios.LinkClicked += (_, _) =>
        System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (Correios.PaginaCredito) { UseShellExecute = true });
    _historico.Controls.Add (_creditoCorreios);
    _lista.ColumnWidthChanged += (_, _) => ColunaArrastada (_lista);
    _historico.ColumnWidthChanged += (_, _) => ColunaArrastada (_historico);
    // Arrastar o título para os lados troca a ordem das colunas.
    _lista.AllowColumnReorder = true;
    _historico.AllowColumnReorder = true;
    _lista.ColumnReordered += (_, _) => _salvarColunas.Start ();
    _historico.ColumnReordered += (_, _) => _salvarColunas.Start ();
    _salvarColunas.Tick += (_, _) => { _salvarColunas.Stop (); SalvarColunas (); };
    _historico.ClientSizeChanged += (_, _) => AjustarColunas ();
    _lista.MouseUp += (_, e) =>
    {
      // Botão direito numa compra: Arquivar / Excluir.
      if (e.Button != MouseButtons.Right || _lista.HitTest (e.Location).Item is not { } item)
        return;
      SelecionarParaMenu (_lista, item);
      MostrarMenuItem ((Pacote)item.Tag!, e.Location);
    };
    // portaria do condomínio: ocupa o lugar da lista quando o botão "Portaria" é usado
    ConfigurarLista (_portaria);
    _portaria.Columns.Add ("Recebido em", Px (175));
    _portaria.Columns.Add ("Descrição", Px (400));
    _portaria.Columns.Add ("Destinatário", Px (260));
    _portaria.Columns.Add ("Retirado", Px (185));
    _portaria.Columns.Add ("Baixa em", Px (175));
    _portaria.Columns.Add ("Retirado por", Px (200));
    _portaria.Visible = false;
    _portaria.ColumnClick += (_, e) =>
    {
      _ordemPortariaCrescente = _ordemPortaria != e.Column || !_ordemPortariaCrescente;
      _ordemPortaria = e.Column;
      PreencherPortaria ();
      _portaria.Invalidate ();
    };
    _portaria.TituloCliqueDireito += MostrarMenuFiltroPortaria;
    _portaria.DivisoriaDuploClique += c => CaberTexto (_portaria, c);
    _portaria.ColumnWidthChanged += (_, _) => ColunaArrastada (_portaria);
    _portaria.AllowColumnReorder = true;
    _portaria.ColumnReordered += (_, _) => _salvarColunas.Start ();
    _portaria.ClientSizeChanged += (_, _) => AjustarColunas ();
    _portaria.KeyDown += (_, e) => { if (e.KeyCode == Keys.Delete) ExcluirDaPortaria (); };
    _portaria.MouseUp += (_, e) =>
    {
      // Botão direito numa encomenda: Arquivar / Excluir.
      if (e.Button != MouseButtons.Right || _portaria.HitTest (e.Location).Item is not { } item)
        return;
      SelecionarParaMenu (_portaria, item);
      var sel = EncomendasSelecionadas ();
      var qtd = sel.Count > 1 ? $" ({sel.Count})" : "";
      // Com várias: "Arquivar" se alguma ainda não está arquivada.
      var arquivar = sel.Any (x => !_config.PortariaArquivados.Contains (x.Chave));
      var menu = new MenuGrande ();
      menu.Items.Add ((arquivar ? "Arquivar" : "Desarquivar") + qtd, null, (_, _) => ArquivarNaPortaria (sel, arquivar));
      menu.Items.Add ("Excluir" + qtd, null, (_, _) => ExcluirDaPortaria ());
      menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
      menu.Show (_portaria, e.Location);
    };
    ConfigurarLista (_avisosLista);
    _avisosLista.Columns.Add ("Quando", Px (165));
    _avisosLista.Columns.Add ("Aviso", Px (380));
    _avisosLista.Columns.Add ("Detalhe", Px (500));
    _avisosLista.Visible = false;
    _avisosLista.ColumnClick += (_, e) =>
    {
      _ordemAvisosCrescente = _ordemAvisos != e.Column || !_ordemAvisosCrescente;
      _ordemAvisos = e.Column;
      PreencherAvisos ();
      _avisosLista.Invalidate ();
    };
    _avisosLista.TituloCliqueDireito += MostrarMenuFiltroAvisos;
    _avisosLista.DivisoriaDuploClique += c => CaberTexto (_avisosLista, c);
    _avisosLista.ColumnWidthChanged += (_, _) => ColunaArrastada (_avisosLista);
    _avisosLista.AllowColumnReorder = true;
    _avisosLista.ColumnReordered += (_, _) => _salvarColunas.Start ();
    _avisosLista.ClientSizeChanged += (_, _) => AjustarColunas ();
    _avisosLista.KeyDown += (_, e) => { if (e.KeyCode == Keys.Delete) ExcluirAvisos (); };
    _avisosLista.MouseUp += (_, e) =>
    {
      // Botão direito num aviso: Excluir (vários de uma vez, se estiverem selecionados).
      if (e.Button != MouseButtons.Right || _avisosLista.HitTest (e.Location).Item is not { } item)
        return;
      SelecionarParaMenu (_avisosLista, item);
      var qtd = _avisosLista.SelectedItems.Count;
      var menu = new MenuGrande ();
      menu.Items.Add ("Excluir" + (qtd > 1 ? $" ({qtd})" : ""), null, (_, _) => ExcluirAvisos ());
      menu.Items.Add (new ToolStripSeparator ());
      menu.Items.Add ("Excluir todos os avisos", null, (_, _) => ExcluirAvisos (todos: true));
      menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
      menu.Show (_avisosLista, e.Location);
    };
    raiz.Controls.Add (_lista);
    // A portaria fica por cima da área da lista + histórico (fora do layout): trocar de tela é só
    // mostrar/esconder, sem recalcular a janela.
    _portaria.Dock = DockStyle.None;
    Controls.Add (_portaria);
    _portaria.BringToFront ();
    _ = _portaria.Handle; // já criada: a primeira troca também é rápida
    _avisosLista.Dock = DockStyle.None;
    Controls.Add (_avisosLista);
    _avisosLista.BringToFront ();
    _ = _avisosLista.Handle;
    raiz.Layout += (_, _) => PosicionarPortaria ();

    _tituloHistorico.Text = "Histórico";
    _tituloHistorico.AutoSize = false;
    _tituloHistorico.AutoEllipsis = true;
    _tituloHistorico.Dock = DockStyle.Fill;
    _tituloHistorico.Height = Px (34);
    _tituloHistorico.BackColor = Color.Transparent;
    _tituloHistorico.Font = new Font ("Segoe UI Semibold", 11.5f);
    _tituloHistorico.ForeColor = Theme.PrimaryVariant;
    _tituloHistorico.Margin = new Padding (0, 12, 0, 6);
    var linhaHistorico = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 2, RowCount = 1, Margin = new Padding (0)
    };
    linhaHistorico.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 100));
    linhaHistorico.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    linhaHistorico.Controls.Add (_tituloHistorico, 0, 0);
    // Mercado Livre, saiu para entrega: abre o mapa do entregador colado à direita.
    _botaoAoVivo.Text = "📍  VER AO VIVO";
    _botaoAoVivo.AutoSize = true;
    _botaoAoVivo.Padding = new Padding (10, 0, 10, 0);
    _botaoAoVivo.Margin = new Padding (0, 0, 8, 0);
    _botaoAoVivo.MinimumSize = new Size (0, Px (32)); // mesma altura dos A−/A+
    _botaoAoVivo.Font = new Font ("Segoe UI Semibold", 10f);
    _botaoAoVivo.Cursor = Cursors.Hand;
    _botaoAoVivo.Visible = false;
    Theme.StyleAccentButton (_botaoAoVivo);
    _botaoAoVivo.Click += (_, _) => AbrirMapa ();
    var fonteHistorico = BotoesFonte (() => _historico);
    fonteHistorico.Margin = new Padding (8, 8, 0, 4);
    // Mesma fileira dos A−/A+ (mesma altura e alinhamento).
    fonteHistorico.Controls.Add (_botaoAoVivo);
    fonteHistorico.Controls.SetChildIndex (_botaoAoVivo, 0);
    linhaHistorico.Controls.Add (fonteHistorico, 1, 0);
    raiz.Controls.Add (linhaHistorico);

    ConfigurarLista (_historico);
    _historico.Columns.Add ("Data", Px (100));
    _historico.Columns.Add ("Status", Px (640));
    RestaurarColunas ();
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
    _mostrarArquivados.Text = "Mostrar arquivados";
    _mostrarArquivados.AutoSize = true;
    _mostrarArquivados.BackColor = Color.Transparent;
    _mostrarArquivados.Cursor = Cursors.Hand;
    _mostrarArquivados.Margin = new Padding (0, 0, Px (28), 0);
    Theme.StyleToggle (_mostrarArquivados, Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
    _mostrarArquivados.CheckedChanged += (_, _) =>
    {
      PreencherLista ();
      PreencherPortaria ();
      var n = _pacotes.Count (p => p.Arquivado);
      _status.Text = !_mostrarArquivados.Checked ? "Mostrando as compras em acompanhamento."
          : n == 0 ? "Nenhuma compra arquivada."
          : $"Mostrando só as arquivadas ({n}) — botão direito para desarquivar.";
    };
    opcoes.Controls.Add (_mostrarArquivados);

    var rotuloIntervalo = new Label
    {
      Text = "Atualizar a cada", AutoSize = true, BackColor = Color.Transparent, Margin = new Padding (0, Px (3), Px (6), 0)
    };
    _intervalo.DropDownStyle = ComboBoxStyle.DropDownList;
    _intervalo.Width = Px (120);
    _intervalo.Margin = new Padding (0);
    foreach (var (_, texto) in Intervalos)
      _intervalo.Items.Add (texto);
    var atual = Array.FindIndex (Intervalos, i => i.Minutos == _config.IntervaloMinutos);
    if (atual < 0)
    {
      // Opção que não existe mais (ex.: 15 minutos): fica a mais próxima.
      atual = Array.IndexOf (Intervalos, Intervalos.MinBy (i => Math.Abs (i.Minutos - _config.IntervaloMinutos)));
      _config.IntervaloMinutos = Intervalos[atual].Minutos;
      _config.Salvar ();
      _timer.Interval = _config.IntervaloMinutos * 60 * 1000;
      ReiniciarTimer ();
    }
    _intervalo.SelectedIndex = atual;
    _intervalo.SelectedIndexChanged += (_, _) =>
    {
      _config.IntervaloMinutos = Intervalos[_intervalo.SelectedIndex].Minutos;
      _config.Salvar ();
      _timer.Interval = _config.IntervaloMinutos * 60 * 1000;
      ReiniciarTimer ();
      MostrarUltimaAtualizacao ();
      // Vale também no celular (pela conta).
      if (_conta.Conectada && !_sincronizando)
      {
        _contaLogo.Stop ();
        _contaLogo.Start ();
      }
    };
    opcoes.Controls.Add (rotuloIntervalo);
    opcoes.Controls.Add (_intervalo);
    // Só aparece na tela de avisos: quanto o app avisa.
    _rotuloAvisarDe.Text = "Ser avisado de";
    _rotuloAvisarDe.AutoSize = true;
    _rotuloAvisarDe.BackColor = Color.Transparent;
    _rotuloAvisarDe.Margin = new Padding (0, 0, Px (6), 0);
    _rotuloAvisarDe.Anchor = AnchorStyles.Right;
    _avisarDe.DropDownStyle = ComboBoxStyle.DropDownList;
    _avisarDe.Width = Px (210);
    _avisarDe.Margin = new Padding (0, 0, Px (16), 0);
    _avisarDe.Anchor = AnchorStyles.Right;
    _avisarDe.Items.AddRange (new object[] { "Todas as atualizações", "Somente entregas" });
    _avisarDe.SelectedIndex = _config.AvisarSoEntregas ? 1 : 0;
    _avisarDe.SelectedIndexChanged += (_, _) =>
    {
      _config.AvisarSoEntregas = _avisarDe.SelectedIndex == 1;
      _config.Salvar ();
      _status.Text = _config.AvisarSoEntregas
          ? "Vou avisar só quando uma compra for entregue ou chegar algo na portaria."
          : "Vou avisar de cada novidade nas encomendas e na portaria.";
    };
    _rotuloAvisarDe.Visible = _avisarDe.Visible = false;
    _topo!.Controls.Add (_rotuloAvisarDe, 2, 0);
    _topo.Controls.Add (_avisarDe, 3, 0);
    // Telegram: também só na tela de avisos.
    // Limpar, Telegram e e-mail: só na tela de avisos.
    _acoesAvisos.AutoSize = true;
    _acoesAvisos.WrapContents = false;
    _acoesAvisos.BackColor = Color.Transparent;
    _acoesAvisos.Margin = new Padding (0);
    _acoesAvisos.Anchor = AnchorStyles.Right;
    _acoesAvisos.Visible = false;
    foreach (var b in new[] { _botaoLembretes, _botaoLimparAvisos, _botaoTelegram, _botaoEmail })
    {
      b.AutoSize = true;
      b.Padding = new Padding (12, 2, 12, 2);
      b.Font = new Font ("Segoe UI Semibold", 10f);
      b.Margin = new Padding (0, 0, 8, 0);
      _acoesAvisos.Controls.Add (b);
    }
    // Horários de retirada: só na tela da portaria.
    _botaoLembretes.Click += (_, _) =>
    {
      using (var f = new LembretesForm (Icon, _config))
        f.ShowDialog (this);
      AtualizarBotaoLembretes ();
    };
    AtualizarBotaoLembretes ();
    _relogioLembretes.Tick += (_, _) => ConferirLembretes ();
    _relogioLembretes.Start ();
    _botaoLimparAvisos.Text = "🧹  Limpar avisos";
    Theme.StyleOutlineButton (_botaoLimparAvisos);
    _botaoLimparAvisos.Click += (_, _) => ExcluirAvisos (todos: true);
    _botaoEmail.Click += (_, _) =>
    {
      using (var f = new EmailForm (Icon, _config))
        f.ShowDialog (this);
      AtualizarBotaoEmail ();
    };
    AtualizarBotaoEmail ();
    _botaoTelegram.Click += (_, _) =>
    {
      using (var f = new TelegramForm (Icon, _config))
        f.ShowDialog (this);
      AtualizarBotaoTelegram ();
    };
    AtualizarBotaoTelegram ();
    _topo.Controls.Add (_acoesAvisos, 4, 0);
    raiz.Controls.Add (opcoes);

    // rodapé
    var rodape = new TableLayoutPanel
    {
      Dock = DockStyle.Top, AutoSize = true, BackColor = Color.Transparent, ColumnCount = 7, RowCount = 1,
      Margin = new Padding (0, 10, 0, 0)
    };
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.Percent, 100));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    rodape.ColumnStyles.Add (new ColumnStyle (SizeType.AutoSize));
    _status.AutoSize = true;
    _status.BackColor = Color.Transparent;
    _status.ForeColor = Theme.PrimaryVariant;
    _status.Font = new Font ("Segoe UI Semibold", 12f);
    _status.Anchor = AnchorStyles.Left;
    var conectarMl = _conectarMl;
    conectarMl.AutoSize = true;
    conectarMl.Padding = new Padding (10, 2, 10, 2);
    conectarMl.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoMl ();
    _acaoConectar[conectarMl] = async () =>
    {
      bool conectou;
      using (var f = new MercadoLivreForm (Icon))
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _mlConectado = true;
        AtualizarBotaoMl ();
        await AtualizarTudoAsync ();
      }
    };
    _conectarRastreae.AutoSize = true;
    _conectarRastreae.Padding = new Padding (10, 2, 10, 2);
    _conectarRastreae.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoRastreae ();
    _conectarCorreios.AutoSize = true;
    _conectarCorreios.Padding = new Padding (10, 2, 10, 2);
    _conectarCorreios.Margin = new Padding (0, 0, 8, 0);
    Correios.ChaveProtegida = _config.PacoteVicioChaveProtegida;
    AtualizarBotaoCorreios ();
    _acaoConectar[_conectarCorreios] = async () =>
    {
      bool conectou;
      using (var f = new CorreiosForm (Icon, _config))
      {
        f.ShowDialog (this);
        conectou = f.Conectou;
      }
      AtualizarBotaoCorreios ();
      if (conectou)
      {
        // Chave nova: consulta já, sem esperar o intervalo.
        foreach (var p in _pacotes.Where (p => p.Transportadora == Correios.Transportadora))
          p.ConsultadoEm = null;
        await AtualizarTudoAsync ();
      }
    };
    _acaoConectar[_conectarRastreae] = async () =>
    {
      bool conectou;
      using (var f = new RastreaeForm (Icon))
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _config.RastreaeConectado = true;
        _config.Salvar ();
        AtualizarBotaoRastreae ();
        await AtualizarTudoAsync ();
      }
    };
    _conectarAmazon.AutoSize = true;
    _conectarAmazon.Padding = new Padding (10, 2, 10, 2);
    _conectarAmazon.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoAmazon ();
    _acaoConectar[_conectarAmazon] = async () =>
    {
      bool conectou;
      using (var f = new ConexaoForm (Icon, "Amazon", Amazon.PaginaPedidos, Amazon.NaPaginaDePedidos) { ManterSessao = true })
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _config.AmazonConectado = true;
        _config.Salvar ();
        AtualizarBotaoAmazon ();
        await AtualizarTudoAsync ();
      }
    };
    _conectarShopee.AutoSize = true;
    _conectarShopee.Padding = new Padding (10, 2, 10, 2);
    _conectarShopee.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoShopee ();
    _acaoConectar[_conectarShopee] = async () =>
    {
      bool conectou;
      using (var f = new ConexaoForm (Icon, "Shopee", ShopeeConta.PaginaCompras, ShopeeConta.NasCompras)
             { ManterSessao = true, LogadoPelaResposta = ShopeeConta.EhListaDePedidos })
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _config.ShopeeConectado = true;
        // Acabou de entrar (ou de resolver a verificação): lê já, sem esperar a próxima vez.
        _config.ShopeeVerificar = false;
        _config.ShopeeQuedas = 0;
        _config.ShopeeLidaEm = default;
        _config.Salvar ();
        AtualizarBotaoShopee ();
        await AtualizarTudoAsync ();
      }
    };
    _conectarUltrafarma.AutoSize = true;
    _conectarUltrafarma.Padding = new Padding (10, 2, 10, 2);
    _conectarUltrafarma.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoUltrafarma ();
    _acaoConectar[_conectarUltrafarma] = async () =>
    {
      bool conectou;
      using (var f = new ConexaoForm (Icon, "Ultrafarma", Ultrafarma.PaginaPedidos, Ultrafarma.NosPedidos) { ManterSessao = true })
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _config.UltrafarmaConectado = true;
        _config.Salvar ();
        AtualizarBotaoUltrafarma ();
        await AtualizarTudoAsync ();
      }
    };
    _conectarSamsung.AutoSize = true;
    _conectarSamsung.Padding = new Padding (10, 2, 10, 2);
    _conectarSamsung.Margin = new Padding (0, 0, 8, 0);
    AtualizarBotaoSamsung ();
    _acaoConectar[_conectarSamsung] = async () =>
    {
      bool conectou;
      using (var f = new ConexaoForm (Icon, "Samsung", Samsung.PaginaLogin, Samsung.NosPedidos) { ManterSessao = true })
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (conectou)
      {
        _config.SamsungConectado = true;
        _config.Salvar ();
        AtualizarBotaoSamsung ();
        await AtualizarTudoAsync ();
      }
    };
    _atualizar.Text = "Atualizar agora";
    _atualizar.AutoSize = true;
    _atualizar.Padding = new Padding (12, 2, 12, 2);
    _atualizar.Margin = new Padding (0);
    Theme.StylePrimaryButton (_atualizar);
    _atualizar.Click += async (_, _) => await AtualizarTudoAsync (manual: true);
    rodape.Controls.Add (_status, 0, 0);
    _conexoes.AutoSize = true;
    _conexoes.AutoSizeMode = AutoSizeMode.GrowAndShrink; // "Voltar" é bem mais curto que "Conexões (…)"
    _conexoes.Padding = new Padding (10, 2, 10, 2);
    _conexoes.Margin = new Padding (0, 0, 8, 0);
    // Fechado: abre os grupos. Aberto vira "Voltar": sobe um nível (loja → grupos → fechado).
    _conexoes.Click += (_, _) =>
    {
      if (_grupoAberto is not null)
        _grupoAberto = null;
      else
        _conexoesAbertas = !_conexoesAbertas;
      MostrarConexoes ();
    };
    foreach (var (botao, acao) in _acaoConectar)
      botao.Click += async (_, _) => await acao ();
    MostrarConexoes ();
    rodape.Controls.Add (_painelConexoes, 5, 0);
    _botaoConta.AutoSize = true;
    _botaoConta.Padding = new Padding (10, 2, 10, 2);
    _botaoConta.Margin = new Padding (0, 0, 8, 0);
    _botaoConta.Click += (_, _) =>
    {
      using (var f = new SincroniaForm (Icon, _conta, SincronizarContaAsync))
        f.ShowDialog (this);
      AtualizarBotaoConta ();
    };
    AtualizarBotaoConta ();
    _relogioConta.Tick += async (_, _) => { if (!_atualizando) await SincronizarContaAsync (); };
    _relogioConta.Start ();
    _contaLogo.Tick += async (_, _) =>
    {
      _contaLogo.Stop ();
      if (!_atualizando)
        await SincronizarContaAsync ();
    };
    Armazenamento.Salvou += () =>
    {
      if (_sincronizando || !_conta.Conectada)
        return;
      _contaLogo.Stop ();
      _contaLogo.Start ();
    };
    rodape.Controls.Add (_botaoConta, 4, 0);
    rodape.Controls.Add (_atualizar, 6, 0);
    raiz.Controls.Add (rodape);
  }

  /// <summary>Botão roxo "Conectar…" quando desconectado; verde-água "Conectado…" quando o login está valendo.</summary>
  private void AtualizarBotaoMl ()
  {
    if (_mlConectado)
    {
      _conectarMl.Text = "✔ Conectado ao Mercado Livre";
      Theme.StyleAccentButton (_conectarMl);
    }
    else
    {
      _conectarMl.Text = "Conectar Mercado Livre";
      Theme.StyleOutlineButton (_conectarMl);
    }
    AtualizarBotaoConexoes ();
  }

  private void AtualizarBotaoShopee ()
  {
    if (_config.ShopeeConectado && _config.ShopeeVerificar)
    {
      _conectarShopee.Text = "⚠ Verificar Shopee";
      Theme.StyleOutlineButton (_conectarShopee);
    }
    else if (_config.ShopeeConectado)
    {
      _conectarShopee.Text = "✔ Conectado à Shopee";
      Theme.StyleAccentButton (_conectarShopee);
    }
    else
    {
      _conectarShopee.Text = "Conectar Shopee";
      Theme.StyleOutlineButton (_conectarShopee);
    }
    AtualizarBotaoConexoes ();
  }

  private void AtualizarBotaoAmazon ()
  {
    if (_config.AmazonConectado)
    {
      _conectarAmazon.Text = "✔ Conectado à Amazon";
      Theme.StyleAccentButton (_conectarAmazon);
    }
    else
    {
      _conectarAmazon.Text = "Conectar Amazon";
      Theme.StyleOutlineButton (_conectarAmazon);
    }
    AtualizarBotaoConexoes ();
  }

  private static readonly string[] Grupos = { "Marketplaces", "Farmácias", "Transportadoras" };

  private Button[] LojasDoGrupo (string grupo) => grupo switch
  {
    "Marketplaces" => new[] { _conectarShopee, _conectarAmazon, _conectarMl, _conectarSamsung },
    "Farmácias" => new[] { _conectarUltrafarma },
    _ => new[] { _conectarRastreae, _conectarCorreios }
  };

  /// <summary>
  ///     Monta os botões do rodapé: só "Conexões" (fechado), os grupos (aberto) ou as lojas do grupo escolhido.
  /// </summary>
  private void MostrarConexoes ()
  {
    _painelConexoes.SuspendLayout ();
    _painelConexoes.Controls.Clear ();
    _painelConexoes.Controls.Add (_conexoes);
    if (_conexoesAbertas && _grupoAberto is null)
    {
      foreach (var b in _botoesGrupo)
        b.Dispose ();
      _botoesGrupo.Clear ();
      foreach (var g in Grupos)
      {
        var lojas = LojasDoGrupo (g);
        var b = new Button
        {
          Text = $"{g} ({lojas.Count (x => x.Text.StartsWith ("✔"))}/{lojas.Length})  ▸", AutoSize = true,
          Padding = new Padding (10, 2, 10, 2), Margin = new Padding (0, 0, 8, 0)
        };
        Theme.StyleOutlineButton (b);
        var grupo = g;
        b.Click += (_, _) =>
        {
          _grupoAberto = grupo;
          MostrarConexoes ();
        };
        _botoesGrupo.Add (b);
        _painelConexoes.Controls.Add (b);
      }
    }
    else if (_conexoesAbertas && _grupoAberto is { } aberto)
    {
      foreach (var b in _botoesGrupo)
        b.Dispose ();
      _botoesGrupo.Clear ();
      foreach (var loja in LojasDoGrupo (aberto))
        _painelConexoes.Controls.Add (loja);
    }
    AtualizarBotaoConexoes ();
    _painelConexoes.ResumeLayout ();
  }

  private void AtualizarBotaoConexoes ()
  {
    var ligados = new[] { _conectarShopee, _conectarAmazon, _conectarMl, _conectarSamsung, _conectarUltrafarma, _conectarRastreae, _conectarCorreios }
        .Count (b => b.Text.StartsWith ("✔"));
    _conexoes.Text = _conexoesAbertas ? "◂  Voltar" : (ligados == 0 ? "🔗  Conectar lojas  ▸" : $"🔗  Conexões ({ligados} conectadas)  ▸");
    // Conexões e as lojas em verde-água; os grupos no roxo; "Voltar" só contornado de verde (fundo branco),
    // para não parecer mais uma loja.
    Theme.StyleAccentButton (_conexoes);
    _conexoes.FlatAppearance.BorderSize = 0;
    if (_conexoesAbertas)
    {
      _conexoes.BackColor = Color.White;
      _conexoes.ForeColor = Theme.SecondaryDark;
      _conexoes.FlatAppearance.BorderSize = 2;
      _conexoes.FlatAppearance.BorderColor = Theme.SecondaryDark;
      _conexoes.FlatAppearance.MouseOverBackColor = ControlPaint.LightLight (Theme.Secondary);
      _conexoes.FlatAppearance.MouseDownBackColor = ControlPaint.Light (Theme.Secondary, 0.6f);
    }
  }

  private void AtualizarBotaoSamsung ()
  {
    if (_config.SamsungConectado)
    {
      _conectarSamsung.Text = "✔ Conectado à Samsung";
      Theme.StyleAccentButton (_conectarSamsung);
    }
    else
    {
      _conectarSamsung.Text = "Conectar Samsung";
      Theme.StyleOutlineButton (_conectarSamsung);
    }
    AtualizarBotaoConexoes ();
  }

  private void AtualizarBotaoUltrafarma ()
  {
    if (_config.UltrafarmaConectado)
    {
      _conectarUltrafarma.Text = "✔ Conectado à Ultrafarma";
      Theme.StyleAccentButton (_conectarUltrafarma);
    }
    else
    {
      _conectarUltrafarma.Text = "Conectar Ultrafarma";
      Theme.StyleOutlineButton (_conectarUltrafarma);
    }
    AtualizarBotaoConexoes ();
  }

  private void AtualizarBotaoCorreios ()
  {
    if (_config.PacoteVicioChaveProtegida.Length > 0)
    {
      _conectarCorreios.Text = "✔ Correios conectado";
      Theme.StyleAccentButton (_conectarCorreios);
    }
    else
    {
      _conectarCorreios.Text = "Conectar Correios";
      Theme.StyleOutlineButton (_conectarCorreios);
    }
    AtualizarBotaoConexoes ();
  }

  private void AtualizarBotaoRastreae ()
  {
    if (_config.RastreaeConectado)
    {
      _conectarRastreae.Text = "✔ Conectado ao Rastreaê";
      Theme.StyleAccentButton (_conectarRastreae);
    }
    else
    {
      _conectarRastreae.Text = "Conectar Rastreaê";
      Theme.StyleOutlineButton (_conectarRastreae);
    }
    AtualizarBotaoConexoes ();
  }

  /// <summary>Abre (ou fecha, se já está aberto) o mapa do entregador da compra selecionada.</summary>
  private void AbrirMapa ()
  {
    // O mapa fica na página da compra (a do clique duplo), não na do envio.
    if (_lista.SelectedItems.Count == 0 || _lista.SelectedItems[0].Tag is not Pacote p || (p.Link ?? p.LinkEnvio) is not { } link)
      return;
    var mesmo = _mapa is { IsDisposed: false } && _mapa.Tag == p;
    _mapa?.Close ();
    _mapa = null;
    if (mesmo)
      return;
    _mapa = new MapaForm (this, Icon, "Entregador ao vivo — " + Nome (p), link) { Tag = p };
    _mapa.FormClosed += (s, _) => { if (_mapa == s) _mapa = null; };
    _mapa.Show ();
  }

  /// <summary>Botões "A−" / "A+" que mudam a letra de uma tabela (guardado por tabela).</summary>
  private FlowLayoutPanel BotoesFonte (Func<ListView> alvo)
  {
    var painel = new FlowLayoutPanel
    {
      AutoSize = true, WrapContents = false, BackColor = Color.Transparent, Margin = new Padding (0, 0, 8, 0),
      Anchor = AnchorStyles.Right
    };
    foreach (var (texto, passo, dica) in new[] { ("A−", -1f, "Diminuir a letra da tabela"), ("A+", 1f, "Aumentar a letra da tabela") })
    {
      var b = new Button { Text = texto, AutoSize = true, Padding = new Padding (6, 0, 6, 0), Margin = new Padding (0, 0, 4, 0),
        MinimumSize = new Size (0, Px (32)),
        Font = new Font ("Segoe UI Semibold", 10f), Cursor = Cursors.Hand };
      Theme.StyleOutlineButton (b);
      _dicas.SetToolTip (b, dica);
      b.Click += (_, _) =>
      {
        var lv = alvo ();
        MudarFonte (lv, lv.Font.SizeInPoints + passo);
      };
      painel.Controls.Add (b);
    }
    return painel;
  }

  private void MudarFonte (ListView lv, float tamanho, bool salvar = true)
  {
    tamanho = Math.Clamp (tamanho, 8f, 22f);
    if (Math.Abs (lv.Font.SizeInPoints - tamanho) < 0.1f)
      return;
    var fator = tamanho / lv.Font.SizeInPoints;
    lv.Font = new Font ("Segoe UI", tamanho);
    lv.Invalidate ();
    // Colunas acompanham a letra; a que ocupa o resto (automática) se refaz em seguida.
    _ajustandoColunas = true;
    try
    {
      foreach (ColumnHeader c in lv.Columns)
        c.Width = Math.Max (Px (30), (int)Math.Round (c.Width * fator));
    }
    finally
    {
      _ajustandoColunas = false;
    }
    if (!salvar)
      return;
    if (_colunasManuais.Contains (lv))
      SalvarColunas ();
    AjustarColunas ();
    _config.TamanhoFonte[NomeLista (lv)] = tamanho;
    _config.Salvar ();
  }

  private void ConfigurarLista (ListView lv)
  {
    // Desenho em memória: troca de seleção sem piscar nem travar.
    typeof (ListView).GetProperty ("DoubleBuffered",
            System.Reflection.BindingFlags.Instance | System.Reflection.BindingFlags.NonPublic)!
        .SetValue (lv, true);
    Font? fonteCabecalho = null; // criada no primeiro desenho, já com a fonte final da lista
    lv.Dock = DockStyle.Fill;
    lv.View = View.Details;
    lv.FullRowSelect = true;
    // Lista de compras e portaria: Ctrl+clique / Shift+clique / Ctrl+setas selecionam várias.
    lv.MultiSelect = (lv == _lista || lv == _portaria || lv == _avisosLista);
    if (lv.MultiSelect)
      lv.KeyDown += (_, e) =>
      {
        // Ctrl+seta soma a linha de cima/baixo à seleção; Ctrl+Page Up/Down soma uma página inteira.
        if (!e.Control || e.KeyCode is not (Keys.Up or Keys.Down or Keys.PageUp or Keys.PageDown)
            || lv.FocusedItem is not { } atual)
          return;
        var passo = 1;
        if (e.KeyCode is Keys.PageUp or Keys.PageDown)
        {
          var altura = atual.Bounds.Height;
          var topo = lv.TopItem?.Bounds.Top ?? 0;
          passo = Math.Max (1, altura > 0 ? (lv.ClientSize.Height - topo) / altura - 1 : 10);
        }
        var para = e.KeyCode is Keys.Up or Keys.PageUp ? -1 : 1;
        var fim = Math.Clamp (atual.Index + para * passo, 0, lv.Items.Count - 1);
        e.Handled = e.SuppressKeyPress = true;
        if (fim == atual.Index)
          return;
        lv.BeginUpdate ();
        for (var i = atual.Index; i != fim + para; i += para)
          lv.Items[i].Selected = true;
        lv.EndUpdate ();
        lv.Items[fim].Focused = true;
        lv.Items[fim].EnsureVisible ();
      };
    lv.HideSelection = false;
    lv.HeaderStyle = ColumnHeaderStyle.Clickable; // botão direito no título abre o menu (no histórico: alinhamento)
    lv.BorderStyle = BorderStyle.FixedSingle;
    lv.Margin = new Padding (0);

    // Títulos das colunas num cinza um pouco mais escuro; as linhas continuam com o desenho padrão.
    lv.OwnerDraw = true;
    lv.DrawItem += (_, _) => { }; // cada célula é desenhada em DrawSubItem
    lv.DrawSubItem += (_, e) =>
    {
      // Desenho próprio para manter a cor do texto (verde = entregue), o fundo alternado e a seleção azul.
      if (e.Item is null || e.SubItem is null)
        return;
      var selecionado = e.Item.Selected;
      var fundo = selecionado ? SystemColors.Highlight : e.Item.BackColor;
      var texto = selecionado ? SystemColors.HighlightText : e.Item.ForeColor;
      using (var b = new SolidBrush (fundo))
        e.Graphics.FillRectangle (b, e.Bounds);
      // Linha com aviso não lido e selecionada: o azul cobriria o amarelo, então fica uma faixa amarela à esquerda.
      var recuo = 0;
      if (selecionado && e.Item.BackColor == Theme.Novidade && e.Item.SubItems[0] == e.SubItem)
      {
        recuo = Px (6);
        using var faixa = new SolidBrush (Theme.Novidade);
        e.Graphics.FillRectangle (faixa, e.Bounds.X, e.Bounds.Y, recuo, e.Bounds.Height);
      }
      var area = new Rectangle (e.Bounds.X + recuo + (e.ColumnIndex == 0 ? 4 : 6), e.Bounds.Y, e.Bounds.Width - recuo - 10, e.Bounds.Height);
      if (lv == _lista && e.ColumnIndex == ColLoja)
      {
        // Selo da loja antes do nome.
        var lado = Math.Min (e.Bounds.Height - Px (4), Px (24));
        var selo = new Rectangle (area.X, e.Bounds.Y + (e.Bounds.Height - lado) / 2, lado, lado);
        Lojas.DesenharSelo (e.Graphics, e.SubItem.Text, selo);
        area = new Rectangle (selo.Right + Px (7), area.Y, area.Right - selo.Right - Px (7), area.Height);
      }
      TextRenderer.DrawText (e.Graphics, e.SubItem.Text, lv.Font, area, texto,
          TextFormatFlags.VerticalCenter | Alinhar (lv, e.ColumnIndex) | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix
          | TextFormatFlags.SingleLine);
    };
    lv.DrawColumnHeader += (_, e) =>
    {
      using (var fundo = new SolidBrush (Theme.Cabecalho))
        e.Graphics.FillRectangle (fundo, e.Bounds);
      using (var linha = new Pen (Theme.CabecalhoDivisoria))
        e.Graphics.DrawLine (linha, e.Bounds.Right - 1, e.Bounds.Top + 4, e.Bounds.Right - 1, e.Bounds.Bottom - 5);
      if (fonteCabecalho is null || fonteCabecalho.Size != lv.Font.Size)
        fonteCabecalho = new Font (lv.Font, FontStyle.Bold);
      var fonte = fonteCabecalho;
      var area = Rectangle.Inflate (e.Bounds, -6, 0);
      var corTexto = Theme.OnSurface;
      if ((lv == _lista || lv == _portaria || lv == _avisosLista))
      {
        var (filtros, ordemColuna, crescente) = lv == _lista
            ? (_filtros, _ordemColuna, _ordemCrescente)
            : lv == _portaria
                ? (_filtrosPortaria, _ordemPortaria, _ordemPortariaCrescente)
                : (_filtrosAvisos, _ordemAvisos, _ordemAvisosCrescente);
        // Seta de filtro: cinza normalmente, roxa quando há filtro ou ordenação nesta coluna.
        var ativo = filtros.ContainsKey (e.ColumnIndex) || ordemColuna == e.ColumnIndex;
        if (ativo)
          corTexto = Theme.Primary;
        var seta = filtros.ContainsKey (e.ColumnIndex) ? "▼" : ordemColuna == e.ColumnIndex ? (crescente ? "▲" : "▼") : "▾";
        var larguraSeta = Px (16);
        var areaSeta = new Rectangle (e.Bounds.Right - larguraSeta - 4, e.Bounds.Y, larguraSeta, e.Bounds.Height);
        TextRenderer.DrawText (e.Graphics, seta, lv.Font, areaSeta, ativo ? Theme.Primary : Theme.Muted,
            TextFormatFlags.VerticalCenter | TextFormatFlags.HorizontalCenter | TextFormatFlags.NoPrefix);
        area.Width -= larguraSeta;
      }
      TextRenderer.DrawText (e.Graphics, e.Header?.Text, fonte, area, corTexto,
          TextFormatFlags.VerticalCenter | Alinhar (lv, e.ColumnIndex) | TextFormatFlags.EndEllipsis | TextFormatFlags.NoPrefix);
    };
  }

  private void AjustarColunas ()
  {
    // Pode ser chamado de dentro de si mesmo (a barra de rolagem muda o tamanho da lista): só quem
    // ligou a proteção desliga, senão o resto do ajuste pareceria feito à mão.
    var antes = _ajustandoColunas;
    _ajustandoColunas = true;
    try
    {
      AjustarColunasSemAviso ();
    }
    finally
    {
      _ajustandoColunas = antes;
    }
  }

  /// <summary>
  ///     Duplo clique na divisória: largura para caber o texto das linhas, e nunca menor que o título da coluna.
  /// </summary>
  private void CaberTexto (ListView lv, int coluna)
  {
    if (coluna < 0 || coluna >= lv.Columns.Count)
      return;
    using var negrito = new Font (lv.Font, FontStyle.Bold);
    var flags = TextFormatFlags.NoPrefix | TextFormatFlags.SingleLine;
    var titulo = TextRenderer.MeasureText (lv.Columns[coluna].Text, negrito, Size.Empty, flags).Width
                 + ((lv == _lista || lv == _portaria || lv == _avisosLista) ? Px (16) + 4 : 0) + 12;
    var maior = titulo;
    foreach (ListViewItem item in lv.Items)
    {
      var texto = coluna < item.SubItems.Count ? item.SubItems[coluna].Text : "";
      var w = TextRenderer.MeasureText (texto, lv.Font, Size.Empty, flags).Width + 14;
      if (lv == _lista && coluna == ColLoja)
        w += Math.Min (lv.Font.Height + Px (8), Px (24)) + Px (7);
      maior = Math.Max (maior, w);
    }
    _colunasManuais.Add (lv);
    _ajustandoColunas = true;
    try
    {
      lv.Columns[coluna].Width = maior;
    }
    finally
    {
      _ajustandoColunas = false;
    }
    _salvarColunas.Start ();
  }

  /// <summary>Ele arrastou uma divisória: respeita a largura que ele quiser (até esconder a coluna).</summary>
  private void ColunaArrastada (ListView lv)
  {
    if (_ajustandoColunas)
      return;
    _colunasManuais.Add (lv);
    _salvarColunas.Start ();
  }

  private string NomeLista (ListView lv) =>
      lv == _lista ? "lista" : lv == _portaria ? "portaria" : lv == _avisosLista ? "avisos" : "historico";

  private void SalvarColunas ()
  {
    foreach (var lv in new ListView[] { _lista, _historico, _portaria, _avisosLista })
    {
      var nome = NomeLista (lv);
      if (_colunasManuais.Contains (lv))
        _config.LargurasColunas[nome] = lv.Columns.Cast<ColumnHeader> ().Select (c => (int)Math.Round (c.Width * 96.0 / DeviceDpi)).ToArray ();
      else
        _config.LargurasColunas.Remove (nome);
      var ordem = lv.Columns.Cast<ColumnHeader> ().Select (c => c.DisplayIndex).ToArray ();
      if (ordem.Select ((d, i) => d == i).All (x => x))
        _config.OrdemColunas.Remove (nome);
      else
        _config.OrdemColunas[nome] = ordem;
    }
    _config.Salvar ();
  }

  /// <summary>Volta larguras e ordem que ele guardou da última vez.</summary>
  private void RestaurarColunas ()
  {
    foreach (var lv in new ListView[] { _lista, _historico, _portaria, _avisosLista })
    {
      _largurasPadrao[lv] = lv.Columns.Cast<ColumnHeader> ().Select (c => c.Width).ToArray ();
      var nome = NomeLista (lv);
      if (_config.TamanhoFonte.TryGetValue (nome, out var tamanho))
        MudarFonte (lv, tamanho, salvar: false);
      _ajustandoColunas = true;
      try
      {
        if (_config.LargurasColunas.TryGetValue (nome, out var larguras) && larguras.Length == lv.Columns.Count)
        {
          for (var i = 0; i < larguras.Length; i++)
            lv.Columns[i].Width = Px (Math.Max (0, larguras[i]));
          _colunasManuais.Add (lv);
        }
        if (_config.OrdemColunas.TryGetValue (nome, out var ordem) && ordem.Length == lv.Columns.Count
            && ordem.OrderBy (x => x).SequenceEqual (Enumerable.Range (0, ordem.Length)))
          for (var i = 0; i < ordem.Length; i++)
            lv.Columns[i].DisplayIndex = ordem[i];
      }
      finally
      {
        _ajustandoColunas = false;
      }
    }
  }

  /// <summary>Menu do título: tamanhos e ordem originais.</summary>
  private void ColunasPadrao (ListView lv)
  {
    _ajustandoColunas = true;
    try
    {
      if (_largurasPadrao.TryGetValue (lv, out var larguras))
        for (var i = 0; i < larguras.Length && i < lv.Columns.Count; i++)
          lv.Columns[i].Width = larguras[i];
      for (var i = 0; i < lv.Columns.Count; i++)
        lv.Columns[i].DisplayIndex = i;
    }
    finally
    {
      _ajustandoColunas = false;
    }
    _colunasManuais.Remove (lv);
    AjustarColunas ();
    SalvarColunas ();
    lv.Invalidate ();
  }

  private void AjustarColunasSemAviso ()
  {
    if (_lista.Columns.Count == 8 && !_colunasManuais.Contains (_lista))
    {
      // A coluna "Status atual" ocupa o espaço que sobra.
      var resto = _lista.ClientSize.Width;
      for (var c = 0; c < _lista.Columns.Count; c++)
        if (c != ColStatus)
          resto -= _lista.Columns[c].Width;
      var largura = Math.Max (Px (100), resto - 2);
      if (_lista.Columns[ColStatus].Width != largura)
        _lista.Columns[ColStatus].Width = largura;
    }
    if (_portaria.Columns.Count == 6 && !_colunasManuais.Contains (_portaria) && _portaria.ClientSize.Width > 0)
    {
      // A "Descrição" ocupa o espaço que sobra.
      var resto = _portaria.ClientSize.Width;
      for (var c = 0; c < _portaria.Columns.Count; c++)
        if (c != 1)
          resto -= _portaria.Columns[c].Width;
      var largura = Math.Max (Px (200), resto - Px (4));
      if (_portaria.Columns[1].Width != largura)
        _portaria.Columns[1].Width = largura;
    }
    if (_avisosLista.Columns.Count == 3 && !_colunasManuais.Contains (_avisosLista) && _avisosLista.ClientSize.Width > 0)
    {
      var largura = Math.Max (Px (200), _avisosLista.ClientSize.Width - _avisosLista.Columns[0].Width - _avisosLista.Columns[1].Width - Px (4));
      if (_avisosLista.Columns[2].Width != largura)
        _avisosLista.Columns[2].Width = largura;
    }
    if (_historico.Columns.Count == 2 && !_colunasManuais.Contains (_historico))
    {
      var largura = Math.Max (Px (200), _historico.ClientSize.Width - _historico.Columns[0].Width);
      if (_historico.Columns[1].Width != largura)
        _historico.Columns[1].Width = largura;
    }
  }

  // ---------------------------------------------------------------- dados

  /// <summary>Textos das células de um pacote, na ordem das colunas.</summary>
  private static string[] Celulas (Pacote p)
  {
    var ultimo = p.Eventos.FirstOrDefault ();
    var texto = p.Erro ?? ultimo?.Descricao ?? "Consultando…";
    // A previsão tem coluna própria: tira ela do fim do status ("A caminho — Chegará amanhã"),
    // mas só quando é só a data — com horário ("hoje entre 12h20 e 14h") a coluna não mostra, então fica.
    if (p.Erro is null && p.Previsao is { Length: > 0 } prev && texto.EndsWith (" — " + prev, StringComparison.Ordinal)
        && !System.Text.RegularExpressions.Regex.IsMatch (prev, @"\d{1,2}(h|:\d{2})"))
      texto = texto[..^(prev.Length + 3)];
    return new[]
    {
      p.Transportadora,
      string.IsNullOrWhiteSpace (p.Apelido) ? p.Transportadora : p.Apelido,
      p.Codigo,
      (p.Arquivado ? "📁 " : p.Entregue ? "✅ " : "🚚 ") + texto,
      p.TextoPrevisao,
      ultimo is null ? "" : ultimo.QuandoTexto,
      p.DataCompra?.ToString ("dd/MM/yyyy") ?? "",
      DiasPassados (p)
    };
  }

  /// <summary>Valor usado para ordenar (datas e dias como números, o resto como texto).</summary>
  private static IComparable ChaveOrdem (Pacote p, int coluna) => coluna switch
  {
    ColAtualizacao => p.Eventos.FirstOrDefault ()?.Quando ?? DateTime.MinValue,
    ColCompra => p.DataCompra ?? DateTime.MinValue,
    ColPrevisao => p.Entregue ? DateTime.MaxValue : p.PrevisaoInicio ?? DateTime.MaxValue,
    ColTempo => p.DataCompra is { } c && !Cancelado (p) ? ((p.Entregue && p.Eventos.Count > 0 ? p.Eventos[0].Quando.Date : DateTime.Today) - c.Date).Days : -1,
    _ => Celulas (p)[coluna]
  };

  /// <summary>Pacotes que aparecem na lista (arquivados e filtros), na ordem escolhida.</summary>
  private List<Pacote> PacotesVisiveis (int ignorarFiltroDaColuna = -1)
  {
    // Marcado: só os arquivados. Desmarcado: só os que não estão arquivados.
    IEnumerable<Pacote> q = _pacotes.Where (p => p.Arquivado == _mostrarArquivados.Checked);
    foreach (var (col, valor) in _filtros)
      if (col != ignorarFiltroDaColuna)
        q = q.Where (p => Celulas (p)[col] == valor);
    if (_ordemColuna >= 0)
      q = _ordemCrescente ? q.OrderBy (p => ChaveOrdem (p, _ordemColuna)) : q.OrderByDescending (p => ChaveOrdem (p, _ordemColuna));
    return q.ToList ();
  }

  private void PreencherLista ()
  {
    var selecionado = (_lista.SelectedItems.Count > 0 ? _lista.SelectedItems[0].Tag as Pacote : null)?.Codigo;
    var novidades = RefsNaoLidas ();
    _lista.BeginUpdate ();
    _lista.Items.Clear ();
    foreach (var p in PacotesVisiveis ())
    {
      var item = new ListViewItem (Celulas (p)) { Tag = p };
      item.BackColor = novidades.Contains (RefPacote (p)) ? Theme.Novidade
          : _lista.Items.Count % 2 == 0 ? Color.White : Theme.Zebra;
      if (p.Arquivado)
        item.ForeColor = Theme.Muted;
      else if (p.Erro is not null)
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

  // ---------------------------------------------------------------- filtros e menus

  private TextFormatFlags Alinhar (ListView lv, int coluna) =>
      _config.Alinhamento.TryGetValue (NomeLista (lv), out var a) && coluna >= 0 && coluna < a.Length
          ? a[coluna] switch { 1 => TextFormatFlags.HorizontalCenter, 2 => TextFormatFlags.Right, _ => TextFormatFlags.Left }
          : TextFormatFlags.Left;

  /// <summary>"Alinhar à esquerda / Centralizar / Alinhar à direita" para a coluna clicada (guardado por tabela).</summary>
  private void OpcoesAlinhamento (ContextMenuStrip menu, ListView lv, int coluna)
  {
    var nome = NomeLista (lv);
    var atual = _config.Alinhamento.TryGetValue (nome, out var a) && coluna < a.Length ? a[coluna] : 0;
    menu.Items.Add (new ToolStripSeparator ());
    foreach (var (texto, valor) in new[] { ("Alinhar à esquerda", 0), ("Centralizar", 1), ("Alinhar à direita", 2) })
      menu.Items.Add (new ToolStripMenuItem (texto, null, (_, _) =>
      {
        var lista = _config.Alinhamento.TryGetValue (nome, out var v) && v.Length == lv.Columns.Count ? v : new int[lv.Columns.Count];
        lista[coluna] = valor;
        if (lista.All (x => x == 0))
          _config.Alinhamento.Remove (nome);
        else
          _config.Alinhamento[nome] = lista;
        _config.Salvar ();
        lv.Invalidate ();
      }) { Checked = atual == valor });
  }

  /// <summary>Botão direito no título do histórico: só alinhamento e voltar colunas.</summary>
  private void MostrarMenuHistorico (int coluna)
  {
    var menu = new MenuGrande { ShowCheckMargin = true, ShowImageMargin = false };
    OpcoesAlinhamento (menu, _historico, coluna);
    menu.Items.RemoveAt (0); // separador inicial
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Voltar colunas ao tamanho e ordem originais", null, (_, _) => ColunasPadrao (_historico));
    menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
    menu.Show (Cursor.Position);
  }

  /// <summary>Botão direito no título de uma coluna: ordenar ou filtrar por um valor dela.</summary>
  private void MostrarMenuFiltro (int coluna)
  {
    var menu = new MenuGrande { ShowCheckMargin = true, ShowImageMargin = false };
    menu.Items.Add (new ToolStripMenuItem ("Ordenar crescente", null, (_, _) => Ordenar (coluna, true))
      { Checked = _ordemColuna == coluna && _ordemCrescente });
    menu.Items.Add (new ToolStripMenuItem ("Ordenar decrescente", null, (_, _) => Ordenar (coluna, false))
      { Checked = _ordemColuna == coluna && !_ordemCrescente });
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add (new ToolStripMenuItem ("Mostrar todos", null, (_, _) => Filtrar (coluna, null))
      { Checked = !_filtros.ContainsKey (coluna) });

    // Valores que aparecem nesta coluna (considerando os outros filtros).
    var valores = PacotesVisiveis (coluna).Select (p => Celulas (p)[coluna]).Where (v => v.Length > 0)
        .Distinct ().OrderBy (v => v).ToList ();
    foreach (var v in valores.Take (40))
    {
      var valor = v;
      menu.Items.Add (new ToolStripMenuItem (valor.Length > 70 ? valor[..70] + "…" : valor, null, (_, _) => Filtrar (coluna, valor))
        { Checked = _filtros.TryGetValue (coluna, out var f) && f == valor });
    }
    if (_filtros.Count > 0)
    {
      menu.Items.Add (new ToolStripSeparator ());
      menu.Items.Add ("Limpar todos os filtros", null, (_, _) => { _filtros.Clear (); PreencherLista (); _lista.Invalidate (); });
    }
    OpcoesAlinhamento (menu, _lista, coluna);
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Voltar colunas ao tamanho e ordem originais", null, (_, _) => { ColunasPadrao (_lista); ColunasPadrao (_historico); });
    menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
    menu.Show (Cursor.Position);
  }

  private void Ordenar (int coluna, bool crescente)
  {
    _ordemColuna = coluna;
    _ordemCrescente = crescente;
    PreencherLista ();
    _lista.Invalidate ();
  }

  private void Filtrar (int coluna, string? valor)
  {
    if (valor is null)
      _filtros.Remove (coluna);
    else
      _filtros[coluna] = valor;
    PreencherLista ();
    _lista.Invalidate ();
    _status.Text = _filtros.Count == 0 ? "Mostrando todas as compras." : $"Filtro ativo — {_lista.Items.Count} de {_pacotes.Count} compras.";
  }

  /// <summary>Botão direito numa compra.</summary>
  private void MostrarMenuItem (Pacote p, Point onde)
  {
    var menu = new MenuGrande ();
    if (p.Link is { } link)
      menu.Items.Add ("Abrir página do pedido", null,
          (_, _) => System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (link) { UseShellExecute = true }));
    if (p.LinkRastreio is { } rastreio)
      menu.Items.Add ("Rastrear na transportadora", null,
          (_, _) => System.Diagnostics.Process.Start (new System.Diagnostics.ProcessStartInfo (rastreio) { UseShellExecute = true }));
    var sel = PacotesSelecionados ();
    var qtd = sel.Count > 1 ? $" ({sel.Count})" : "";
    // Com várias: "Arquivar" se alguma ainda não está arquivada.
    var arquivar = sel.Any (x => !x.Arquivado);
    menu.Items.Add ((arquivar ? "Arquivar" : "Desarquivar") + qtd, null, (_, _) => Arquivar (sel, arquivar));
    menu.Items.Add ("Excluir" + qtd, null, (_, _) => Remover ());
    menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
    menu.Show (_lista, onde);
  }

  private void Arquivar (Pacote p, bool arquivar) => Arquivar (new List<Pacote> { p }, arquivar);

  private void Arquivar (List<Pacote> pacotes, bool arquivar)
  {
    foreach (var p in pacotes)
      p.Arquivado = arquivar;
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
    var nome = pacotes.Count == 1 ? $"\"{NomePacote (pacotes[0])}\"" : $"{pacotes.Count} compras";
    _status.Text = arquivar
        ? $"{nome} {(pacotes.Count == 1 ? "arquivado" : "arquivadas")} — marque \"Mostrar arquivados\" para ver."
        : pacotes.Count == 1 ? "Compra desarquivada." : $"{pacotes.Count} compras desarquivadas.";
  }

  private static string NomePacote (Pacote p) => string.IsNullOrWhiteSpace (p.Apelido) ? p.Codigo : p.Apelido;

  private List<Pacote> PacotesSelecionados () =>
      _lista.SelectedItems.Cast<ListViewItem> ().Select (i => i.Tag).OfType<Pacote> ().ToList ();

  private List<EncomendaPortaria> EncomendasSelecionadas () =>
      _portaria.SelectedItems.Cast<ListViewItem> ().Select (i => i.Tag).OfType<EncomendaPortaria> ().ToList ();

  /// <summary>Botão direito: se a linha já faz parte da seleção, o menu vale para todas; senão, só para ela.</summary>
  private static void SelecionarParaMenu (ListView lv, ListViewItem item)
  {
    if (!item.Selected)
    {
      lv.SelectedItems.Clear ();
      item.Selected = true;
    }
    item.Focused = true;
  }

  private DateTime? _ultimaAtualizacao;

  /// <summary>Rodapé da tela principal: quando foi a última atualização (volta a aparecer ao sair dos avisos/portaria).</summary>
  private void MostrarUltimaAtualizacao ()
  {
    if (_atualizando)
      _status.Text = "🔄  Atualizando…";
    else if (_ultimaAtualizacao is { } u)
      _status.Text = $"✔  Atualizado às {u:HH:mm} · Próxima atualização às {_proximaAtualizacao:HH:mm}";
  }

  private DateTime _proximaAtualizacao;

  /// <summary>Recomeça a contagem da atualização automática (e guarda quando será a próxima).</summary>
  private void ReiniciarTimer ()
  {
    _timer.Stop ();
    _timer.Start ();
    _proximaAtualizacao = DateTime.Now.AddMilliseconds (_timer.Interval);
  }

  private static bool Cancelado (Pacote p) =>
      p.Eventos.Count > 0 && p.Eventos[0].Descricao.StartsWith ("Cancelad", StringComparison.OrdinalIgnoreCase);

  /// <summary>Dias da compra até a entrega (ou até hoje, se ainda não chegou).</summary>
  private static string DiasPassados (Pacote p)
  {
    if (p.DataCompra is not { } compra || Cancelado (p))
      return "";
    var fim = p.Entregue && p.Eventos.Count > 0 ? p.Eventos[0].Quando.Date : DateTime.Today;
    var dias = (fim - compra.Date).Days;
    return dias <= 0 ? "hoje" : dias == 1 ? "1 dia" : $"{dias} dias";
  }

  private void MostrarHistorico ()
  {
    // Trocar o título e a lista não muda o tamanho de nada: sem recalcular o layout da janela inteira.
    _raiz?.SuspendLayout ();
    _historico.BeginUpdate ();
    _historico.Items.Clear ();
    _creditoCorreios.Visible = _lista.SelectedItems.Count > 0 && _lista.SelectedItems[0].Tag is Pacote { Transportadora: Correios.Transportadora };
    if (_lista.SelectedItems.Count > 0 && _lista.SelectedItems[0].Tag is Pacote p)
    {
      _tituloHistorico.Text = $"Histórico — {(string.IsNullOrWhiteSpace (p.Apelido) ? p.Codigo : p.Apelido)} ({p.Transportadora})";
      _botaoAoVivo.Visible = p.AoVivo && p.LinkEnvio is not null && !p.Finalizado;
      var itens = new ListViewItem[p.Eventos.Count];
      for (var i = 0; i < itens.Length; i++)
        itens[i] = new ListViewItem (new[] { p.Eventos[i].QuandoTexto, p.Eventos[i].Descricao })
        {
          BackColor = i % 2 == 0 ? Color.White : Theme.Zebra
        };
      _historico.Items.AddRange (itens);
    }
    else
    {
      _tituloHistorico.Text = "Histórico";
      _botaoAoVivo.Visible = false;
    }
    _historico.EndUpdate ();
    AjustarColunas ();
    _raiz?.ResumeLayout (false);
    // O título ficava com a largura de quando a janela estava escondida ("Hist…").
    if (_raiz is { } r)
      _tituloHistorico.Width = r.DisplayRectangle.Width - _tituloHistorico.Margin.Horizontal
                               - (_tituloHistorico.Parent is TableLayoutPanel t
                                   ? t.Controls.Cast<Control> ().Where (c => c != _tituloHistorico && c.Visible).Sum (c => c.Width + c.Margin.Horizontal)
                                   : 0);
  }



  private async Task AdicionarAsync (string? escolhida = null)
  {
    var codigo = _codigo.Text.Trim ().Replace (" ", "");
    if (Correios.EhCodigo (codigo.ToUpperInvariant ()))
      codigo = codigo.ToUpperInvariant ();
    if (codigo.Length == 0)
    {
      _codigo.Focus ();
      return;
    }
    var pacote = new Pacote { Codigo = codigo, Apelido = _apelido.Text.Trim () };
    if (Samsung.ChaveDoLink (codigo) is { } chave)
    {
      // Link "Acompanhe seu pedido" da loja Samsung: o código de verdade vem na primeira consulta.
      pacote.Transportadora = Samsung.Transportadora;
      pacote.Chave = chave;
      pacote.Codigo = "Samsung";
      pacote.Link = Samsung.LinkDaChave (chave);
    }
    else if (Correios.EhCodigo (codigo))
      pacote.Transportadora = Correios.Transportadora;
    else if (escolhida == AzulCargo.Transportadora)
    {
      pacote.Transportadora = AzulCargo.Transportadora;
      pacote.Link = AzulCargo.Pagina (codigo);
    }
    else if (escolhida is null && AzulCargo.PodeSer (codigo))
    {
      // Número só de dígitos: pode ser pedido levado pela Azul e também uma compra que já está na lista
      // (ex.: pedido Samsung entregue pela Azul) — pergunta qual.
      EscolherTransportadora (codigo, _pacotes.Where (p => p.Codigo == codigo && p.Transportadora != AzulCargo.Transportadora).ToList ());
      return;
    }
    else if (codigo.StartsWith ("http", StringComparison.OrdinalIgnoreCase))
    {
      _status.Text = "Ainda não reconheço esse link. Dá para colar código da Shopee ou dos Correios, número do pedido da Azul Cargo ou link da Samsung; as outras lojas entram pelos botões Conectar.";
      return;
    }
    if (_pacotes.Any (p => (p.Codigo == codigo && p.Transportadora == pacote.Transportadora) || (pacote.Chave is not null && p.Chave == pacote.Chave)))
    {
      _status.Text = "Essa encomenda já está na lista.";
      return;
    }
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

  /// <summary>Número que serve para mais de uma opção: pergunta qual (menu embaixo do Adicionar).</summary>
  private void EscolherTransportadora (string codigo, List<Pacote> naLista)
  {
    var menu = new MenuGrande ();
    menu.Items.Add (new ToolStripMenuItem ("Esse número é de qual opção?") { Enabled = false });
    var jaTemAzul = _pacotes.Any (p => p.Codigo == codigo && p.Transportadora == AzulCargo.Transportadora);
    menu.Items.Add (jaTemAzul ? $"{AzulCargo.Transportadora} — já está na lista" : $"Pedido levado pela {AzulCargo.Transportadora}", null,
        async (_, _) => await AdicionarAsync (AzulCargo.Transportadora));
    foreach (var p in naLista)
      menu.Items.Add ($"{p.Transportadora} — já está na lista (mostrar)", null, (_, _) => MostrarPacote (p));
    menu.Items.Add ("Código da Shopee", null, async (_, _) => await AdicionarAsync ("Shopee"));
    menu.Show (_adicionar, new Point (0, _adicionar.Height));
  }

  /// <summary>Seleciona a compra na lista (e rola até ela).</summary>
  private void MostrarPacote (Pacote p)
  {
    if (_vendoAvisos)
      MostrarAvisos (false);
    if (_vendoPortaria)
      MostrarPortaria (false);
    foreach (ListViewItem i in _lista.Items)
      i.Selected = i.Tag == p;
    if (_lista.Items.Cast<ListViewItem> ().FirstOrDefault (i => i.Tag == p) is { } item)
    {
      item.Focused = true;
      item.EnsureVisible ();
      _lista.Focus ();
    }
    else
      _status.Text = "Essa compra está arquivada ou fora do filtro.";
  }

  private void Remover ()
  {
    var selecionados = PacotesSelecionados ();
    if (selecionados.Count == 0)
      return;
    var nome = selecionados.Count == 1 ? $"\"{NomePacote (selecionados[0])}\"" : $"{selecionados.Count} compras";
    if (MessageBox.Show (this, $"Excluir {nome} da lista?", "Rastreio de Encomendas",
            MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
      return;
    foreach (var p in selecionados)
    {
      _pacotes.Remove (p);
      IgnorarDaConta (p);
    }
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
  }

  /// <summary>Compra excluída (aqui ou no celular): a leitura da conta da loja não traz de volta.</summary>
  private void IgnorarDaConta (Pacote p)
  {
    var (ignorados, codigos) = p switch
    {
      _ when p.DoMercadoLivre => (_config.MercadoLivreIgnorados, new[] { p.Codigo }),
      _ when DaContaShopee (p) => (_config.ShopeeIgnorados, new[] { p.Chave!, p.Codigo }),
      _ when p.Transportadora == Samsung.Transportadora && p.Pedido is { } ped => (_config.SamsungIgnorados, new[] { ped }),
      _ when p.DaUltrafarma => (_config.UltrafarmaIgnorados, new[] { p.Codigo }),
      _ when p.DoAmazon => (_config.AmazonIgnorados, new[] { p.Codigo }),
      _ when p.DoRastreae => (_config.RastreaeIgnorados, new[] { p.Codigo }),
      _ => (null, Array.Empty<string> ())
    };
    if (ignorados is null || codigos.All (ignorados.Contains))
      return;
    ignorados.AddRange (codigos.Where (c => !ignorados.Contains (c)));
    _config.Salvar ();
  }

  /// <summary>Uma rodada com a conta do app (se estiver conectada). Erros ficam no botão "Conta".</summary>
  private async Task SincronizarContaAsync ()
  {
    if (!_conta.Conectada || _sincronizando)
      return;
    _sincronizando = true;
    _botaoConta.Text = "☁  Sincronizando…";
    try
    {
      if (await _conta.SincronizarAsync (_pacotes, IgnorarDaConta, AjustesDaConta, AjusteDaConta) > 0)
      {
        Armazenamento.Salvar (_pacotes);
        PreencherLista ();
      }
    }
    catch (Sincronia.Recusa)
    {
      // a mensagem fica na conta (botão e janela da conta)
    }
    finally
    {
      _sincronizando = false;
      AtualizarBotaoConta ();
    }
  }

  /// <summary>Configurações que valem no PC e no celular.</summary>
  private Dictionary<string, string> AjustesDaConta () =>
    new () { ["intervalo"] = _config.IntervaloMinutos.ToString () };

  /// <summary>O outro aparelho mudou uma configuração compartilhada.</summary>
  private void AjusteDaConta (string nome, string valor)
  {
    if (nome != "intervalo" || !int.TryParse (valor, out var minutos))
      return;
    // A opção mais próxima das daqui (os dois apps têm as mesmas).
    var i = Array.IndexOf (Intervalos, Intervalos.MinBy (o => Math.Abs (o.Minutos - minutos)));
    if (_intervalo.SelectedIndex != i)
      _intervalo.SelectedIndex = i; // salva e refaz o relógio (SelectedIndexChanged)
  }

  private void AtualizarBotaoConta ()
  {
    _botaoConta.Text = !_conta.Conectada
        ? (_conta.Erro is null ? "☁  Conta" : "☁  Conta ⚠")
        : (_conta.Erro is null ? "☁  Sincronizado" : "☁  Sincronizado ⚠");
    Theme.StyleOutlineButton (_botaoConta);
  }

  /// <param name="manual">O usuário pediu (a conta da Shopee é lida com menos espera que nas automáticas).</param>
  private async Task AtualizarTudoAsync (bool manual = false)
  {
    if (_atualizando)
      return;
    if (_pacotes.Count == 0 && !MercadoLivre.JaConectou && !_config.RastreaeConectado && !_config.AmazonConectado && !_config.ShopeeConectado && !_config.UltrafarmaConectado && !_config.SamsungConectado)
    {
      _status.Text = "Cole um código de rastreio acima ou conecte uma loja (Shopee, Amazon, Ultrafarma, Mercado Livre, Rastreaê) para começar.";
      return;
    }
    _atualizando = true;
    _atualizar.Enabled = false;
    // Foto do histórico antes de atualizar: o que aparecer de novo vira aviso.
    var antes = _pacotes.ToDictionary (p => p, p => (Chaves: p.Eventos.Select (ChaveEvento).ToHashSet (),
        Ultimo: p.Eventos.Count > 0 ? p.Eventos.Max (e => e.Quando) : DateTime.MinValue));
    _status.Text = "🔄  Atualizando…";
    // Antes das lojas: o que o celular já leu chega aqui (e vira aviso como qualquer novidade).
    await SincronizarContaAsync ();
    // Todas as lojas ao mesmo tempo (cada uma espera a resposta do site dela; nenhuma depende da outra).
    var tarefas = new List<Task> ();
    if (_config.CproConectado)
      tarefas.Add (SincronizarPortariaAsync ());
    // Mesmo com a conta desconectada, as compras dela que já estão na lista seguem pelo rastreio público.
    tarefas.Add (ShopeeAsync (manual));
    if (_config.SamsungConectado)
      tarefas.Add (SamsungAsync ());
    // Pedido da conta Samsung ainda sem link de rastreio: o histórico vem da conta, não da consulta.
    // Com a conta conectada, os da Samsung são consultados depois dela (ela pode trazer pedido novo).
    tarefas.AddRange (_pacotes.Where (p => !p.DoMercadoLivre && !p.DoRastreae && !p.DoAmazon && !p.DaUltrafarma && !DaContaShopee (p) && !p.Arquivado
                                           && !(p.Transportadora == Samsung.Transportadora && (p.Chave is null || _config.SamsungConectado))).ToList ()
        .Select (ConsultarAsync));
    if (MercadoLivre.JaConectou)
      tarefas.Add (SincronizarMercadoLivreAsync ());
    tarefas.Add (RastreaeAsync ());
    if (_config.AmazonConectado)
      tarefas.Add (SincronizarAmazonAsync ());
    if (_config.UltrafarmaConectado)
      tarefas.Add (SincronizarUltrafarmaAsync ());
    await Task.WhenAll (tarefas);
    Armazenamento.Salvar (_pacotes);
    PreencherLista ();
    _ultimaAtualizacao = DateTime.Now;
    _atualizar.Enabled = true;
    _atualizando = false;
    MostrarUltimaAtualizacao ();

    // Cada novidade no histórico de cada compra vira um aviso (compras recém-importadas não).
    var novidades = new List<(Pacote P, Evento E)> ();
    foreach (var p in _pacotes)
      if (antes.TryGetValue (p, out var a) && p.Eventos.Count > 0)
      {
        // Só o que é mais novo que o último evento conhecido (histórico antigo que a loja passou a mostrar não conta).
        var novos = p.Eventos.Where (e => e.Quando >= a.Ultimo && !a.Chaves.Contains (ChaveEvento (e)))
            .OrderByDescending (e => e.Quando).ToList ();
        if (novos.Count > 0)
          novidades.Add ((p, novos[0]));
      }
    // "Somente entregas": das compras, só avisa quando a compra foi entregue.
    if (_config.AvisarSoEntregas)
      novidades = novidades.Where (n => n.P.Entregue).ToList ();
    if (novidades.Count > 5)
      Avisar ($"📦 {novidades.Count} encomendas com novidades",
          string.Join (Environment.NewLine, novidades.Select (n => $"{Nome (n.P)}: {n.E.Descricao}")),
          novidades.Select (n => RefPacote (n.P)));
    else
      foreach (var (pac, ev) in novidades)
        Avisar ((pac.Entregue ? "✅ " : "📦 ") + Nome (pac), ev.Descricao, new[] { RefPacote (pac) });
  }

  private static string RefPacote (Pacote p) => "pacote:" + p.Codigo;
  private static string RefPortaria (EncomendaPortaria e) => "portaria:" + e.Chave;

  /// <summary>Encomendas com aviso ainda não lido (só some ao abrir "Avisos").</summary>
  private HashSet<string> RefsNaoLidas () =>
      _avisosSalvos.Where (a => a.Quando > _config.AvisosVistosAte && a.Refs is not null)
          .SelectMany (a => a.Refs!).ToHashSet ();

  /// <summary>Ícone da bandeja, botão "Avisos" e cor das encomendas conforme os avisos não lidos.</summary>
  private void AtualizarDestaques ()
  {
    var naoLidos = _avisosSalvos.Count (a => a.Quando > _config.AvisosVistosAte);
    var icone = naoLidos > 0 ? _iconeAlerta : _iconeNormal;
    if (icone is not null && _bandeja.Icon != icone)
      _bandeja.Icon = icone;
    AtualizarBotaoAvisos ();
    PreencherLista ();
    if (_vendoPortaria)
      PreencherPortaria ();
  }

  private static string ChaveEvento (Evento e) => e.Quando.ToString ("yyyyMMddHHmm") + "|" + e.Descricao.Trim ();

  /// <summary>Mostra um aviso perto do relógio (em fila, se já houver outro na vez).</summary>
  private void Avisar (string titulo, string texto, IEnumerable<string>? refs = null)
  {
    // O Windows corta textos longos.
    if (texto.Length > 250)
      texto = texto[..247] + "…";
    _avisos.Enqueue ((titulo, texto));
    _avisosSalvos.Add (new AvisoSalvo (DateTime.Now, titulo, texto, refs?.ToList ()));
    if (_config.TelegramAtivo && _config.TelegramChat != 0 && _config.TelegramToken.Length > 0)
      Telegram.Enfileirar (_config.TelegramToken, _config.TelegramChat, titulo + Environment.NewLine + texto);
    if (Email.Ligado (_config))
      Email.Enfileirar (_config, titulo, texto);
    Avisos.Salvar (_avisosSalvos);
    if (_vendoAvisos)
    {
      _config.AvisosVistosAte = DateTime.Now;
      _config.Salvar ();
      PreencherAvisos ();
    }
    AtualizarDestaques ();
    if (!_proximoAviso.Enabled)
    {
      MostrarProximoAviso ();
      _proximoAviso.Start ();
    }
  }

  private void MostrarProximoAviso ()
  {
    if (!_avisos.TryDequeue (out var aviso))
    {
      _proximoAviso.Stop ();
      return;
    }
    _bandeja.ShowBalloonTip (6000, aviso.Titulo, aviso.Texto, ToolTipIcon.Info);
  }

  private static string Nome (Pacote p) => string.IsNullOrWhiteSpace (p.Apelido) ? p.Codigo : p.Apelido;

  /// <summary>Traz as compras em andamento do Mercado Livre para a lista e anota mudanças de status.</summary>
  private async Task SincronizarMercadoLivreAsync ()
  {
    List<CompraMl>? compras;
    string? erro = null;
    try
    {
      compras = await MercadoLivre.LerComprasAsync (Handle);
      if (compras is null)
        erro = "Login do Mercado Livre expirou — clique em Conectar Mercado Livre.";
      _mlConectado = compras is not null;
      AtualizarBotaoMl ();
    }
    catch (Exception ex)
    {
      compras = null;
      erro = ex is HttpRequestException ? "Sem conexão com o Mercado Livre — tento de novo depois." : ex.Message;
    }

    var doMl = _pacotes.Where (p => p.DoMercadoLivre).ToList ();
    if (compras is null)
    {
      foreach (var p in doMl.Where (p => !p.Finalizado))
        p.Erro = erro;
      return;
    }

    var agora = DateTime.Now;
    foreach (var c in compras)
    {
      var codigo = "ML " + c.Id;
      if (_config.MercadoLivreIgnorados.Contains (codigo))
        continue;
      var p = doMl.FirstOrDefault (x => x.Codigo == codigo);
      if (p is null)
      {
        p = new Pacote { Codigo = codigo, Apelido = c.Titulo, Transportadora = MercadoLivre.Transportadora };
        _pacotes.Insert (0, p);
        doMl.Add (p);
      }
      var texto = string.Join (" — ", new[] { c.Status, c.Previsao }.Where (t => t.Length > 0));
      if (texto.Length > 0 && !p.Eventos.Any (e => e.Descricao == texto))
        p.Eventos.Insert (0, new Evento (agora, texto));
      p.Link = c.Link ?? p.Link;
      p.Previsao = c.Previsao;
      (p.PrevisaoInicio, p.PrevisaoFim) = MercadoLivre.LerPrevisao (c.Previsao, agora);
      p.Finalizado = false;
      p.Erro = null;
      p.ConsultadoEm = agora;
    }

    var statusMl = compras.ToDictionary (c => "ML " + c.Id, c => c.Status);

    // Data da compra: lida uma vez na página do pedido.
    foreach (var p in doMl.Where (p => p.DataCompra is null && p.Link is not null && !p.Finalizado))
    {
      try
      {
        p.DataCompra = MercadoLivre.LerDataCompra (await MercadoLivre.TextoDaPaginaAsync (Handle, p.Link!));
      }
      catch
      {
        // tenta de novo na próxima atualização
      }
    }

    // Etapas com data e hora reais (página do envio); se a página não trouxer, fica o status lido da lista.
    foreach (var p in doMl.Where (p => p.Link is not null && !p.Finalizado && statusMl.ContainsKey (p.Codigo)))
    {
      try
      {
        var envio = await MercadoLivre.EtapasAsync (Handle, p.Link!);
        if (envio.Etapas.Count > 0)
          p.Eventos = JuntarEtapasMl (envio.Etapas, p.Eventos);
        p.LinkEnvio = envio.Link ?? p.LinkEnvio;
        // Saiu para entrega: o Mercado Livre mostra o entregador no mapa → botão "VER AO VIVO" e um aviso.
        if (envio.AoVivo && !p.AoVivo && p.LinkEnvio is not null)
          Avisar ("🚚 Entregador a caminho — " + Nome (p), "Clique na compra e em \"VER AO VIVO\" para ver no mapa.", new[] { RefPacote (p) });
        p.AoVivo = envio.AoVivo && p.LinkEnvio is not null;
      }
      catch
      {
        // fica o status da lista; tenta de novo na próxima atualização
      }
    }

    // Compras que saíram da lista "em andamento" foram concluídas (entregues, canceladas ou devolvidas).
    var ativos = compras.Select (c => "ML " + c.Id).ToHashSet ();
    foreach (var p in doMl.Where (p => !p.Finalizado && !ativos.Contains (p.Codigo)))
    {
      p.Finalizado = true;
      p.AoVivo = false;
      p.Erro = null;
      p.Eventos.Insert (0, new Evento (agora, "Entregue / concluída no Mercado Livre"));
    }
  }

  /// <summary>
  ///     Etapas da página do envio + status da lista que ela não mostra (ex.: "Reagendado"), cada um uma vez só e na hora
  ///     em que apareceu (sumir e voltar com hora nova gerava aviso repetido). Status que só repete uma etapa
  ///     ("A caminho — Chegará…") não fica.
  /// </summary>
  internal static List<Evento> JuntarEtapasMl (List<Evento> etapas, List<Evento> historico)
  {
    var nomes = etapas.Select (e => e.Descricao).ToHashSet ();
    var marcos = etapas.Select (e => e.Descricao.Split (" — ")[0]).ToHashSet (StringComparer.OrdinalIgnoreCase);
    var outros = historico.Where (e => !nomes.Contains (e.Descricao) && !marcos.Contains (e.Descricao.Split (" — ")[0]))
        .GroupBy (e => e.Descricao).Select (g => g.MinBy (e => e.Quando)!);
    return etapas.Concat (outros).OrderByDescending (e => e.Quando).ToList ();
  }

  // ---------------------------------------------------------------- portaria (CPRO)

  private async Task ClicarPortariaAsync ()
  {
    if (!_config.CproConectado)
    {
      bool conectou;
      using (var f = new ConexaoForm (Icon, "CPRO (portaria)", Cpro.Pagina, Cpro.NoRelatorio) { ManterSessao = true })
      {
        f.ShowDialog (this);
        conectou = f.Conectado;
      }
      if (!conectou)
        return;
      _config.CproConectado = true;
      _config.Salvar ();
      AtualizarBotaoPortaria ();
      MostrarPortaria (true);
      // No meio de uma atualização: espera ela acabar e lê a portaria logo em seguida.
      while (_atualizando)
        await Task.Delay (500);
      {
        _status.Text = "Lendo a portaria…";
        await SincronizarPortariaAsync ();
        PreencherLista ();
        _status.Text = $"Portaria lida às {DateTime.Now:HH:mm}.";
      }
      return;
    }
    MostrarPortaria (!_vendoPortaria);
  }

  /// <summary>Troca a área da lista entre "Minhas encomendas" e a portaria do condomínio.</summary>
  private void MostrarPortaria (bool portaria)
  {
    if (_vendoAvisos)
      FecharAvisos ();
    _vendoPortaria = portaria;
    if (portaria)
    {
      PreencherPortaria ();
      PosicionarPortaria ();
    }
    _portaria.Visible = portaria;
    _titulo.Text = portaria ? "📬  Portaria do condomínio" : "📦  Minhas encomendas";
    if (!portaria)
      MostrarUltimaAtualizacao ();
    AtualizarBotaoPortaria ();
    (portaria ? (Control)_portaria : _lista).Focus ();
  }

  // ---------------------------------------------------------------- histórico de avisos

  private void MostrarAvisos (bool mostrar)
  {
    if (!mostrar)
    {
      FecharAvisos ();
      _titulo.Text = _vendoPortaria ? "📬  Portaria do condomínio" : "📦  Minhas encomendas";
      if (!_vendoPortaria)
        MostrarUltimaAtualizacao ();
      (_vendoPortaria ? (Control)_portaria : _lista).Focus ();
      return;
    }
    _vendoAvisos = true;
    _rotuloAvisarDe.Visible = _avisarDe.Visible = true;
    PreencherAvisos ();
    PosicionarPortaria ();
    _avisosLista.Visible = true;
    _avisosLista.BringToFront ();
    _titulo.Text = "🔔  Histórico de avisos";
    // Abriu o histórico: tudo que estava nele conta como visto.
    _config.AvisosVistosAte = DateTime.Now;
    _config.Salvar ();
    AtualizarDestaques ();
    AtualizarBotaoPortaria ();
    _avisosLista.Focus ();
  }

  private void FecharAvisos ()
  {
    _vendoAvisos = false;
    _avisosLista.Visible = false;
    _rotuloAvisarDe.Visible = _avisarDe.Visible = false;
    AtualizarBotaoAvisos ();
    AtualizarBotaoPortaria ();
  }

  private void AtualizarBotaoTelegram ()
  {
    var ligado = _config.TelegramAtivo && _config.TelegramChat != 0;
    _botaoTelegram.Text = ligado ? "✈  Telegram ✔" : "✈  Telegram";
    Theme.StyleOutlineButton (_botaoTelegram);
  }

  private void AtualizarBotaoLembretes ()
  {
    var n = _config.LembretesRetirada.Count;
    _botaoLembretes.Text = n > 0 ? $"⏰  Horários de retirada ({n})" : "⏰  Horários de retirada";
    Theme.StyleOutlineButton (_botaoLembretes);
  }

  /// <summary>
  ///     A cada 20 s: algum horário de retirada passou desde a última conferência? (Pega também o que
  ///     passou com o PC dormindo, se foi há pouco.)
  /// </summary>
  private void ConferirLembretes ()
  {
    var agora = DateTime.Now;
    var desde = _ultimaChecagemLembretes;
    _ultimaChecagemLembretes = agora;
    if (agora - desde > TimeSpan.FromMinutes (30))
      desde = agora - TimeSpan.FromMinutes (30);
    if (!_config.CproConectado)
      return;
    var tipo = (int)agora.DayOfWeek;
    var hora = _config.LembretesRetirada
        .Where (l => l.Dias.Contains (tipo) && TimeSpan.TryParse (l.Hora, out _))
        .Select (l => agora.Date + TimeSpan.Parse (l.Hora))
        .Where (h => h > desde && h <= agora)
        .OrderBy (h => h)
        .Cast<DateTime?> ()
        .FirstOrDefault ();
    if (hora is null)
      return;
    var esperando = _encomendasPortaria.Where (e => !e.Retirado && !ArquivadaNaPortaria (e)).ToList ();
    if (esperando.Count == 0 && _config.LembrarSoComEncomenda)
      return;
    Avisar ("⏰ Hora de retirar na portaria",
        esperando.Count switch
        {
          0 => $"A portaria está entregando agora ({hora:HH:mm}).",
          1 => "Para retirar: " + esperando[0].Descricao,
          _ => $"{esperando.Count} encomendas para retirar: " + string.Join (" · ", esperando.Select (e => e.Descricao))
        });
  }

  private void AtualizarBotaoEmail ()
  {
    _botaoEmail.Text = Email.Ligado (_config) ? "✉  E-mail ✔" : "✉  E-mail";
    Theme.StyleOutlineButton (_botaoEmail);
  }

  private void AtualizarBotaoAvisos ()
  {
    if (_vendoAvisos)
    {
      // A portaria já tem o botão dela ao lado: este leva sempre para as encomendas.
      _botaoAvisos.Text = "📦  Minhas encomendas";
      Theme.StylePrimaryButton (_botaoAvisos);
      return;
    }
    var novos = _avisosSalvos.Count (a => a.Quando > _config.AvisosVistosAte);
    _botaoAvisos.Text = novos > 0 ? $"🔔  Avisos — {novos} novo{(novos == 1 ? "" : "s")}" : "🔔  Avisos";
    Theme.StylePrimaryButton (_botaoAvisos); // mesmo padrão da Portaria
  }

  private static string[] CelulasAviso (AvisoSalvo a) =>
      new[] { a.Quando.ToString ("dd/MM/yyyy HH:mm"), a.Titulo, a.Texto.Replace (Environment.NewLine, " · ") };

  private List<AvisoSalvo> AvisosVisiveis (int ignorarFiltroDaColuna = -1)
  {
    IEnumerable<AvisoSalvo> q = _avisosSalvos;
    foreach (var (col, valor) in _filtrosAvisos)
      if (col != ignorarFiltroDaColuna)
        q = q.Where (a => CelulasAviso (a)[col] == valor);
    if (_ordemAvisos < 0)
      return q.OrderByDescending (a => a.Quando).ToList ();
    IComparable Chave (AvisoSalvo a) => _ordemAvisos == 0 ? a.Quando : CelulasAviso (a)[_ordemAvisos];
    return (_ordemAvisosCrescente ? q.OrderBy (Chave) : q.OrderByDescending (Chave)).ToList ();
  }

  private void PreencherAvisos ()
  {
    _avisosLista.BeginUpdate ();
    _avisosLista.Items.Clear ();
    foreach (var a in AvisosVisiveis ())
      _avisosLista.Items.Add (new ListViewItem (CelulasAviso (a))
      {
        Tag = a,
        BackColor = _avisosLista.Items.Count % 2 == 0 ? Color.White : Theme.Zebra,
        ForeColor = a.Titulo.StartsWith ("✅") ? Theme.Delivered : Theme.Primary
      });
    _avisosLista.EndUpdate ();
    if (_avisosLista.Items.Count > 0)
      _avisosLista.Items[0].Focused = true;
    AjustarColunas ();
    _botaoLimparAvisos.Enabled = _avisosSalvos.Count > 0;
    _status.Text = _avisosSalvos.Count == 0 ? "Nenhum aviso ainda — eles aparecem aqui assim que chegarem."
        : _filtrosAvisos.Count > 0 ? $"Filtro ativo — {_avisosLista.Items.Count} de {_avisosSalvos.Count} avisos."
        : $"{_avisosSalvos.Count} aviso{(_avisosSalvos.Count == 1 ? "" : "s")} guardado{(_avisosSalvos.Count == 1 ? "" : "s")}.";
  }

  private void ExcluirAvisos (bool todos = false)
  {
    var alvo = todos ? _avisosSalvos.ToList ()
        : _avisosLista.SelectedItems.Cast<ListViewItem> ().Select (i => i.Tag).OfType<AvisoSalvo> ().ToList ();
    if (alvo.Count == 0)
      return;
    var texto = todos ? $"Excluir todos os {alvo.Count} avisos do histórico?"
        : alvo.Count == 1 ? $"Excluir o aviso \"{alvo[0].Titulo}\" do histórico?" : $"Excluir {alvo.Count} avisos do histórico?";
    if (MessageBox.Show (this, texto, "Rastreio de Encomendas", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
      return;
    foreach (var a in alvo)
      _avisosSalvos.Remove (a);
    Avisos.Salvar (_avisosSalvos);
    PreencherAvisos ();
    AtualizarDestaques ();
  }

  /// <summary>Botão direito no título de uma coluna dos avisos: ordenar ou filtrar.</summary>
  private void MostrarMenuFiltroAvisos (int coluna)
  {
    void Ordenar (bool crescente)
    {
      _ordemAvisos = coluna;
      _ordemAvisosCrescente = crescente;
      PreencherAvisos ();
      _avisosLista.Invalidate ();
    }
    void Filtrar (string? valor)
    {
      if (valor is null)
        _filtrosAvisos.Remove (coluna);
      else
        _filtrosAvisos[coluna] = valor;
      PreencherAvisos ();
      _avisosLista.Invalidate ();
    }
    var menu = new MenuGrande { ShowCheckMargin = true, ShowImageMargin = false };
    menu.Items.Add (new ToolStripMenuItem ("Ordenar crescente", null, (_, _) => Ordenar (true))
      { Checked = _ordemAvisos == coluna && _ordemAvisosCrescente });
    menu.Items.Add (new ToolStripMenuItem ("Ordenar decrescente", null, (_, _) => Ordenar (false))
      { Checked = _ordemAvisos == coluna && !_ordemAvisosCrescente });
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add (new ToolStripMenuItem ("Mostrar todos", null, (_, _) => Filtrar (null))
      { Checked = !_filtrosAvisos.ContainsKey (coluna) });
    var valores = AvisosVisiveis (coluna).Select (a => CelulasAviso (a)[coluna])
        .Where (v => v.Length > 0).Distinct ().OrderBy (v => v).ToList ();
    foreach (var v in valores.Take (40))
    {
      var valor = v;
      menu.Items.Add (new ToolStripMenuItem (valor.Length > 70 ? valor[..70] + "…" : valor, null, (_, _) => Filtrar (valor))
        { Checked = _filtrosAvisos.TryGetValue (coluna, out var f) && f == valor });
    }
    if (_filtrosAvisos.Count > 0)
    {
      menu.Items.Add (new ToolStripSeparator ());
      menu.Items.Add ("Limpar todos os filtros", null, (_, _) => { _filtrosAvisos.Clear (); PreencherAvisos (); _avisosLista.Invalidate (); });
    }
    OpcoesAlinhamento (menu, _avisosLista, coluna);
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Voltar colunas ao tamanho e ordem originais", null, (_, _) => ColunasPadrao (_avisosLista));
    menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
    menu.Show (Cursor.Position);
  }

  /// <summary>A lista da portaria cobre exatamente a lista de encomendas + o histórico.</summary>
  private void PosicionarPortaria ()
  {
    if (_lista.Parent is null)
      return;
    var topo = RectangleToClient (_lista.RectangleToScreen (_lista.ClientRectangle));
    var fim = RectangleToClient (_historico.RectangleToScreen (_historico.ClientRectangle));
    // inclui as bordas das listas
    var b = Rectangle.FromLTRB (_lista.Left + (topo.Left - _lista.Left - (_lista.Width - _lista.ClientSize.Width) / 2),
        topo.Top - (_lista.Height - _lista.ClientSize.Height) / 2,
        topo.Right + (_lista.Width - _lista.ClientSize.Width) / 2,
        fim.Bottom + (_historico.Height - _historico.ClientSize.Height) / 2);
    if (_portaria.Bounds != b)
      _portaria.Bounds = b;
    if (_avisosLista.Bounds != b)
      _avisosLista.Bounds = b;
  }

  private void AtualizarBotaoPortaria ()
  {
    // Botões extras do topo: os dos avisos na tela de avisos, o dos horários na tela da portaria.
    var naPortaria = _vendoPortaria && !_vendoAvisos;
    _botaoLimparAvisos.Visible = _botaoTelegram.Visible = _botaoEmail.Visible = _vendoAvisos;
    _botaoLembretes.Visible = naPortaria;
    _acoesAvisos.Visible = _vendoAvisos || naPortaria;
    var aRetirar = _encomendasPortaria.Count (e => !e.Retirado && !ArquivadaNaPortaria (e));
    if (!_config.CproConectado)
    {
      _botaoPortaria.Text = "📬  Conectar portaria (CPRO)";
      Theme.StyleOutlineButton (_botaoPortaria);
    }
    else if (_vendoPortaria && !_vendoAvisos)
    {
      _botaoPortaria.Text = "📦  Minhas encomendas";
      Theme.StyleOutlineButton (_botaoPortaria);
    }
    else
    {
      _botaoPortaria.Text = aRetirar > 0 ? $"📬  Portaria — {aRetirar} para retirar" : "📬  Portaria";
      if (aRetirar > 0)
        Theme.StylePrimaryButton (_botaoPortaria);
      else
        Theme.StyleOutlineButton (_botaoPortaria);
    }
  }

  private static string[] CelulasPortaria (EncomendaPortaria e, bool arquivada) => new[]
  {
    e.Recebido.ToString ("dd/MM HH:mm"),
    e.Descricao,
    e.Destinatario ?? "",
    arquivada ? "📁 " + (e.Retirado ? "Sim" : "Retirar") : e.Retirado ? "✅ Sim" : "📬 Retirar",
    e.Baixa?.ToString ("dd/MM HH:mm") ?? "",
    e.RetiradoPor ?? ""
  };

  private bool ArquivadaNaPortaria (EncomendaPortaria e) => _config.PortariaArquivados.Contains (e.Chave);

  /// <summary>Encomendas da portaria visíveis (arquivadas ou não, filtros), na ordem escolhida.</summary>
  private List<EncomendaPortaria> PortariaVisiveis (int ignorarFiltroDaColuna = -1)
  {
    IEnumerable<EncomendaPortaria> q = _encomendasPortaria.Where (e => ArquivadaNaPortaria (e) == _mostrarArquivados.Checked);
    foreach (var (col, valor) in _filtrosPortaria)
      if (col != ignorarFiltroDaColuna)
        q = q.Where (e => CelulasPortaria (e, ArquivadaNaPortaria (e))[col] == valor);
    if (_ordemPortaria < 0)
      // Padrão: primeiro o que está para retirar; depois o mais recente.
      return q.OrderBy (e => e.Retirado).ThenByDescending (e => e.Recebido).ToList ();
    IComparable Chave (EncomendaPortaria e) => _ordemPortaria switch
    {
      0 => e.Recebido,
      4 => e.Baixa ?? DateTime.MinValue,
      _ => CelulasPortaria (e, ArquivadaNaPortaria (e))[_ordemPortaria]
    };
    return (_ordemPortariaCrescente ? q.OrderBy (Chave) : q.OrderByDescending (Chave)).ToList ();
  }

  private void PreencherPortaria ()
  {
    var selecionada = _portaria.SelectedItems.Count > 0 ? (_portaria.SelectedItems[0].Tag as EncomendaPortaria)?.Chave : null;
    var novidades = RefsNaoLidas ();
    _portaria.BeginUpdate ();
    _portaria.Items.Clear ();
    foreach (var e in PortariaVisiveis ())
    {
      var arquivada = ArquivadaNaPortaria (e);
      _portaria.Items.Add (new ListViewItem (CelulasPortaria (e, arquivada))
      {
        Tag = e,
        BackColor = novidades.Contains (RefPortaria (e)) ? Theme.Novidade
            : _portaria.Items.Count % 2 == 0 ? Color.White : Theme.Zebra,
        ForeColor = arquivada ? Theme.Muted : e.Retirado ? Theme.Delivered : Theme.Primary
      });
    }
    _portaria.EndUpdate ();
    if (_portaria.Items.Cast<ListViewItem> ().FirstOrDefault (i => ((EncomendaPortaria)i.Tag!).Chave == selecionada) is { } alvo)
    {
      alvo.Selected = true;
      alvo.Focused = true;
    }
    AjustarColunas ();
  }

  /// <summary>Botão direito no título de uma coluna da portaria: ordenar ou filtrar.</summary>
  private void MostrarMenuFiltroPortaria (int coluna)
  {
    void Ordenar (bool crescente)
    {
      _ordemPortaria = coluna;
      _ordemPortariaCrescente = crescente;
      PreencherPortaria ();
      _portaria.Invalidate ();
    }
    void Filtrar (string? valor)
    {
      if (valor is null)
        _filtrosPortaria.Remove (coluna);
      else
        _filtrosPortaria[coluna] = valor;
      PreencherPortaria ();
      _portaria.Invalidate ();
      _status.Text = _filtrosPortaria.Count == 0 ? "Mostrando todas as encomendas da portaria."
          : $"Filtro ativo — {_portaria.Items.Count} de {_encomendasPortaria.Count} encomendas.";
    }
    var menu = new MenuGrande { ShowCheckMargin = true, ShowImageMargin = false };
    menu.Items.Add (new ToolStripMenuItem ("Ordenar crescente", null, (_, _) => Ordenar (true))
      { Checked = _ordemPortaria == coluna && _ordemPortariaCrescente });
    menu.Items.Add (new ToolStripMenuItem ("Ordenar decrescente", null, (_, _) => Ordenar (false))
      { Checked = _ordemPortaria == coluna && !_ordemPortariaCrescente });
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add (new ToolStripMenuItem ("Mostrar todos", null, (_, _) => Filtrar (null))
      { Checked = !_filtrosPortaria.ContainsKey (coluna) });
    var valores = PortariaVisiveis (coluna).Select (e => CelulasPortaria (e, ArquivadaNaPortaria (e))[coluna])
        .Where (v => v.Length > 0).Distinct ().OrderBy (v => v).ToList ();
    foreach (var v in valores.Take (40))
    {
      var valor = v;
      menu.Items.Add (new ToolStripMenuItem (valor.Length > 70 ? valor[..70] + "…" : valor, null, (_, _) => Filtrar (valor))
        { Checked = _filtrosPortaria.TryGetValue (coluna, out var f) && f == valor });
    }
    if (_filtrosPortaria.Count > 0)
    {
      menu.Items.Add (new ToolStripSeparator ());
      menu.Items.Add ("Limpar todos os filtros", null, (_, _) => { _filtrosPortaria.Clear (); PreencherPortaria (); _portaria.Invalidate (); });
    }
    OpcoesAlinhamento (menu, _portaria, coluna);
    menu.Items.Add (new ToolStripSeparator ());
    menu.Items.Add ("Voltar colunas ao tamanho e ordem originais", null, (_, _) => ColunasPadrao (_portaria));
    menu.Closed += (_, _) => BeginInvoke (menu.Dispose);
    menu.Show (Cursor.Position);
  }

  private void ArquivarNaPortaria (List<EncomendaPortaria> encomendas, bool arquivar)
  {
    foreach (var e in encomendas)
      if (!arquivar)
        _config.PortariaArquivados.Remove (e.Chave);
      else if (!_config.PortariaArquivados.Contains (e.Chave))
        _config.PortariaArquivados.Add (e.Chave);
    _config.Salvar ();
    AtualizarBotaoPortaria ();
    PreencherPortaria ();
    PreencherLista ();
    var qtd = encomendas.Count == 1 ? "Encomenda" : $"{encomendas.Count} encomendas";
    var fim = encomendas.Count == 1 ? "" : "s";
    _status.Text = arquivar ? $"{qtd} arquivada{fim} — marque \"Mostrar arquivados\" para ver." : $"{qtd} desarquivada{fim}.";
  }

  private void ExcluirDaPortaria ()
  {
    var sel = EncomendasSelecionadas ();
    if (sel.Count == 0)
      return;
    var nome = sel.Count == 1 ? $"\"{sel[0].Descricao}\"" : $"{sel.Count} encomendas";
    if (MessageBox.Show (this, $"Excluir {nome} da lista da portaria?\n\nIsso só tira do app; no CPRO continua igual.",
            "Rastreio de Encomendas", MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
      return;
    foreach (var e in sel)
    {
      if (!_config.PortariaExcluidos.Contains (e.Chave))
        _config.PortariaExcluidos.Add (e.Chave);
      _config.PortariaArquivados.Remove (e.Chave);
      _encomendasPortaria.Remove (e);
    }
    _config.Salvar ();
    Cpro.Salvar (_encomendasPortaria);
    AtualizarBotaoPortaria ();
    PreencherPortaria ();
    PreencherLista ();
  }

  /// <summary>Lê o relatório da portaria, marca os pacotes que chegaram e avisa das encomendas novas.</summary>
  private async Task SincronizarPortariaAsync ()
  {
    List<EncomendaPortaria>? lidas;
    try
    {
      lidas = await Cpro.LerAsync (Handle);
    }
    catch (Exception ex)
    {
      _status.Text = ex is HttpRequestException ? "Sem resposta do CPRO — tento de novo depois." : ex.Message;
      return;
    }
    if (lidas is null)
    {
      _config.CproConectado = false;
      _config.Salvar ();
      AtualizarBotaoPortaria ();
      _status.Text = "Login do CPRO expirou — clique em Conectar portaria.";
      return;
    }
    // Excluídas pelo usuário não voltam.
    lidas = lidas.Where (e => !_config.PortariaExcluidos.Contains (e.Chave)).ToList ();
    // Estava esperando na portaria e agora consta como retirada: avisa.
    var esperando = _encomendasPortaria.Where (e => !e.Retirado).Select (e => e.Chave).ToHashSet ();
    foreach (var r in lidas.Where (e => e.Retirado && esperando.Contains (e.Chave) && !_config.AvisarSoEntregas))
      Avisar ("✅ Encomenda retirada da portaria",
          r.Descricao + (string.IsNullOrWhiteSpace (r.RetiradoPor) ? "" : $" — retirada por {r.RetiradoPor}"),
          new[] { RefPortaria (r) });
    _encomendasPortaria = lidas;
    Cpro.Salvar (lidas);

    var novas = lidas.Where (e => !e.Retirado && !_config.PortariaAvisados.Contains (e.Chave)).ToList ();
    if (novas.Count > 0)
    {
      _config.PortariaAvisados.AddRange (novas.Select (e => e.Chave));
      // Guarda só as mais recentes.
      if (_config.PortariaAvisados.Count > 200)
        _config.PortariaAvisados.RemoveRange (0, _config.PortariaAvisados.Count - 200);
      _config.Salvar ();
      Avisar ("📬 Chegou encomenda na portaria",
          novas.Count == 1 ? novas[0].Descricao : $"{novas.Count} encomendas para retirar: " + string.Join (" · ", novas.Select (e => e.Descricao)),
          novas.Select (RefPortaria));
    }
    AtualizarBotaoPortaria ();
    if (_vendoPortaria)
      PreencherPortaria ();
  }


  /// <summary>
  ///     O andamento das compras da Shopee vem do rastreio público (SPX), sem entrar na conta; a conta só é aberta
  ///     de vez em quando, para achar compra nova.
  /// </summary>
  private async Task ShopeeAsync (bool manual)
  {
    var rastreadas = await RastrearShopeeAsync (new HashSet<string> ());
    if (!_config.ShopeeConectado
        || !ShopeeConta.HoraDeLer (_config.ShopeeLidaEm, DateTime.Now, manual, _config.ShopeeVerificar))
      return;
    await SincronizarShopeeAsync (rastreadas);
    _config.ShopeeLidaEm = DateTime.Now;
    _config.Salvar ();
    // Compra que acabou de chegar: já fica com o histórico da SPX, o mesmo das próximas atualizações.
    await RastrearShopeeAsync (rastreadas);
  }

  /// <summary>Consulta na SPX as compras da conta em andamento, menos as de <paramref name="menos" />; devolve as que deram certo.</summary>
  private async Task<HashSet<string>> RastrearShopeeAsync (HashSet<string> menos)
  {
    var certas = new HashSet<string> ();
    await Task.WhenAll (_pacotes.Where (p => DaContaShopee (p) && !p.Arquivado && !p.Entregue && !menos.Contains (p.Chave!)).ToList ()
        .Select (async p =>
        {
          try
          {
            p.Eventos = await Shopee.ConsultarAsync (p.Codigo);
            if (p.Entregue)
              p.Finalizado = true;
            p.Erro = null;
            p.ConsultadoEm = DateTime.Now;
            certas.Add (p.Chave!);
          }
          catch
          {
            // entregue por outra transportadora ou a SPX fora do ar: fica com o que a conta mostra
          }
        }));
    return certas;
  }

  /// <summary>Traz as compras da conta da Shopee com código de rastreio (menos as já acompanhadas pela SPX).</summary>
  private async Task SincronizarShopeeAsync (HashSet<string> rastreadas)
  {
    var daConta = _pacotes.Where (DaContaShopee).ToList ();
    List<CompraShopee>? compras;
    try
    {
      compras = await ShopeeConta.LerComprasAsync (Handle, pedido =>
          _config.ShopeeIgnorados.Contains (ShopeeConta.Chave (pedido))
          || rastreadas.Contains (ShopeeConta.Chave (pedido))
          || daConta.Any (p => p.Chave == ShopeeConta.Chave (pedido) && p.Finalizado));
      _config.ShopeeQuedas = 0;
    }
    catch (ShopeeConta.PediuLoginException) when (_config.ShopeeQuedas >= 1)
    {
      compras = null; // segunda vez seguida: o login caiu mesmo
    }
    catch (Exception ex)
    {
      if (ex is ShopeeConta.PediuLoginException)
        _config.ShopeeQuedas++; // uma vez pode ser passageiro: confere na próxima leitura
      if (ex is ShopeeConta.VerificacaoException)
      {
        // Um aviso só: fica marcado nas Conexões, sem tentar de novo, até a pessoa resolver.
        _config.ShopeeVerificar = true;
        AtualizarBotaoShopee ();
        Avisar ("🛡️ A Shopee pediu uma verificação", "Abra Conexões → Marketplaces → Verificar Shopee. Até lá o app não acha compras novas de lá.");
      }
      var erro = ex is HttpRequestException ? "Sem resposta da Shopee — tento de novo depois." : ex.Message;
      foreach (var p in daConta.Where (p => !p.Finalizado && !rastreadas.Contains (p.Chave!)))
        p.Erro = erro;
      return;
    }
    if (compras is null)
    {
      _config.ShopeeConectado = false;
      _config.ShopeeVerificar = false;
      _config.Salvar ();
      AtualizarBotaoShopee ();
      foreach (var p in daConta.Where (p => !p.Finalizado && !rastreadas.Contains (p.Chave!)))
        p.Erro = "Login da Shopee expirou — clique em Conectar Shopee.";
      return;
    }
    var agora = DateTime.Now;
    foreach (var c in compras)
    {
      var chave = ShopeeConta.Chave (c.Pedido);
      var p = daConta.FirstOrDefault (x => x.Chave == chave);
      if (p is null)
      {
        // Já está na lista (colado à mão) ou excluído: não duplica.
        if (_config.ShopeeIgnorados.Contains (c.Codigo)
            || _pacotes.Any (x => string.Equals (x.Codigo, c.Codigo, StringComparison.OrdinalIgnoreCase)))
          continue;
        // Compra nova: só as do último mês.
        if (c.DataCompra is { } compra && compra < DateTime.Today.AddDays (-30))
          continue;
        p = new Pacote { Codigo = c.Codigo, Chave = chave, Apelido = c.Titulo ?? "", Transportadora = "Shopee" };
        _pacotes.Add (p);
      }
      p.Codigo = c.Codigo;
      p.Link = "https://shopee.com.br/user/purchase/order/" + c.Pedido;
      p.DataCompra = c.DataCompra ?? p.DataCompra;
      if (c.Eventos.Count > 0)
        p.Eventos = c.Eventos;
      p.Finalizado = c.Finalizado;
      p.Erro = null;
      p.ConsultadoEm = agora;
    }
  }

  /// <summary>Conta Samsung e, em seguida, o rastreio de cada pedido dela que tem link (inclusive os que acabaram de chegar).</summary>
  private async Task SamsungAsync ()
  {
    await SincronizarSamsungAsync ();
    await Task.WhenAll (_pacotes.Where (p => p.Transportadora == Samsung.Transportadora && p.Chave is not null && !p.Arquivado).ToList ()
        .Select (ConsultarAsync));
  }

  /// <summary>Compra que veio da conta da Shopee (consultada à parte: ver ShopeeAsync).</summary>
  private static bool DaContaShopee (Pacote p) =>
      p.Chave?.StartsWith ("shopee:", StringComparison.Ordinal) == true;

  /// <summary>Traz os pedidos da Amazon (primeira página de "Seus pedidos") com o rastreio de cada envio.</summary>
  private async Task SincronizarAmazonAsync ()
  {
    var deLa = _pacotes.Where (p => p.DoAmazon).ToList ();
    List<EnvioAmazon>? envios;
    Func<string, Task<RastreioAmazon?>> rastrear;
    Action fechar;
    try
    {
      (envios, rastrear, fechar) = await Amazon.AbrirAsync (Handle);
    }
    catch (Exception ex)
    {
      var erro = ex is HttpRequestException ? "Sem resposta da Amazon — tento de novo depois." : ex.Message;
      foreach (var p in deLa.Where (p => !p.Finalizado))
        p.Erro = erro;
      return;
    }
    try
    {
      if (envios is null)
      {
        _config.AmazonConectado = false;
        _config.Salvar ();
        AtualizarBotaoAmazon ();
        foreach (var p in deLa.Where (p => !p.Finalizado))
          p.Erro = "Login da Amazon expirou — clique em Conectar Amazon.";
        return;
      }
      if (envios.Count == 0)
      {
        _status.Text = "Não reconheci nenhum pedido na página da Amazon.";
        return;
      }

      var agora = DateTime.Now;
      foreach (var e in envios)
      {
        if (_config.AmazonIgnorados.Contains (e.Codigo))
          continue;
        var p = deLa.FirstOrDefault (x => x.Codigo == e.Codigo);
        // Pedidos novos: só os do último mês (a página de pedidos mostra muita coisa antiga).
        if (p is null && e.DataCompra is { } compra && compra < DateTime.Today.AddDays (-30))
          continue;
        if (p is null)
        {
          p = new Pacote { Codigo = e.Codigo, Apelido = e.Titulo, Transportadora = Amazon.Transportadora };
          _pacotes.Insert (0, p);
          deLa.Add (p);
        }
        if (string.IsNullOrWhiteSpace (p.Apelido))
          p.Apelido = e.Titulo;
        p.DataCompra ??= e.DataCompra;
        p.Link = e.Link ?? p.Link ?? Amazon.PaginaPedidos;
        p.Erro = null;
        p.ConsultadoEm = agora;

        // Já finalizado e com histórico: não precisa abrir o rastreio de novo.
        if (p.Finalizado && p.Eventos.Count > 1)
          continue;
        RastreioAmazon? r = null;
        if (e.Link is { } link)
          try
          {
            r = await rastrear (link);
          }
          catch
          {
            // fica só com o status da lista
          }
        if (r is { Eventos.Count: > 0 })
          p.Eventos = r.Eventos;
        // "Código de rastreamento: TBR123456789" — é o que a portaria anota no pacote.
        if (r?.Transportadora is { } tr
            && System.Text.RegularExpressions.Regex.Match (tr, @"\b[A-Z]{2,4}\d{8,}[A-Z]{0,2}\b") is { Success: true } cod)
          p.Rastreio = cod.Value;
        var status = r?.Status ?? e.Status;
        if (status.Length > 0 && (p.Eventos.Count == 0 || (r is not { Eventos.Count: > 0 } && p.Eventos[0].Descricao != status)))
          // Cancelado sem rastreio: data do pedido (não a hora da consulta).
          p.Eventos.Insert (0, new Evento (r is null && Amazon.Final (status) && p.DataCompra is { } dc ? dc : agora, status));
        var previsao = r?.Previsao ?? (Amazon.Final (status) ? null : status);
        p.Previsao = null;
        (p.PrevisaoInicio, p.PrevisaoFim) = MercadoLivre.LerPrevisao (previsao, agora);
        p.Finalizado = Amazon.Final (status) || Amazon.Final (e.Status);
      }
    }
    finally
    {
      fechar ();
    }
  }

  /// <summary>
  ///     Traz os pedidos da conta na loja Samsung. Com o link de rastreio da Samsung (o mesmo do e-mail), o
  ///     histórico vem da consulta normal; sem ele, das informações do próprio pedido.
  /// </summary>
  private async Task SincronizarSamsungAsync ()
  {
    var daConta = _pacotes.Where (p => p.Transportadora == Samsung.Transportadora).ToList ();
    var manter = daConta.Where (p => p.Pedido is not null && !p.Finalizado).Select (p => p.Pedido!).ToHashSet ();
    List<PedidoSamsung>? pedidos;
    try
    {
      pedidos = await SamsungConta.LerAsync (Handle, 30, manter);
    }
    catch (Exception ex)
    {
      var erro = ex is HttpRequestException ? "Sem resposta da Samsung — tento de novo depois." : ex.Message;
      foreach (var p in daConta.Where (p => p.Pedido is not null && p.Chave is null && !p.Finalizado))
        p.Erro = erro;
      return;
    }
    if (pedidos is null)
    {
      _config.SamsungConectado = false;
      _config.Salvar ();
      AtualizarBotaoSamsung ();
      foreach (var p in daConta.Where (p => p.Pedido is not null && p.Chave is null && !p.Finalizado))
        p.Erro = "Login da Samsung expirou — clique em Conectar Samsung.";
      return;
    }
    var agora = DateTime.Now;
    foreach (var ped in pedidos)
    {
      if (_config.SamsungIgnorados.Contains (ped.Pedido))
        continue;
      var chave = ped.LinkRastreio is { } l ? Samsung.ChaveDoLink (l) : null;
      // Mesmo pedido já na lista: pelo número do pedido, pelo código de rastreio ou pelo link do e-mail.
      var p = daConta.FirstOrDefault (x => x.Pedido == ped.Pedido)
              ?? daConta.FirstOrDefault (x => ped.Rastreio is not null && x.Codigo == ped.Rastreio)
              ?? daConta.FirstOrDefault (x => chave is not null && x.Chave == chave);
      if (p is null)
      {
        if (ped.Cancelado)
          continue;
        p = new Pacote { Transportadora = Samsung.Transportadora, Codigo = ped.Rastreio ?? "Pedido " + ped.Pedido };
        _pacotes.Insert (0, p);
        daConta.Add (p);
      }
      p.Pedido = ped.Pedido;
      if (string.IsNullOrWhiteSpace (p.Apelido))
        p.Apelido = ped.Titulo;
      p.DataCompra ??= ped.Data?.Date;
      if (ped.Rastreio is { } r && p.Codigo.StartsWith ("Pedido ", StringComparison.Ordinal))
        p.Codigo = r;
      if (chave is not null)
      {
        p.Chave ??= chave;
        p.Link ??= Samsung.LinkDaChave (chave);
      }
      else
      {
        p.Link ??= Samsung.PaginaPedidos;
        p.LinkRastreio = ped.LinkRastreio ?? p.LinkRastreio;
      }
      if (p.Chave is null)
      {
        if (ped.Eventos.Count > 0)
          p.Eventos = ped.Eventos;
        p.Finalizado = ped.Entregue || ped.Cancelado;
        p.PrevisaoInicio = p.PrevisaoFim = p.Finalizado ? null : ped.Previsao;
        p.Erro = null;
        p.ConsultadoEm = agora;
      }
    }
  }

  /// <summary>Traz os pedidos da Ultrafarma ("Meus pedidos") com as etapas de cada um.</summary>
  private async Task SincronizarUltrafarmaAsync ()
  {
    var deLa = _pacotes.Where (p => p.DaUltrafarma).ToList ();
    List<PedidoUltrafarma>? pedidos;
    Func<string, Task<DetalheUltrafarma?>> detalhar;
    Action fechar;
    try
    {
      (pedidos, detalhar, fechar) = await Ultrafarma.AbrirAsync (Handle);
    }
    catch (Exception ex)
    {
      var erro = ex is HttpRequestException ? "Sem resposta da Ultrafarma — tento de novo depois." : ex.Message;
      foreach (var p in deLa.Where (p => !p.Finalizado))
        p.Erro = erro;
      return;
    }
    try
    {
      if (pedidos is null)
      {
        _config.UltrafarmaConectado = false;
        _config.Salvar ();
        AtualizarBotaoUltrafarma ();
        foreach (var p in deLa.Where (p => !p.Finalizado))
          p.Erro = "Login da Ultrafarma expirou — clique em Conectar Ultrafarma.";
        return;
      }
      var agora = DateTime.Now;
      foreach (var e in pedidos)
      {
        var codigo = "UF " + e.Numero;
        if (_config.UltrafarmaIgnorados.Contains (codigo))
          continue;
        var p = deLa.FirstOrDefault (x => x.Codigo == codigo);
        // Pedidos novos: só os do último mês.
        if (p is null && e.Data is { } compra && compra < DateTime.Today.AddDays (-30))
          continue;
        if (p is null)
        {
          p = new Pacote { Codigo = codigo, Transportadora = Ultrafarma.Transportadora };
          _pacotes.Insert (0, p);
          deLa.Add (p);
        }
        p.DataCompra ??= e.Data;
        p.Link = e.Link;
        p.Erro = null;
        p.ConsultadoEm = agora;
        // Já entregue e com as etapas lidas: não precisa abrir o pedido de novo.
        if (p.Finalizado && p.Eventos.Count > 1 && p.Apelido.Length > 0)
          continue;
        DetalheUltrafarma? d = null;
        try
        {
          d = await detalhar (e.Link);
        }
        catch
        {
          // fica só com o status da lista
        }
        if (d is not null)
        {
          if (d.Eventos.Count > 0)
            p.Eventos = d.Eventos;
          if (string.IsNullOrWhiteSpace (p.Apelido))
            p.Apelido = d.Titulo;
          p.LinkRastreio = d.Rastrear ?? p.LinkRastreio;
        }
        if (e.Status.Length > 0 && (p.Eventos.Count == 0 || (d is not { Eventos.Count: > 0 } && p.Eventos[0].Descricao != e.Status)))
          p.Eventos.Insert (0, new Evento (agora, e.Status));
        p.Finalizado = Ultrafarma.Final (e.Status) || (p.Eventos.Count > 0 && Ultrafarma.Final (p.Eventos[0].Descricao));
      }
    }
    finally
    {
      fechar ();
    }
  }

  /// <summary>Conta do Rastreaê; desconectada (ou se o login acabou de cair), as compras dela seguem pelo código, sem login.</summary>
  private async Task RastreaeAsync ()
  {
    if (_config.RastreaeConectado)
      await SincronizarRastreaeAsync ();
    if (_config.RastreaeConectado)
      return;
    var abertas = _pacotes.Where (p => p.DoRastreae && !p.Arquivado && !p.Finalizado).ToList ();
    if (abertas.Count == 0)
      return;
    try
    {
      var lidas = await Rastreae.LerPorCodigoAsync (Handle, abertas.Select (p => p.Codigo));
      foreach (var p in abertas)
      {
        if (lidas.FirstOrDefault (x => x.Codigo == p.Codigo) is not { } e)
        {
          p.Erro = "O Rastreaê não mostrou essa encomenda agora — tento de novo depois.";
          continue;
        }
        p.Eventos = e.Eventos;
        p.PrevisaoInicio = e.Previsao ?? p.PrevisaoInicio;
        p.PrevisaoFim = e.Previsao ?? p.PrevisaoFim;
        p.Finalizado = Rastreae.Entregue (e.Situacao);
        p.DataCompra ??= p.Eventos[^1].Quando.Date;
        p.Erro = null;
        p.ConsultadoEm = DateTime.Now;
      }
    }
    catch (Exception ex)
    {
      foreach (var p in abertas)
        p.Erro = "Não consegui ler o Rastreaê: " + ex.Message;
    }
  }

  /// <summary>Traz as encomendas em trânsito da conta do Rastreaê para a lista.</summary>
  private async Task SincronizarRastreaeAsync ()
  {
    var deLa = _pacotes.Where (p => p.DoRastreae).ToList ();
    List<EncomendaRastreae>? encomendas;
    try
    {
      encomendas = await Rastreae.LerEncomendasAsync (Handle);
    }
    catch (Exception ex)
    {
      var erro = ex is HttpRequestException ? "Sem resposta do Rastreaê — tento de novo depois." : ex.Message;
      foreach (var p in deLa.Where (p => !p.Finalizado))
        p.Erro = erro;
      return;
    }
    if (encomendas is null)
    {
      // Login expirou: o botão volta a "Conectar Rastreaê".
      _config.RastreaeConectado = false;
      _config.Salvar ();
      AtualizarBotaoRastreae ();
      foreach (var p in deLa.Where (p => !p.Finalizado))
        p.Erro = "Login do Rastreaê expirou — clique em Conectar Rastreaê.";
      return;
    }

    var agora = DateTime.Now;
    foreach (var e in encomendas)
    {
      if (_config.RastreaeIgnorados.Contains (e.Codigo))
        continue;
      var p = deLa.FirstOrDefault (x => x.Codigo == e.Codigo);
      if (p is null)
      {
        p = new Pacote
        {
          Codigo = e.Codigo, Transportadora = Rastreae.Transportadora,
          Apelido = e.Titulo ?? e.Loja ?? "", Link = Rastreae.PaginaResultado (e.Codigo)
        };
        _pacotes.Insert (0, p);
        deLa.Add (p);
      }
      if (e.Eventos.Count > 0)
        p.Eventos = e.Eventos;
      else if (Rastreae.TextoSituacao (e.Situacao) is { Length: > 0 } s && (p.Eventos.Count == 0 || p.Eventos[0].Descricao != s))
        p.Eventos.Insert (0, new Evento (agora, s));
      if (string.IsNullOrWhiteSpace (p.Apelido) && e.Titulo is { Length: > 0 } titulo)
        p.Apelido = titulo;
      p.PrevisaoInicio = p.PrevisaoFim = e.Previsao;
      p.Finalizado = Rastreae.Entregue (e.Situacao);
      p.DataCompra ??= p.Eventos.LastOrDefault ()?.Quando.Date;
      p.Erro = null;
      p.ConsultadoEm = agora;
    }

  }

  private static async Task ConsultarAsync (Pacote p)
  {
    try
    {
      if (p.Transportadora == Samsung.Transportadora && p.Chave is { } chave)
      {
        var r = await Samsung.ConsultarAsync (chave);
        p.Eventos = r.Eventos;
        p.Finalizado = r.Entregue;
        p.PrevisaoInicio = p.PrevisaoFim = r.Previsao;
        if (r.Codigo is { Length: > 0 } codigo)
          p.Codigo = codigo;
        if (string.IsNullOrWhiteSpace (p.Apelido) && r.Produto is { } produto)
          p.Apelido = produto;
      }
      else if (p.Transportadora == Correios.Transportadora)
      {
        // Consultas contadas: entregue não consulta mais, e cada código no máximo de hora em hora.
        if (p.Finalizado)
          return;
        Correios.Chave (); // sem chave, o erro da linha diz onde conectar
        if (p.ConsultadoEm is { } ultima && DateTime.Now - ultima < Correios.Intervalo)
          return;
        p.ConsultadoEm = DateTime.Now;
        var (eventos, entregue) = await Correios.ConsultarAsync (p.Codigo);
        if (eventos.Count == 0)
        {
          p.Erro = "Ainda sem informação nos Correios.";
          return;
        }
        p.Eventos = eventos;
        p.Finalizado = entregue;
      }
      else if (p.Transportadora == AzulCargo.Transportadora)
      {
        var (awb, eventos) = await AzulCargo.ConsultarAsync (p.Codigo);
        if (eventos.Count == 0)
        {
          p.Erro = "Ainda sem informação na Azul Cargo.";
          p.ConsultadoEm = DateTime.Now;
          return;
        }
        p.Eventos = eventos;
        p.Finalizado = eventos.Any (e => AzulCargo.Entregue (e.Descricao)); // eventos sem hora podem ficar abaixo dos com hora
        p.Link = AzulCargo.Pagina (p.Codigo);
        if (string.IsNullOrWhiteSpace (p.Apelido) && awb is not null)
          p.Apelido = "AWB " + awb;
      }
      else
        p.Eventos = await Shopee.ConsultarAsync (p.Codigo);
      p.DataCompra ??= p.Eventos[^1].Quando.Date; // primeiro evento = pedido criado
      p.Erro = null;
    }
    catch (HttpRequestException)
    {
      p.Erro = p.Transportadora == Correios.Transportadora
          ? "Sem resposta do PacoteVício — tento de novo depois."
          : $"Sem conexão com a {p.Transportadora} — tento de novo depois.";
    }
    catch (TaskCanceledException)
    {
      p.Erro = $"A {p.Transportadora} não respondeu — tento de novo depois.";
    }
    catch (Exception ex)
    {
      p.Erro = ex.Message;
    }
    p.ConsultadoEm = DateTime.Now;
  }
}
