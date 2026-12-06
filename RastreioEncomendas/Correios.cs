using System.Net.Http.Json;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace RastreioEncomendas;

/// <summary>
///     Correios pelo código de rastreio (ex.: AB123456789BR). O site dos Correios pede verificação anti-robô a cada
///     consulta; quem consulta aqui é o Melhor Rastreio (o mesmo serviço público que o site deles usa), sem chave.
/// </summary>
internal static class Correios
{
  internal const string Transportadora = "Correios";

  private static readonly HttpClient Http = new () { Timeout = TimeSpan.FromSeconds (25) };

  private const string Api = "https://api.melhorrastreio.com.br/graphql";

  private const string Consulta = """
    mutation searchParcel ($tracker: TrackerSearchInput!) {
      result: searchParcel (tracker: $tracker) {
        trackingEvents { createdAt title description to from location { city state } }
      }
    }
    """;

  /// <summary>Código no padrão dos Correios: 2 letras, 9 números, 2 letras.</summary>
  internal static bool EhCodigo (string codigo) => Regex.IsMatch (codigo, @"^[A-Z]{2}\d{9}[A-Z]{2}$");

  internal static bool Entregue (string descricao) =>
      Regex.IsMatch (descricao, @"^(Objeto entregue|Entregue)", RegexOptions.IgnoreCase);

  internal static async Task<List<Evento>> ConsultarAsync (string codigo)
  {
    using var resp = await Http.PostAsJsonAsync (Api, new
    {
      query = Consulta,
      variables = new { tracker = new { trackingCode = codigo, type = "correios" } }
    });
    resp.EnsureSuccessStatusCode ();
    using var doc = JsonDocument.Parse (await resp.Content.ReadAsStringAsync ());
    if (!doc.RootElement.TryGetProperty ("data", out var data) || data.ValueKind != JsonValueKind.Object
        || !data.TryGetProperty ("result", out var r) || r.ValueKind != JsonValueKind.Object)
      throw new InvalidOperationException ("Código não encontrado nos Correios.");

    var eventos = new List<Evento> ();
    foreach (var e in r.GetProperty ("trackingEvents").EnumerateArray ())
    {
      if (!DateTime.TryParse (Texto (e, "createdAt"), null, System.Globalization.DateTimeStyles.AdjustToUniversal, out var utc))
        continue;
      var titulo = Texto (e, "title");
      var detalhe = Texto (e, "description");
      var texto = titulo.Length > 0 ? titulo : detalhe;
      if (detalhe.Length > 0 && !detalhe.Equals (titulo, StringComparison.OrdinalIgnoreCase))
        texto += " — " + detalhe;
      if (e.TryGetProperty ("location", out var l) && l.ValueKind == JsonValueKind.Object)
      {
        var local = string.Join (" ", new[] { Texto (l, "city"), Texto (l, "state") }.Where (x => x.Length > 0));
        if (local.Length > 0 && !texto.Contains (local, StringComparison.OrdinalIgnoreCase))
          texto += " - " + local;
      }
      if (texto.Length > 0)
        eventos.Add (new Evento (DateTime.SpecifyKind (utc, DateTimeKind.Utc).ToLocalTime (), texto));
    }
    return eventos.OrderByDescending (e => e.Quando).ToList ();
  }

  private static string Texto (JsonElement e, string nome) =>
      e.TryGetProperty (nome, out var v) && v.ValueKind == JsonValueKind.String ? Regex.Replace (v.GetString () ?? "", @"\s+", " ").Trim () : "";
}
