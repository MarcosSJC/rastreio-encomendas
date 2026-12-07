namespace RastreioEncomendas;

/// <summary>
///     Horários de retirada da portaria. Em cima, os horários já salvos (só texto, com ✕ para apagar);
///     embaixo, o quadro "Novo horário" (hora + dias) com o botão Incluir, que já salva.
/// </summary>
internal sealed class LembretesForm : Form
{
  private static readonly string[] NomesDias = { "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom" };

  /// <summary>Coluna da tela → número guardado (segunda primeiro; 0 = domingo).</summary>
  private static readonly int[] DiaDaColuna = { 1, 2, 3, 4, 5, 6, 0 };

  private readonly Configuracoes _config;
  private readonly TableLayoutPanel _salvos = new ();
  private readonly DateTimePicker _hora = new ();
  private readonly CheckBox[] _dias = new CheckBox[NomesDias.Length];
  private readonly Label _situacao = new ();
  private readonly double _k;

  private int Px (int v) => (int)Math.Round (v * _k);

  public LembretesForm (Icon? icone, Configuracoes config)
  {
    _config = config;
    Text = "Horários de retirada";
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

    var raiz = new TableLayoutPanel
    {
      AutoSize = true, ColumnCount = 1, Padding = new Padding (Px (20), Px (16), Px (20), Px (16)), Dock = DockStyle.Fill
    };
    raiz.Controls.Add (new Label
    {
      Text = "⏰  Lembretes de retirada na portaria", AutoSize = true, ForeColor = Theme.Primary,
      Font = new Font ("Segoe UI Semibold", 13f), Margin = new Padding (0, 0, 0, Px (6))
    });
    raiz.Controls.Add (new Label
    {
      AutoSize = true, MaximumSize = new Size (Px (620), 0), Margin = new Padding (0, 0, 0, Px (14)),
      Text = "Em cada horário salvo o app avisa que já dá para retirar (aqui, no Telegram e no e-mail, se estiverem ligados). "
             + "Em feriados, confira se a portaria muda os horários."
    });

    // horários salvos
    raiz.Controls.Add (Titulo ("Horários salvos"));
    _salvos.AutoSize = true;
    _salvos.ColumnCount = 3;
    _salvos.Margin = new Padding (0, 0, 0, Px (16));
    raiz.Controls.Add (_salvos);

    // quadro do horário novo
    var quadro = new TableLayoutPanel
    {
      AutoSize = true, ColumnCount = 1 + NomesDias.Length + 1, RowCount = 3, BackColor = Theme.Novidade,
      Padding = new Padding (Px (12), Px (8), Px (12), Px (10)), Margin = new Padding (0, 0, 0, Px (6))
    };
    var tituloNovo = Titulo ("➕  Novo horário");
    quadro.Controls.Add (tituloNovo, 0, 0);
    quadro.SetColumnSpan (tituloNovo, quadro.ColumnCount);
    quadro.Controls.Add (Cabecalho ("Horário"), 0, 1);
    for (var c = 0; c < NomesDias.Length; c++)
      quadro.Controls.Add (Cabecalho (NomesDias[c]), c + 1, 1);
    _hora.Format = DateTimePickerFormat.Custom;
    _hora.CustomFormat = "HH:mm";
    _hora.ShowUpDown = true;
    _hora.Width = Px (80);
    _hora.Margin = new Padding (0, Px (2), Px (10), Px (2));
    _hora.Value = DateTime.Today.AddHours (8);
    quadro.Controls.Add (_hora, 0, 2);
    for (var c = 0; c < NomesDias.Length; c++)
    {
      _dias[c] = new CheckBox { AutoSize = true, Checked = c < 6, BackColor = Color.Transparent, Anchor = AnchorStyles.None, Margin = new Padding (0, 0, Px (10), 0) };
      Theme.StyleToggle (_dias[c], Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
      quadro.Controls.Add (_dias[c], c + 1, 2);
    }
    var incluir = new Button { Text = "Incluir", AutoSize = true, Padding = new Padding (Px (10), Px (2), Px (10), Px (2)), Margin = new Padding (Px (6), 0, 0, 0) };
    Theme.StylePrimaryButton (incluir);
    incluir.Click += (_, _) => Incluir ();
    quadro.Controls.Add (incluir, NomesDias.Length + 1, 2);
    raiz.Controls.Add (quadro);

    _situacao.AutoSize = true;
    _situacao.MaximumSize = new Size (Px (620), 0);
    _situacao.Margin = new Padding (0, 0, 0, Px (10));
    raiz.Controls.Add (_situacao);

    var soComEncomenda = new CheckBox
    {
      Text = "Só lembrar quando tiver encomenda para retirar", AutoSize = true, Checked = config.LembrarSoComEncomenda,
      Margin = new Padding (0, 0, 0, Px (14))
    };
    Theme.StyleToggle (soComEncomenda, Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
    soComEncomenda.CheckedChanged += (_, _) =>
    {
      _config.LembrarSoComEncomenda = soComEncomenda.Checked;
      _config.Salvar ();
    };
    raiz.Controls.Add (soComEncomenda);

    var fechar = new Button { Text = "Fechar", AutoSize = true, Padding = new Padding (Px (10), Px (2), Px (10), Px (2)), Margin = new Padding (0) };
    Theme.StyleOutlineButton (fechar);
    fechar.Click += (_, _) => Close ();
    CancelButton = fechar;
    AcceptButton = incluir;
    raiz.Controls.Add (fechar);
    Controls.Add (raiz);

    MostrarSalvos ();
  }

  private Label Titulo (string texto) => new ()
  {
    Text = texto, AutoSize = true, ForeColor = Theme.PrimaryVariant, BackColor = Color.Transparent,
    Font = new Font ("Segoe UI Semibold", 11f), Margin = new Padding (0, 0, 0, Px (6))
  };

  private Label Cabecalho (string texto) => new ()
  {
    Text = texto, AutoSize = true, ForeColor = Theme.Muted, BackColor = Color.Transparent, Font = new Font ("Segoe UI Semibold", 9.5f),
    Margin = new Padding (0, 0, Px (10), Px (4)), Anchor = AnchorStyles.None
  };

  /// <summary>"Seg a Sáb", "Seg a Dom", "Dom" ou "Seg, Qua, Sex".</summary>
  private static string TextoDias (List<int> dias)
  {
    var cols = Enumerable.Range (0, NomesDias.Length).Where (c => dias.Contains (DiaDaColuna[c])).ToList ();
    if (cols.Count == NomesDias.Length)
      return "todos os dias";
    if (cols.Count > 2 && cols[^1] - cols[0] == cols.Count - 1)
      return $"{NomesDias[cols[0]]} a {NomesDias[cols[^1]]}";
    return string.Join (", ", cols.Select (c => NomesDias[c]));
  }

  private void MostrarSalvos ()
  {
    _salvos.SuspendLayout ();
    _salvos.Controls.Clear ();
    var lista = _config.LembretesRetirada.OrderBy (l => l.Hora).ToList ();
    if (lista.Count == 0)
      _salvos.Controls.Add (new Label { Text = "Nenhum ainda — monte no quadro abaixo e clique em Incluir.", AutoSize = true, ForeColor = Theme.Muted }, 0, 0);
    for (var r = 0; r < lista.Count; r++)
    {
      var l = lista[r];
      _salvos.Controls.Add (new Label
      {
        Text = l.Hora, AutoSize = true, Font = new Font ("Segoe UI Semibold", 11f), ForeColor = Theme.OnSurface,
        Anchor = AnchorStyles.Left, Margin = new Padding (0, Px (3), Px (14), Px (3))
      }, 0, r);
      _salvos.Controls.Add (new Label { Text = TextoDias (l.Dias), AutoSize = true, Anchor = AnchorStyles.Left, Margin = new Padding (0, Px (3), Px (14), Px (3)) }, 1, r);
      var apagar = new Button { Text = "✕", AutoSize = true, Padding = new Padding (Px (4), 0, Px (4), 0), Margin = new Padding (0, Px (2), 0, Px (2)) };
      Theme.StyleOutlineButton (apagar);
      apagar.Click += (_, _) =>
      {
        _config.LembretesRetirada.Remove (l);
        _config.Salvar ();
        _situacao.ForeColor = Theme.Muted;
        _situacao.Text = $"Horário das {l.Hora} apagado.";
        MostrarSalvos ();
      };
      _salvos.Controls.Add (apagar, 2, r);
    }
    _salvos.ResumeLayout ();
  }

  private void Incluir ()
  {
    var dias = Enumerable.Range (0, NomesDias.Length).Where (c => _dias[c].Checked).Select (c => DiaDaColuna[c]).ToList ();
    if (dias.Count == 0)
    {
      _situacao.ForeColor = Theme.Error;
      _situacao.Text = "Marque pelo menos um dia.";
      return;
    }
    var hora = _hora.Value.ToString ("HH:mm");
    // Mesmo horário já salvo: junta os dias.
    if (_config.LembretesRetirada.FirstOrDefault (l => l.Hora == hora) is { } existente)
      existente.Dias = existente.Dias.Union (dias).ToList ();
    else
      _config.LembretesRetirada.Add (new LembreteRetirada { Hora = hora, Dias = dias });
    _config.Salvar ();
    _situacao.ForeColor = Theme.Delivered;
    _situacao.Text = $"✔ Horário das {hora} salvo. Pode montar o próximo no quadro.";
    MostrarSalvos ();
  }
}
