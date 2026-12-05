using System.Net.Http;
using System.Text.Json;

namespace RastreioEncomendas;

/// <summary>Consulta o rastreio da SPX (Shopee Xpress) Brasil pelo site público spx.com.br.</summary>
internal static class Shopee
{
  private static readonly HttpClient Http = CriarCliente ();

  private static HttpClient CriarCliente ()
  {
    var c = new HttpClient { Timeout = TimeSpan.FromSeconds (20) };
    c.DefaultRequestHeaders.UserAgent.ParseAdd ("Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
    return c;
  }

  public static async Task<List<Evento>> ConsultarAsync (string codigo)
  {
    var url = "https://spx.com.br/shipment/order/open/order/get_order_info?spx_tn="
              + Uri.EscapeDataString (codigo) + "&language_code=pt";
    using var resp = await Http.GetAsync (url);
    resp.EnsureSuccessStatusCode ();
    using var doc = JsonDocument.Parse (await resp.Content.ReadAsStringAsync ());

    var raiz = doc.RootElement;
    if (!raiz.TryGetProperty ("data", out var data)
        || !data.TryGetProperty ("sls_tracking_info", out var info)
        || !info.TryGetProperty ("records", out var registros)
        || registros.ValueKind != JsonValueKind.Array)
      throw new InvalidOperationException ("Código não encontrado na Shopee.");

    var eventos = new List<Evento> ();
    foreach (var r in registros.EnumerateArray ())
    {
      // A SPX manda também eventos internos (em inglês ou repetidos); mostramos só os que ela exibe ao comprador.
      var flag = r.TryGetProperty ("display_flag", out var f) ? f.GetInt32 () : 1;
      var flag2 = r.TryGetProperty ("display_flag_v2", out var f2) ? f2.GetInt32 () : 0;
      if (flag != 1 && flag2 != 9)
        continue;

      var texto = (r.TryGetProperty ("buyer_description", out var b) ? b.GetString () : null)
                  ?? (r.TryGetProperty ("description", out var d) ? d.GetString () : null) ?? "";
      texto = LimparTexto (texto);
      var quando = DateTimeOffset.FromUnixTimeSeconds (r.GetProperty ("actual_time").GetInt64 ()).LocalDateTime;

      if (eventos.Count > 0 && eventos[^1].Descricao == texto)
        continue; // repetido
      eventos.Add (new Evento (quando, texto));
    }

    if (eventos.Count == 0)
      throw new InvalidOperationException ("Código não encontrado na Shopee.");
    return eventos; // mais recente primeiro
  }

  private static string LimparTexto (string s)
  {
    s = s.Trim ().Replace ("centro de :", "centro de").Replace ("logístico:", "logístico: ");
    while (s.Contains ("  "))
      s = s.Replace ("  ", " ");
    return s;
  }
}
