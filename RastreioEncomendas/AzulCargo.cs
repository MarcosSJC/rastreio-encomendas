using System.Net;
using System.Text.RegularExpressions;

namespace RastreioEncomendas;

/// <summary>
///     Azul Cargo Express pelo número do pedido da loja (ex.: pedido da Samsung levado pela Azul).
///     A página pública edi.onlineapp.com.br/Rastreio?pedido=… (sistema da própria Azul) traz o AWB e os eventos;
///     ela só informa a data de cada evento, sem a hora.
/// </summary>
internal static class AzulCargo
{
  internal const string Transportadora = "Azul Cargo";

  private static readonly HttpClient Http = CriarCliente ();

  private const string SmartKargo = "https://azulcargoexpress.smartkargo.com/FrmAWBTracking.aspx";

  private static HttpClient CriarCliente (HttpMessageHandler? h = null)
  {
    var c = h is null ? new HttpClient () : new HttpClient (h);
    c.Timeout = TimeSpan.FromSeconds (30);
    c.DefaultRequestHeaders.UserAgent.ParseAdd ("Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
    return c;
  }

  internal static string Pagina (string pedido) => "https://edi.onlineapp.com.br/Rastreio?pedido=" + Uri.EscapeDataString (pedido);

  /// <summary>Número que pode ser pedido levado pela Azul (só dígitos).</summary>
  internal static bool PodeSer (string codigo) => Regex.IsMatch (codigo, @"^\d{6,14}$");

  internal static bool Entregue (string descricao) => Regex.IsMatch (descricao, @"^(Entregue|Entrega realizada|Delivered)", RegexOptions.IgnoreCase);

  /// <summary>AWB e eventos (mais novo primeiro); lança se o pedido não existe na Azul.</summary>
  internal static async Task<(string? Awb, List<Evento> Eventos)> ConsultarAsync (string pedido)
  {
    var html = await Http.GetStringAsync (Pagina (pedido));
    if (html.Contains ("Nenhum resultado encontrado", StringComparison.OrdinalIgnoreCase))
      throw new InvalidOperationException ("Pedido não encontrado na Azul Cargo.");
    var awb = Regex.Match (html, @"AWB:\s*([\d-]+)") is { Success: true } m ? m.Groups[1].Value : null;
    var eventos = new List<Evento> ();
    var cidades = new Dictionary<string, string> (StringComparer.OrdinalIgnoreCase);
    var n = 0;
    foreach (Match linha in Regex.Matches (html, @"<tr>(.*?)</tr>", RegexOptions.Singleline))
    {
      var cel = Regex.Matches (linha.Groups[1].Value, @"<td[^>]*>(.*?)</td>", RegexOptions.Singleline)
          .Select (c => Limpar (c.Groups[1].Value)).ToList ();
      // Código, Descrição, Data, Unidade, Cidade, Estado
      if (cel.Count < 6 || !DateTime.TryParseExact (cel[2], "dd/MM/yyyy", null, System.Globalization.DateTimeStyles.None, out var dia))
        continue;
      var desc = Traduzir (cel[0], cel[1]);
      var local = string.Join (" ", new[] { cel[4], cel[5] }.Where (x => x.Length > 0));
      if (cel[3].Length > 0 && local.Length > 0)
        cidades[cel[3]] = local;
      // Sem hora: segundos só para manter a ordem da página dentro do mesmo dia.
      eventos.Add (new Evento (dia.AddSeconds (n++), local.Length > 0 ? $"{desc} - {local}" : desc, SemHora: true));
    }
    // Saídas e chegadas do transporte (caminhão ou avião) com hora, pelo sistema de carga da Azul.
    if (awb is not null)
      try
      {
        eventos.AddRange (await TransportesAsync (awb, cidades));
      }
      catch
      {
        // sem os horários: fica só o que a página do pedido mostra
      }
    return (awb, eventos.OrderByDescending (e => e.Quando).ToList ());
  }

  /// <summary>
  ///     "Status History" do SmartKargo pelo AWB (577-XXXXXXXX): Departed/Arrived com o número do transporte e a
  ///     hora da programação dele. Número terminado em "T" é caminhão (a Azul numera caminhões como voos).
  /// </summary>
  private static async Task<List<Evento>> TransportesAsync (string awb, Dictionary<string, string> cidades)
  {
    var partes = awb.Split ('-');
    if (partes.Length != 2)
      return new ();
    using var handler = new HttpClientHandler { CookieContainer = new CookieContainer () };
    using var http = CriarCliente (handler);
    var pagina = await http.GetStringAsync (SmartKargo);
    var campos = new Dictionary<string, string> ();
    foreach (Match m in Regex.Matches (pagina, @"<input[^>]*type=""hidden""[^>]*>", RegexOptions.IgnoreCase))
      if (Regex.Match (m.Value, @"name=""([^""]+)""") is { Success: true } nome)
        campos[nome.Groups[1].Value] = WebUtility.HtmlDecode (Regex.Match (m.Value, @"value=""([^""]*)""").Groups[1].Value);
    campos["txtPrefix"] = partes[0];
    campos["TextBoxAWBno"] = partes[1];
    campos["ButtonGO"] = "Track";
    using var resp = await http.PostAsync (SmartKargo, new FormUrlEncodedContent (campos));
    var html = await resp.Content.ReadAsStringAsync ();
    var tabela = Regex.Match (html, @"id=""GridViewAwbTracking"".*?</table>", RegexOptions.Singleline).Value;
    var eventos = new List<Evento> ();
    foreach (Match linha in Regex.Matches (tabela, @"<tr[^>]*newstyle-tr[^>]*>(.*?)</tr>", RegexOptions.Singleline))
    {
      // Station, Milestone, Pcs, Weight, Flight#, Flight Date, Org, Dest, ULD
      var cel = Regex.Matches (linha.Groups[1].Value, @"<td[^>]*>(.*?)</td>", RegexOptions.Singleline)
          .Select (c => Limpar (c.Groups[1].Value)).ToList ();
      if (cel.Count < 6 || !DateTime.TryParseExact (cel[5], "dd/MM/yyyy HH:mm", null, System.Globalization.DateTimeStyles.None, out var quando))
        continue;
      var lugar = cidades.TryGetValue (cel[0], out var c) ? c : cel[0];
      var caminhao = cel[4].EndsWith ('T');
      var tipo = caminhao ? "caminhão" : "voo";
      var texto = cel[1].ToLowerInvariant () switch
      {
        "departed" => $"Saiu de {lugar}",
        "arrived" => $"Chegou em {lugar}",
        _ => $"{cel[1]} - {lugar}"
      };
      eventos.Add (new Evento (quando, $"{texto} ({tipo} {cel[4]}, horário programado)"));
    }
    return eventos;
  }

  /// <summary>Códigos em inglês da aviação → português (os numerados já vêm em português).</summary>
  private static string Traduzir (string codigo, string descricao) => codigo.ToUpperInvariant () switch
  {
    "BKD" => "Reserva feita (Booked)",
    "ATM" => "Incluído no manifesto de carga",
    "DLV" => "Entregue",
    _ => descricao
  };

  private static string Limpar (string s) =>
      Regex.Replace (WebUtility.HtmlDecode (Regex.Replace (s, "<[^>]+>", " ")), @"\s+", " ").Trim ();
}
