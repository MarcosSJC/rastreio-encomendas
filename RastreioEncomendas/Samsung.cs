using System.Globalization;
using System.Net.Http;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace RastreioEncomendas;

/// <summary>Resultado de uma consulta na loja Samsung.</summary>
internal sealed record ConsultaSamsung (List<Evento> Eventos, string? Codigo, string? Produto, bool Entregue, DateTime? Previsao);

/// <summary>
///     Rastreio dos pedidos da loja Samsung (link "Acompanhe seu pedido" do e-mail, em plusla.samsungscl.com).
///     O link traz o pedido no parâmetro TRACKING_NO; a página consulta a mesma API usada aqui.
/// </summary>
internal static class Samsung
{
  internal const string Transportadora = "Samsung";

  /// <summary>"Meus pedidos" da loja Samsung (conta Samsung).</summary>
  internal const string PaginaPedidos = "https://shop.samsung.com/br/account#/orders";

  /// <summary>
  ///     A loja abre /account e só depois manda para o login (pela própria página): a conexão começa no login
  ///     e termina quando volta para /account.
  /// </summary>
  internal const string PaginaLogin = "https://shop.samsung.com/br/login?returnUrl=%2Fbr%2Faccount%23%2Forders";

  internal static bool NosPedidos (Uri u) =>
      u.Host.Equals ("shop.samsung.com", StringComparison.OrdinalIgnoreCase)
      && u.AbsolutePath.StartsWith ("/br/account", StringComparison.OrdinalIgnoreCase);
  private const string Api = "https://plusla.samsungscl.com/cello/tms/integration/json/TMS_PEXT_EX_0029";
  private const string Pagina = "https://plusla.samsungscl.com/cello/tms/html/tms/prime/ext/TmsTrackAndTraceBrExt.html?TRACKING_NO=";

  private static readonly HttpClient Http = CriarCliente ();

  private static HttpClient CriarCliente ()
  {
    var c = new HttpClient { Timeout = TimeSpan.FromSeconds (30) };
    c.DefaultRequestHeaders.UserAgent.ParseAdd ("Mozilla/5.0 (Windows NT 10.0; Win64; x64)");
    return c;
  }

  /// <summary>Tira a chave do pedido de um link de rastreio da Samsung, ou <c>null</c> se não for um.</summary>
  internal static string? ChaveDoLink (string texto)
  {
    if (!texto.Contains ("samsungscl.com", StringComparison.OrdinalIgnoreCase))
      return null;
    var m = Regex.Match (texto, @"TRACKING_NO=([^&\s#]+)", RegexOptions.IgnoreCase);
    return m.Success ? Uri.UnescapeDataString (m.Groups[1].Value) : null;
  }

  /// <summary>
  ///     Página de rastreio do pedido. A página lê tudo depois do primeiro "=" sem decodificar, então a chave
  ///     (base64, termina em "=") vai do jeito que é — escapada ("%3D") a página não acha o pedido.
  /// </summary>
  internal static string LinkDaChave (string chave) => Pagina + chave;

  public static async Task<ConsultaSamsung> ConsultarAsync (string chave)
  {
    var corpo = JsonSerializer.Serialize (new { shprOrderNo = chave, lssId = "815G" });
    // A API recusa "application/json; charset=utf-8": manda o tipo sem charset.
    var conteudo = new StringContent (corpo, Encoding.UTF8);
    conteudo.Headers.ContentType = new System.Net.Http.Headers.MediaTypeHeaderValue ("application/json");
    using var resp = await Http.PostAsync (Api, conteudo);
    resp.EnsureSuccessStatusCode ();
    using var doc = JsonDocument.Parse (await resp.Content.ReadAsStringAsync ());
    var raiz = doc.RootElement;

    if (Texto (raiz, "errorcode") is { } erro && erro != "0")
      throw new InvalidOperationException (Texto (raiz, "errormsg") ?? "A Samsung não encontrou esse pedido.");

    // Cada etapa (separação, nota fiscal, coleta…) pode ter eventos detalhados dentro dela.
    var eventos = new List<Evento> ();
    var entregue = false;
    if (raiz.TryGetProperty ("events", out var etapas) && etapas.ValueKind == JsonValueKind.Array)
      foreach (var etapa in etapas.EnumerateArray ())
      {
        Adicionar (eventos, etapa);
        if (etapa.TryGetProperty ("events", out var detalhes) && detalhes.ValueKind == JsonValueKind.Array)
          foreach (var d in detalhes.EnumerateArray ())
            Adicionar (eventos, d);
      }
    if (eventos.Count == 0)
      throw new InvalidOperationException ("A Samsung ainda não tem rastreio para esse pedido.");

    eventos = eventos.GroupBy (e => (e.Quando, e.Descricao)).Select (g => g.First ())
        .OrderByDescending (e => e.Quando).ToList ();
    entregue = Regex.IsMatch (eventos[0].Descricao, @"(?<!não )\bentregue\b|entrega realizada", RegexOptions.IgnoreCase);

    // "Previsão de Entrega" + "11/12/2026" (vai para a coluna Previsão de entrega).
    DateTime? previsao = DateTime.TryParseExact (Texto (raiz, "labelStatusOrderDate"), "dd/MM/yyyy",
        CultureInfo.InvariantCulture, DateTimeStyles.None, out var prev) ? prev : null;

    var produto = raiz.TryGetProperty ("itens", out var itens) && itens.ValueKind == JsonValueKind.Array
        ? itens.EnumerateArray ().Select (i => Texto (i, "desc")).FirstOrDefault (t => !string.IsNullOrWhiteSpace (t))
        : null;
    if (produto is not null)
      produto = Regex.Replace (produto, @"\s*-\s*\d+\s+Unidades?\.?\s*$", "", RegexOptions.IgnoreCase).Trim ();

    var codigo = Texto (raiz, "trackingNumber") is { Length: > 0 } t ? t : Texto (raiz, "orderNumber")?.TrimStart ('#');
    return new ConsultaSamsung (eventos, codigo, produto, entregue, previsao);
  }

  private static void Adicionar (List<Evento> eventos, JsonElement e)
  {
    var texto = Texto (e, "label")?.Trim ();
    if (string.IsNullOrEmpty (texto) || LerData (Texto (e, "date")) is not { } quando)
      return; // etapas futuras vêm sem data
    eventos.Add (new Evento (quando, Limpar (texto)));
  }

  /// <summary>"03/12/2026 at 15:21" (às vezes só a data).</summary>
  private static DateTime? LerData (string? s)
  {
    if (string.IsNullOrWhiteSpace (s))
      return null;
    s = s.Replace (" at ", " ").Replace (" às ", " ").Trim ();
    return DateTime.TryParseExact (s, new[] { "dd/MM/yyyy HH:mm", "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy" },
        CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : null;
  }

  /// <summary>Alguns status vêm em MAIÚSCULAS ("CHEGADA UNIDADE ENTREGADORA - GRU Guarulhos SP").</summary>
  private static string Limpar (string s)
  {
    var partes = s.Split (" - ", 2);
    if (partes[0].Length > 3 && partes[0] == partes[0].ToUpperInvariant ())
      partes[0] = char.ToUpper (partes[0][0]) + partes[0][1..].ToLower (new CultureInfo ("pt-BR"));
    return string.Join (" - ", partes);
  }

  private static string? Texto (JsonElement e, string nome) =>
      e.ValueKind == JsonValueKind.Object && e.TryGetProperty (nome, out var v)
          ? v.ValueKind switch
          {
            JsonValueKind.String => v.GetString (),
            JsonValueKind.Number => v.GetRawText (),
            _ => null
          }
          : null;
}
