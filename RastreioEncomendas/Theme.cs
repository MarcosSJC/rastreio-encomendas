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
  /// <summary>Fundo das linhas alternadas nas listas (cinza claro).</summary>
  internal static readonly Color Zebra = ColorTranslator.FromHtml ("#E1E1E1");
  /// <summary>Fundo das encomendas com aviso ainda não lido.</summary>
  internal static readonly Color Novidade = ColorTranslator.FromHtml ("#FFE9A8");

  /// <summary>Faixa com os títulos das colunas (cinza um pouco mais escuro que as linhas).</summary>
  internal static readonly Color Cabecalho = ColorTranslator.FromHtml ("#CDD0D6");
  internal static readonly Color CabecalhoDivisoria = ColorTranslator.FromHtml ("#AEB2B9");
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

  internal static readonly Color UncheckedBorder = ColorTranslator.FromHtml ("#8A9BB0");

  /// <summary>
  ///     Brush for the window gradient, positioned in <paramref name="surface" />'s coordinates so that every
  ///     control paints the same continuous gradient as its form.
  /// </summary>
  internal static System.Drawing.Drawing2D.LinearGradientBrush GradientBrushFor (Control surface)
  {
    var form = surface.FindForm () ?? (surface as Form);
    var rect = form is null
        ? surface.ClientRectangle
        : new Rectangle (surface.PointToClient (form.PointToScreen (Point.Empty)), form.ClientSize);
    if (rect.Width <= 0 || rect.Height <= 0)
      rect = new Rectangle (0, 0, 1, 1);
    return new System.Drawing.Drawing2D.LinearGradientBrush (rect, GradientTop, GradientBottom, 70f);
  }

  /// <summary>Paints the gradient as a form's background.</summary>
  internal static void PaintFormBackground (Form form, Graphics g)
  {
    using var brush = GradientBrushFor (form);
    g.FillRectangle (brush, form.ClientRectangle);
  }

  /// <summary>
  ///     Makes containers, labels and toggles see-through so the form's gradient shows behind them.
  /// </summary>
  internal static void MakeTransparent (params Control[] controls)
  {
    foreach (var c in controls)
      c.BackColor = Color.Transparent;
  }

  /// <summary>
  ///     Draws the check box / radio button glyph in the palette colors, on top of the standard one.
  ///     <paramref name="accent" /> fills the checked state, <paramref name="mark" /> is the tick color,
  ///     <paramref name="border" /> / <paramref name="fill" /> are used when unchecked.
  /// </summary>
  internal static void StyleToggle (ButtonBase toggle, Color accent, Color mark, Color border, Color fill)
  {
    toggle.Paint += (_, e) => PaintGlyph (toggle, e.Graphics, accent, mark, border, fill);
    if (toggle is CheckBox cb)
      cb.CheckedChanged += (_, _) => cb.Invalidate ();
    else if (toggle is RadioButton rb)
      rb.CheckedChanged += (_, _) => rb.Invalidate ();
  }

  private static void PaintGlyph (ButtonBase toggle, Graphics g, Color accent, Color mark, Color border, Color fill)
  {
    var isRadio = toggle is RadioButton;
    var isChecked = toggle is CheckBox cb ? cb.Checked : ((RadioButton)toggle).Checked;

    var glyph = isRadio
        ? RadioButtonRenderer.GetGlyphSize (g, System.Windows.Forms.VisualStyles.RadioButtonState.UncheckedNormal)
        : CheckBoxRenderer.GetGlyphSize (g, System.Windows.Forms.VisualStyles.CheckBoxState.UncheckedNormal);
    var s = glyph.Width;
    var rect = new Rectangle (0, (toggle.Height - s) / 2, s, s);

    // Hide the standard glyph with whatever is behind it (solid color or the form gradient).
    var cover = Rectangle.Inflate (rect, 2, 2);
    var solid = toggle.BackColor.A == 255 ? toggle.BackColor
        : toggle.Parent is { BackColor.A: 255 } parent ? parent.BackColor
        : Color.Empty;
    if (solid != Color.Empty)
    {
      using var bg = new SolidBrush (solid);
      g.FillRectangle (bg, cover);
    }
    else
    {
      using var bg = GradientBrushFor (toggle);
      g.FillRectangle (bg, cover);
    }

    g.SmoothingMode = System.Drawing.Drawing2D.SmoothingMode.AntiAlias;
    var box = new RectangleF (rect.X + 0.5f, rect.Y + 0.5f, s - 1.5f, s - 1.5f);
    var stroke = Math.Max (1.5f, s / 9f);

    if (isRadio)
    {
      using var ring = new Pen (isChecked ? accent : border, stroke);
      using var inside = new SolidBrush (fill);
      g.FillEllipse (inside, box);
      g.DrawEllipse (ring, RectangleF.Inflate (box, -stroke / 2, -stroke / 2));
      if (isChecked)
      {
        var d = s * 0.5f;
        using var dot = new SolidBrush (accent);
        g.FillEllipse (dot, box.X + (box.Width - d) / 2, box.Y + (box.Height - d) / 2, d, d);
      }
      return;
    }

    using var path = RoundedRect (box, s / 5f);
    if (isChecked)
    {
      using var b = new SolidBrush (accent);
      g.FillPath (b, path);
      using var tick = new Pen (mark, Math.Max (2f, s / 7f))
      {
        StartCap = System.Drawing.Drawing2D.LineCap.Round,
        EndCap = System.Drawing.Drawing2D.LineCap.Round,
        LineJoin = System.Drawing.Drawing2D.LineJoin.Round
      };
      g.DrawLines (tick, new[]
      {
        new PointF (box.X + box.Width * 0.22f, box.Y + box.Height * 0.52f),
        new PointF (box.X + box.Width * 0.42f, box.Y + box.Height * 0.72f),
        new PointF (box.X + box.Width * 0.78f, box.Y + box.Height * 0.30f)
      });
    }
    else
    {
      using var b = new SolidBrush (fill);
      g.FillPath (b, path);
      using var p = new Pen (border, stroke);
      using var inner = RoundedRect (RectangleF.Inflate (box, -stroke / 2, -stroke / 2), s / 6f);
      g.DrawPath (p, inner);
    }
  }

  private static System.Drawing.Drawing2D.GraphicsPath RoundedRect (RectangleF r, float radius)
  {
    var d = radius * 2;
    var p = new System.Drawing.Drawing2D.GraphicsPath ();
    p.AddArc (r.X, r.Y, d, d, 180, 90);
    p.AddArc (r.Right - d, r.Y, d, d, 270, 90);
    p.AddArc (r.Right - d, r.Bottom - d, d, d, 0, 90);
    p.AddArc (r.X, r.Bottom - d, d, d, 90, 90);
    p.CloseFigure ();
    return p;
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
