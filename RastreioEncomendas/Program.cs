using System.Runtime.InteropServices;

namespace RastreioEncomendas;

internal static class Program
{
  [DllImport ("user32.dll", CharSet = CharSet.Unicode)]
  private static extern int RegisterWindowMessage (string nome);

  [DllImport ("user32.dll")]
  private static extern bool PostMessage (IntPtr hWnd, int msg, IntPtr wParam, IntPtr lParam);

  /// <summary>Mensagem que pede à cópia já aberta para mostrar a janela.</summary>
  internal static readonly int MensagemMostrar = RegisterWindowMessage ("RastreioEncomendas.Mostrar");

  /// <summary>Mensagem que pede à cópia aberta para fechar direito (o navegador interno grava os logins antes de sair).</summary>
  internal static readonly int MensagemSair = RegisterWindowMessage ("RastreioEncomendas.Sair");

  [STAThread]
  private static void Main ()
  {
    using var unico = new Mutex (true, "RastreioEncomendas.Unico", out var primeiro);
    if (!primeiro)
    {
      // Já está aberto (talvez escondido perto do relógio): só traz a janela para frente
      // ("--sair": fecha a cópia aberta, usado ao trocar o .exe por uma versão nova).
      PostMessage ((IntPtr)0xFFFF, Environment.GetCommandLineArgs ().Contains ("--sair") ? MensagemSair : MensagemMostrar,
          IntPtr.Zero, IntPtr.Zero);
      return;
    }

    if (Environment.GetCommandLineArgs ().Contains ("--sair"))
      return; // nada aberto para fechar
    ApplicationConfiguration.Initialize ();
    Application.Run (new MainForm ());
  }
}
