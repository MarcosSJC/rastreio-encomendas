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

  /// <summary>Clique com o botão direito no título de uma coluna (índice da coluna).</summary>
  public event Action<int>? TituloCliqueDireito;

  private const int NM_RCLICK = -5;
  private const int HDM_HITTEST = 0x1200 + 6;

  [StructLayout (LayoutKind.Sequential)]
  private struct HDHITTESTINFO
  {
    public Point pt;
    public uint flags;
    public int iItem;
  }

  [DllImport ("user32.dll")]
  private static extern IntPtr SendMessage (IntPtr hWnd, int msg, IntPtr wParam, ref HDHITTESTINFO lParam);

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
    if (m.Msg == WM_NOTIFY)
    {
      var nm = Marshal.PtrToStructure<NMHEADER> (m.LParam);
      if (nm.hdr.code == NM_RCLICK && nm.hdr.hwndFrom != Handle && TituloCliqueDireito is not null)
      {
        var info = new HDHITTESTINFO { pt = PointToClientDe (nm.hdr.hwndFrom, Cursor.Position) };
        SendMessage (nm.hdr.hwndFrom, HDM_HITTEST, IntPtr.Zero, ref info);
        if (info.iItem >= 0)
        {
          TituloCliqueDireito (info.iItem);
          m.Result = (IntPtr)1;
          return;
        }
      }
      if (DivisoriaDuploClique is not null && nm.hdr.code is HDN_DIVIDERDBLCLICKW or HDN_DIVIDERDBLCLICKA)
      {
        // Não deixa o Windows medir (ele não conhece o desenho próprio); medimos nós.
        DivisoriaDuploClique (nm.iItem);
        m.Result = IntPtr.Zero;
        return;
      }
    }
    base.WndProc (ref m);
  }

  [DllImport ("user32.dll")]
  private static extern bool ScreenToClient (IntPtr hWnd, ref Point p);

  private static Point PointToClientDe (IntPtr janela, Point tela)
  {
    ScreenToClient (janela, ref tela);
    return tela;
  }
}
