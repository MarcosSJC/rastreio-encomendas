using System.Drawing.Drawing2D;

namespace RastreioEncomendas;

/// <summary>Selos (logos simplificados) de cada loja, desenhados nas cores da marca.</summary>
internal static class Lojas
{
  private sealed record Selo (Color Fundo, Color Texto, string Sigla);

  private static readonly Dictionary<string, Selo> Selos = new (StringComparer.OrdinalIgnoreCase)
  {
    ["Shopee"] = new (Color.FromArgb (0xEE, 0x4D, 0x2D), Color.White, "S"),
    [MercadoLivre.Transportadora] = new (Color.FromArgb (0xFF, 0xE6, 0x00), Color.FromArgb (0x2D, 0x32, 0x77), "ML"),
    [Rastreae.Transportadora] = new (Color.FromArgb (0xF2, 0x65, 0x22), Color.White, "R"),
    [Samsung.Transportadora] = new (Color.FromArgb (0x14, 0x28, 0xA0), Color.White, "S"),
    [AzulCargo.Transportadora] = new (Color.FromArgb (0x00, 0x2F, 0x87), Color.White, "A"),
    ["Correios"] = new (Color.FromArgb (0xFF, 0xD4, 0x00), Color.FromArgb (0x00, 0x4B, 0x8D), "C"),
    ["AliExpress"] = new (Color.FromArgb (0xE6, 0x2E, 0x04), Color.White, "A"),
    ["Amazon"] = new (Color.FromArgb (0x23, 0x2F, 0x3E), Color.FromArgb (0xFF, 0x99, 0x00), "a"),
    [Ultrafarma.Transportadora] = new (Color.FromArgb (0x00, 0x4B, 0x9B), Color.FromArgb (0xFF, 0xD1, 0x00), "U"),
  };

  /// <summary>Logos oficiais (ícones dos sites das lojas), guardados dentro do exe.</summary>
  private static readonly Dictionary<string, string> Recursos = new (StringComparer.OrdinalIgnoreCase)
  {
    ["Shopee"] = "Logo.Shopee.png",
    [MercadoLivre.Transportadora] = "Logo.MercadoLivre.png",
    [Ultrafarma.Transportadora] = "Logo.Ultrafarma.png",
    [Samsung.Transportadora] = "Logo.Samsung.png",
    [AzulCargo.Transportadora] = "Logo.Azul.png",
    ["Amazon"] = "Logo.Amazon.png",
    [Correios.Transportadora] = "Logo.Correios.png",
    [Rastreae.Transportadora] = "Logo.Rastreae.png",
  };

  private static readonly Dictionary<string, Image?> Logos = new (StringComparer.OrdinalIgnoreCase);

  private static Image? Logo (string loja)
  {
    if (Logos.TryGetValue (loja, out var img))
      return img;
    img = null;
    if (Recursos.TryGetValue (loja, out var nome)
        && typeof (Lojas).Assembly.GetManifestResourceStream (nome) is { } fluxo)
      using (fluxo)
        img = new Bitmap (Image.FromStream (fluxo));
    return Logos[loja] = img;
  }

  internal static void DesenharSelo (Graphics g, string loja, Rectangle r)
  {
    if (Logo (loja) is { } logo)
    {
      // Mantém a proporção do logo dentro do quadrado.
      var escala = Math.Min ((float)r.Width / logo.Width, (float)r.Height / logo.Height);
      var w = (int)Math.Round (logo.Width * escala);
      var h = (int)Math.Round (logo.Height * escala);
      var (interp, pixel) = (g.InterpolationMode, g.PixelOffsetMode);
      g.InterpolationMode = InterpolationMode.HighQualityBicubic;
      g.PixelOffsetMode = PixelOffsetMode.HighQuality;
      g.DrawImage (logo, new Rectangle (r.X + (r.Width - w) / 2, r.Y + (r.Height - h) / 2, w, h));
      (g.InterpolationMode, g.PixelOffsetMode) = (interp, pixel);
      return;
    }
    var selo = Selos.TryGetValue (loja, out var s)
        ? s
        : new Selo (Theme.Primary, Color.White, loja.Length > 0 ? loja[..1].ToUpperInvariant () : "?");
    var modo = g.SmoothingMode;
    g.SmoothingMode = SmoothingMode.AntiAlias;
    using (var caminho = Arredondado (r, Math.Max (3, r.Height / 4)))
    using (var fundo = new SolidBrush (selo.Fundo))
      g.FillPath (fundo, caminho);
    g.SmoothingMode = modo;
    using var fonte = new Font ("Segoe UI", r.Height * (selo.Sigla.Length > 1 ? 0.36f : 0.5f), FontStyle.Bold, GraphicsUnit.Pixel);
    TextRenderer.DrawText (g, selo.Sigla, fonte, r, selo.Texto,
        TextFormatFlags.HorizontalCenter | TextFormatFlags.VerticalCenter | TextFormatFlags.NoPadding | TextFormatFlags.NoPrefix);
  }

  private static GraphicsPath Arredondado (Rectangle r, int raio)
  {
    var d = raio * 2;
    var p = new GraphicsPath ();
    p.AddArc (r.X, r.Y, d, d, 180, 90);
    p.AddArc (r.Right - d, r.Y, d, d, 270, 90);
    p.AddArc (r.Right - d, r.Bottom - d, d, d, 0, 90);
    p.AddArc (r.X, r.Bottom - d, d, d, 90, 90);
    p.CloseFigure ();
    return p;
  }
}
