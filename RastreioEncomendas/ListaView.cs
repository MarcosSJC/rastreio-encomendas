using System.Runtime.InteropServices;

namespace RastreioEncomendas;

/// <summary>ListView que avisa quando o usuário dá duplo clique na divisória de uma coluna.</summary>
internal sealed class ListaView : ListView
{
  private const int WM_NOTIFY = 0x004E;
  private const int HDN_DIVIDERDBLCLICKW = -300 - 25;
  private const int HDN_DIVIDERDBLCLICKA = -300 - 5;

  /// <summary>Recebe o índice da coluna; o tamanho é calculado por quem trata o evento.</summary>
  public event Action<int>? DivisoriaDuploClique;

  [StructLayout (LayoutKind.Sequential)]
  private struct NMHDR
  {
    public IntPtr hwndFrom;
    public UIntPtr idFrom;
    public int code;
  }

  /// <summary>NMHDR ocupa 24 bytes no 64 bits (com preenchimento): iItem vem depois dele.</summary>
  [StructLayout (LayoutKind.Sequential)]
  private struct NMHEADER
  {
    public NMHDR hdr;
    public int iItem;
    public int iButton;
    public IntPtr pitem;
  }

  protected override void WndProc (ref Message m)
  {
    if (m.Msg == WM_NOTIFY && DivisoriaDuploClique is not null)
    {
      var nm = Marshal.PtrToStructure<NMHEADER> (m.LParam);
      if (nm.hdr.code is HDN_DIVIDERDBLCLICKW or HDN_DIVIDERDBLCLICKA)
      {
        // Não deixa o Windows medir (ele não conhece o desenho próprio); medimos nós.
        DivisoriaDuploClique (nm.iItem);
        m.Result = IntPtr.Zero;
        return;
      }
    }
    base.WndProc (ref m);
  }
}
