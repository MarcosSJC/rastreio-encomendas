using System.Drawing.Drawing2D;
using System.Runtime.InteropServices;

namespace RastreioEncomendas;

/// <summary>Mesma paleta do Sempre Online: roxo #6200EE / #3700B3, verde-água #03DAC5, fundo degradê.</summary>
internal static class Theme
{
  internal static readonly Color Primary = ColorTranslator.FromHtml ("#6200EE");
  internal static readonly Color PrimaryVariant = ColorTranslator.FromHtml ("#3700B3");
  internal static readonly Color Secondary = ColorTranslator.FromHtml ("#03DAC5");
  internal static readonly Color SecondaryDark = ColorTranslator.FromHtml ("#00A896");
  internal static readonly Color OnSurface = ColorTranslator.FromHtml ("#212121");
  internal static readonly Color Muted = ColorTranslator.FromHtml ("#5F6B7A");
  internal static readonly Color Delivered = ColorTranslator.FromHtml ("#00897B");
  internal static readonly Color Error = ColorTranslator.FromHtml ("#C62828");
  internal static readonly Color GradientTop = ColorTranslator.FromHtml ("#FBFDFF");
  internal static readonly Color GradientBottom = ColorTranslator.FromHtml ("#CFDEEF");

  [DllImport ("dwmapi.dll")]
  private static extern int DwmSetWindowAttribute (IntPtr hwnd, int attribute, ref int value, int size);

  private static int ToColorRef (Color c) => c.R | (c.G << 8) | (c.B << 16);

  /// <summary>Pinta a barra de título (Windows 11).</summary>
  internal static void ApplyTitleBar (Form form)
  {
    var caption = ToColorRef (PrimaryVariant);
    var text = ToColorRef (Color.White);
    _ = DwmSetWindowAttribute (form.Handle, 35, ref caption, sizeof (int));
    _ = DwmSetWindowAttribute (form.Handle, 34, ref caption, sizeof (int));
    _ = DwmSetWindowAttribute (form.Handle, 36, ref text, sizeof (int));
  }

  internal static void PaintGradient (Graphics g, Rectangle r)
  {
    if (r.Width <= 0 || r.Height <= 0)
      return;
    using var brush = new LinearGradientBrush (r, GradientTop, GradientBottom, 70f);
    g.FillRectangle (brush, r);
  }

  internal static void StyleAccentButton (Button b)
  {
    b.FlatStyle = FlatStyle.Flat;
    b.FlatAppearance.BorderSize = 0;
    b.FlatAppearance.MouseOverBackColor = ControlPaint.Light (Secondary, 0.3f);
    b.FlatAppearance.MouseDownBackColor = ControlPaint.Dark (Secondary, 0.1f);
    b.BackColor = Secondary;
    b.ForeColor = Color.Black;
    b.UseVisualStyleBackColor = false;
    b.Cursor = Cursors.Hand;
  }

  internal static void StylePrimaryButton (Button b)
  {
    b.FlatStyle = FlatStyle.Flat;
    b.FlatAppearance.BorderSize = 0;
    b.FlatAppearance.MouseOverBackColor = ControlPaint.Light (Primary, 0.2f);
    b.FlatAppearance.MouseDownBackColor = PrimaryVariant;
    b.BackColor = Primary;
    b.ForeColor = Color.White;
    b.UseVisualStyleBackColor = false;
    b.Cursor = Cursors.Hand;
  }

  internal static void StyleOutlineButton (Button b)
  {
    b.FlatStyle = FlatStyle.Flat;
    b.FlatAppearance.BorderColor = Primary;
    b.FlatAppearance.BorderSize = 1;
    b.FlatAppearance.MouseOverBackColor = ColorTranslator.FromHtml ("#EDE3FD");
    b.BackColor = Color.White;
    b.ForeColor = Primary;
    b.UseVisualStyleBackColor = false;
    b.Cursor = Cursors.Hand;
  }
}
