using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace RastreioEncomendas;

/// <summary>
///     Correios pelo código de rastreio (ex.: AB123456789BR). O site dos Correios pede verificação anti-robô a cada
///     consulta; quem consulta aqui é a API do PacoteVício, com a chave da conta da própria pessoa. O plano grátis
///     tem 1.000 consultas por mês (por isso cada código é consultado no máximo de hora em hora) e exige mostrar o
///     crédito deles: o evento "Rastreio fornecido por…" que vem na resposta e um link abaixo do histórico.
/// </summary>
internal static class Correios
{
  internal const string Transportadora = "Correios";
  internal const string PaginaCadastro = "https://painel.pacotevicio.dev";
  internal const string PaginaCredito = "https://pacotevicio.dev";

  /// <summary>Intervalo mínimo entre consultas do mesmo código.</summary>
  internal static readonly TimeSpan Intervalo = TimeSpan.FromMinutes (55);

  private static readonly HttpClient Http = new () { Timeout = TimeSpan.FromSeconds (35) };

  /// <summary>Chave do PacoteVício protegida pelo Windows (vem das configurações).</summary>
  internal static string ChaveProtegida = "";

  /// <summary>Código no padrão dos Correios: 2 letras, 9 números, 2 letras.</summary>
  internal static bool EhCodigo (string codigo) => Regex.IsMatch (codigo, @"^[A-Z]{2}\d{9}[A-Z]{2}$");

  internal static string Proteger (string chave) =>
      Convert.ToBase64String (ProtectedData.Protect (Encoding.UTF8.GetBytes (chave), null, DataProtectionScope.CurrentUser));

  /// <summary>A chave guardada; se não houver, o erro diz onde conectar.</summary>
  internal static string Chave ()
  {
    try
    {
      if (ChaveProtegida.Length > 0)
        return Encoding.UTF8.GetString (ProtectedData.Unprotect (Convert.FromBase64String (ChaveProtegida), null, DataProtectionScope.CurrentUser));
    }
    catch (Exception e) when (e is CryptographicException or FormatException)
    {
      // chave de outro PC/usuário: pede de novo
    }
    throw new InvalidOperationException ("Correios: conecte o PacoteVício em Conexões → Transportadoras.");
  }

  /// <summary>Confere a chave sem gastar consulta (um código inválido não é cobrado).</summary>
  internal static async Task ConferirChaveAsync (string chave)
  {
    using var resp = await PedirAsync (chave, "X");
    var erro = await CodigoDoErroAsync (resp);
    if (resp.IsSuccessStatusCode || erro is "invalid_tracking_code" or "courier_not_detected")
      return;
    throw Falha (resp, erro);
  }

  internal static async Task<(List<Evento> Eventos, bool Entregue)> ConsultarAsync (string codigo)
  {
    using var resp = await PedirAsync (Chave (), codigo);
    if (!resp.IsSuccessStatusCode)
      throw Falha (resp, await CodigoDoErroAsync (resp));

    using var doc = JsonDocument.Parse (await resp.Content.ReadAsStringAsync ());
    var raiz = doc.RootElement;
    var eventos = new List<Evento> ();
    if (raiz.TryGetProperty ("events", out var lista) && lista.ValueKind == JsonValueKind.Array)
      foreach (var e in lista.EnumerateArray ())
      {
        if (!DateTimeOffset.TryParse (Texto (e, "timestamp"), System.Globalization.CultureInfo.InvariantCulture,
                System.Globalization.DateTimeStyles.None, out var quando))
          continue;
        var texto = Texto (e, "description");
        if (e.TryGetProperty ("location", out var l) && l.ValueKind == JsonValueKind.Object)
        {
          var local = string.Join (" ", new[] { Texto (l, "city"), Texto (l, "state") }.Where (x => x.Length > 0));
          if (local.Length > 0 && !texto.Contains (local, StringComparison.OrdinalIgnoreCase))
            texto += " - " + local;
        }
        if (texto.Length > 0)
          eventos.Add (new Evento (quando.LocalDateTime, texto));
      }
    var entregue = Texto (raiz, "status") == "delivered" || Texto (raiz, "delivered_at").Length > 0;
    return (eventos.OrderByDescending (e => e.Quando).ToList (), entregue);
  }

  private static async Task<HttpResponseMessage> PedirAsync (string chave, string codigo)
  {
    using var pedido = new HttpRequestMessage (HttpMethod.Get,
        "https://api.pacotevicio.dev/v1/track/correios/" + Uri.EscapeDataString (codigo));
    if (!pedido.Headers.TryAddWithoutValidation ("X-API-Key", chave))
      throw new InvalidOperationException ("Chave do PacoteVício inválida.");
    return await Http.SendAsync (pedido);
  }

  private static async Task<string> CodigoDoErroAsync (HttpResponseMessage resp)
  {
    if (resp.IsSuccessStatusCode)
      return "";
    try
    {
      using var doc = JsonDocument.Parse (await resp.Content.ReadAsStringAsync ());
      return doc.RootElement.TryGetProperty ("error", out var e) ? Texto (e, "code") : "";
    }
    catch (JsonException)
    {
      return "";
    }
  }

  private static Exception Falha (HttpResponseMessage resp, string erro) => erro switch
  {
    "tracking_not_found" => new InvalidOperationException ("Os Correios ainda não têm informação desse código."),
    "phone_verification_required" => new InvalidOperationException ("PacoteVício: confirme o telefone na sua conta."),
    "quota_exceeded" => new InvalidOperationException ("Acabaram as consultas do mês no PacoteVício."),
    "missing_api_key" or "invalid_api_key" => new InvalidOperationException ("O PacoteVício recusou a chave."),
    _ => new HttpRequestException ($"PacoteVício respondeu {(int)resp.StatusCode}.")
  };

  private static string Texto (JsonElement e, string nome) =>
      e.ValueKind == JsonValueKind.Object && e.TryGetProperty (nome, out var v) && v.ValueKind == JsonValueKind.String
          ? Regex.Replace (v.GetString () ?? "", @"\s+", " ").Trim ()
          : "";
}
