namespace RastreioEncomendas;

/// <summary>Conta do app (usuário e senha) para a lista ficar igual no PC e no celular.</summary>
internal sealed class SincroniaForm : Form
{
  private readonly Sincronia _conta;
  private readonly Func<Task> _sincronizar;
  private readonly TextBox _usuario = new ();
  private readonly TextBox _senha = new ();
  private readonly Label _rotuloUsuario = new ();
  private readonly Label _rotuloSenha = new ();
  private readonly Button _entrar = new ();
  private readonly Button _criar = new ();
  private readonly Button _agora = new ();
  private readonly Button _sair = new ();
  private readonly Button _fechar = new ();
  private readonly Label _situacao = new ();
  private readonly double _k;

  private int Px (int v) => (int)Math.Round (v * _k);

  public SincroniaForm (Icon? icone, Sincronia conta, Func<Task> sincronizar)
  {
    _conta = conta;
    _sincronizar = sincronizar;
    Text = "Conta do Rastreio";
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

    var largura = Px (480);
    var raiz = new TableLayoutPanel
    {
      AutoSize = true, ColumnCount = 1, Padding = new Padding (Px (20), Px (16), Px (20), Px (16)), Dock = DockStyle.Fill
    };
    raiz.Controls.Add (new Label
    {
      Text = "☁  Mesma lista no PC e no celular", AutoSize = true, ForeColor = Theme.Primary,
      Font = new Font ("Segoe UI Semibold", 13f), Margin = new Padding (0, 0, 0, Px (10))
    });
    raiz.Controls.Add (new Label
    {
      AutoSize = true, MaximumSize = new Size (largura, 0), Margin = new Padding (0, 0, 0, Px (12)),
      Text = "Entre com a mesma conta aqui e no app do celular: compra adicionada, renomeada, arquivada ou excluída de um lado "
             + "aparece do outro, com o rastreio mais recente. Os logins das lojas continuam separados em cada aparelho."
             + Environment.NewLine + "Ainda não tem conta? Escolha um usuário e uma senha e clique em Criar conta."
    });

    _rotuloUsuario.Text = "Usuário";
    _rotuloSenha.Text = "Senha (6 caracteres ou mais)";
    foreach (var (rotulo, caixa) in new[] { (_rotuloUsuario, _usuario), (_rotuloSenha, _senha) })
    {
      rotulo.AutoSize = true;
      rotulo.Margin = new Padding (0, 0, 0, Px (2));
      caixa.Width = largura;
      caixa.Margin = new Padding (0, 0, 0, Px (10));
      raiz.Controls.Add (rotulo);
      raiz.Controls.Add (caixa);
    }
    _senha.UseSystemPasswordChar = true;
    _usuario.Text = conta.Usuario;

    _situacao.AutoSize = true;
    _situacao.MaximumSize = new Size (largura, 0);
    _situacao.Margin = new Padding (0, Px (2), 0, Px (14));
    raiz.Controls.Add (_situacao);

    var botoes = new FlowLayoutPanel { AutoSize = true, WrapContents = false, Margin = new Padding (0) };
    foreach (var (b, texto) in new[]
             {
               (_entrar, "Entrar"), (_criar, "Criar conta"), (_agora, "Sincronizar agora"), (_sair, "Sair da conta"), (_fechar, "Fechar")
             })
    {
      b.Text = texto;
      b.AutoSize = true;
      b.Padding = new Padding (Px (10), Px (2), Px (10), Px (2));
      b.Margin = new Padding (0, 0, Px (8), 0);
      botoes.Controls.Add (b);
    }
    Theme.StylePrimaryButton (_entrar);
    Theme.StyleOutlineButton (_criar);
    Theme.StylePrimaryButton (_agora);
    Theme.StyleOutlineButton (_sair);
    Theme.StyleOutlineButton (_fechar);
    raiz.Controls.Add (botoes);
    Controls.Add (raiz);

    _entrar.Click += async (_, _) => await EntrarAsync (false);
    _criar.Click += async (_, _) => await EntrarAsync (true);
    _agora.Click += async (_, _) =>
    {
      _agora.Enabled = false;
      Mostrar ("🔄  Sincronizando…");
      await _sincronizar ();
      _agora.Enabled = true;
      Mostrar ();
    };
    _sair.Click += (_, _) =>
    {
      if (MessageBox.Show (this, "Sair da conta neste PC? A lista daqui fica como está, mas para de acompanhar a do celular.",
              Text, MessageBoxButtons.YesNo, MessageBoxIcon.Question) != DialogResult.Yes)
        return;
      _conta.Sair ();
      _senha.Text = "";
      Mostrar ();
    };
    _fechar.Click += (_, _) => Close ();
    CancelButton = _fechar;
    Mostrar ();
  }

  private void Mostrar (string? mensagem = null)
  {
    var dentro = _conta.Conectada;
    _rotuloUsuario.Visible = _usuario.Visible = _rotuloSenha.Visible = _senha.Visible = !dentro;
    _entrar.Visible = _criar.Visible = !dentro;
    _agora.Visible = _sair.Visible = dentro;
    AcceptButton = dentro ? _agora : _entrar;
    if (mensagem is not null)
    {
      _situacao.ForeColor = Theme.Muted;
      _situacao.Text = mensagem;
      return;
    }
    if (!dentro)
    {
      _situacao.ForeColor = _conta.Erro is null ? Theme.Muted : Theme.Error;
      _situacao.Text = _conta.Erro ?? "Desconectado: a lista fica só neste PC.";
      return;
    }
    _situacao.ForeColor = _conta.Erro is null ? Theme.Delivered : Theme.Error;
    _situacao.Text = $"✔ Conectado como {_conta.Usuario}."
                     + (_conta.UltimaEm is { } u ? $" Última sincronização: {u:dd/MM HH:mm}." : "")
                     + (_conta.Erro is { } e ? Environment.NewLine + "⚠ " + e : "");
  }

  private async Task EntrarAsync (bool criar)
  {
    var usuario = _usuario.Text.Trim ();
    if (usuario.Length == 0 || _senha.Text.Length == 0)
    {
      Mostrar ("Preencha usuário e senha.");
      return;
    }
    _entrar.Enabled = _criar.Enabled = false;
    try
    {
      Mostrar (criar ? "Criando a conta…" : "Entrando…");
      await _conta.EntrarAsync (usuario, _senha.Text, criar);
      _senha.Text = "";
      Mostrar ("🔄  Juntando a lista deste PC com a da conta…");
      await _sincronizar ();
      Mostrar ();
    }
    catch (Sincronia.Recusa e)
    {
      Mostrar ("⚠ " + e.Message);
    }
    finally
    {
      _entrar.Enabled = _criar.Enabled = true;
    }
  }
}
