namespace RastreioEncomendas;

/// <summary>Configura os horários de retirada da portaria: cada linha é um horário com os dias em que vale.</summary>
internal sealed class LembretesForm : Form
{
  private static readonly string[] NomesDias = { "Seg", "Ter", "Qua", "Qui", "Sex", "Sáb", "Dom", "Feriados" };

  /// <summary>Coluna da tela → número guardado (segunda primeiro; 0 = domingo, 7 = feriados).</summary>
  private static readonly int[] DiaDaColuna = { 1, 2, 3, 4, 5, 6, 0, 7 };

  private readonly Configuracoes _config;
  private readonly TableLayoutPanel _linhas = new ();
  private readonly List<(DateTimePicker Hora, CheckBox[] Dias, Control[] Controles)> _itens = new ();
  private readonly CheckBox _soComEncomenda = new ();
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
      AutoSize = true, MaximumSize = new Size (Px (640), 0), Margin = new Padding (0, 0, 0, Px (12)),
      Text = "Em cada horário marcado o app avisa que já dá para retirar (aqui, no Telegram e no e-mail, se estiverem ligados). "
             + "Em feriados, confira se a portaria muda os horários."
    });

    _linhas.AutoSize = true;
    _linhas.ColumnCount = 1 + NomesDias.Length + 1;
    _linhas.Margin = new Padding (0, 0, 0, Px (8));
    _linhas.Controls.Add (Cabecalho ("Horário"), 0, 0);
    for (var c = 0; c < NomesDias.Length; c++)
      _linhas.Controls.Add (Cabecalho (NomesDias[c]), c + 1, 0);
    raiz.Controls.Add (_linhas);

    var adicionar = new Button { Text = "+  Adicionar horário", AutoSize = true, Padding = new Padding (Px (10), Px (2), Px (10), Px (2)), Margin = new Padding (0, 0, 0, Px (12)) };
    Theme.StyleOutlineButton (adicionar);
    // Linha nova copia os dias e o horário da última (é só ajustar).
    adicionar.Click += (_, _) => Adicionar (_itens.Count == 0
        ? new LembreteRetirada { Hora = "08:00", Dias = { 1, 2, 3, 4, 5, 6 } }
        : new LembreteRetirada
        {
          Hora = _itens[^1].Hora.Value.ToString ("HH:mm"),
          Dias = Enumerable.Range (0, NomesDias.Length).Where (c => _itens[^1].Dias[c].Checked).Select (c => DiaDaColuna[c]).ToList ()
        });
    raiz.Controls.Add (adicionar);

    _soComEncomenda.Text = "Só lembrar quando tiver encomenda para retirar";
    _soComEncomenda.AutoSize = true;
    _soComEncomenda.Checked = config.LembrarSoComEncomenda;
    _soComEncomenda.Margin = new Padding (0, 0, 0, Px (14));
    Theme.StyleToggle (_soComEncomenda, Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
    raiz.Controls.Add (_soComEncomenda);

    var botoes = new FlowLayoutPanel { AutoSize = true, WrapContents = false, Margin = new Padding (0) };
    var salvar = new Button { Text = "Salvar" };
    var cancelar = new Button { Text = "Cancelar" };
    foreach (var b in new[] { salvar, cancelar })
    {
      b.AutoSize = true;
      b.Padding = new Padding (Px (10), Px (2), Px (10), Px (2));
      b.Margin = new Padding (0, 0, Px (8), 0);
      botoes.Controls.Add (b);
    }
    Theme.StylePrimaryButton (salvar);
    Theme.StyleOutlineButton (cancelar);
    salvar.Click += (_, _) => Salvar ();
    cancelar.Click += (_, _) => Close ();
    AcceptButton = salvar;
    CancelButton = cancelar;
    raiz.Controls.Add (botoes);
    Controls.Add (raiz);

    foreach (var l in config.LembretesRetirada.OrderBy (l => l.Hora))
      Adicionar (l);
    if (_itens.Count == 0)
      Adicionar (new LembreteRetirada { Hora = "08:00", Dias = { 1, 2, 3, 4, 5, 6 } });
  }

  private Label Cabecalho (string texto) => new ()
  {
    Text = texto, AutoSize = true, ForeColor = Theme.Muted, Font = new Font ("Segoe UI Semibold", 9.5f),
    Margin = new Padding (0, 0, Px (10), Px (4)), Anchor = AnchorStyles.None
  };

  private void Adicionar (LembreteRetirada l)
  {
    var hora = new DateTimePicker
    {
      Format = DateTimePickerFormat.Custom, CustomFormat = "HH:mm", ShowUpDown = true, Width = Px (80),
      Margin = new Padding (0, Px (2), Px (10), Px (2)),
      Value = DateTime.Today + (TimeSpan.TryParse (l.Hora, out var t) ? t : TimeSpan.FromHours (8))
    };
    var dias = new CheckBox[NomesDias.Length];
    for (var c = 0; c < dias.Length; c++)
    {
      dias[c] = new CheckBox { AutoSize = true, Checked = l.Dias.Contains (DiaDaColuna[c]), Anchor = AnchorStyles.None, Margin = new Padding (0, 0, Px (10), 0) };
      Theme.StyleToggle (dias[c], Theme.Secondary, Color.Black, Theme.UncheckedBorder, Color.White);
    }
    var remover = new Button { Text = "✕", AutoSize = true, Padding = new Padding (Px (4), 0, Px (4), 0), Margin = new Padding (Px (4), Px (2), 0, Px (2)) };
    Theme.StyleOutlineButton (remover);
    var controles = new Control[] { hora }.Concat (dias).Append (remover).ToArray ();
    var item = (hora, dias, controles);
    remover.Click += (_, _) =>
    {
      _itens.Remove (item);
      Remontar ();
    };
    _itens.Add (item);
    Remontar ();
  }

  /// <summary>Recoloca as linhas na tabela (depois de incluir ou remover).</summary>
  private void Remontar ()
  {
    _linhas.SuspendLayout ();
    foreach (var c in _linhas.Controls.Cast<Control> ().Where (c => _linhas.GetRow (c) > 0).ToList ())
      _linhas.Controls.Remove (c);
    for (var r = 0; r < _itens.Count; r++)
      for (var c = 0; c < _itens[r].Controles.Length; c++)
        _linhas.Controls.Add (_itens[r].Controles[c], c, r + 1);
    _linhas.RowCount = _itens.Count + 1;
    _linhas.ResumeLayout ();
  }

  private void Salvar ()
  {
    _config.LembretesRetirada = _itens
        .Select (i => new LembreteRetirada
        {
          Hora = i.Hora.Value.ToString ("HH:mm"),
          Dias = Enumerable.Range (0, NomesDias.Length).Where (c => i.Dias[c].Checked).Select (c => DiaDaColuna[c]).ToList ()
        })
        .Where (l => l.Dias.Count > 0)
        .OrderBy (l => l.Hora)
        .ToList ();
    _config.LembrarSoComEncomenda = _soComEncomenda.Checked;
    _config.Salvar ();
    DialogResult = DialogResult.OK;
    Close ();
  }
}
