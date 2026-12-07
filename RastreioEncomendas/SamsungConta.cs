using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Um pedido da conta na loja Samsung (com o rastreio da transportadora, quando já tem).</summary>
internal sealed record PedidoSamsung (
    string Pedido, DateTime? Data, string Status, bool Cancelado, string Titulo,
    string? Rastreio, string? LinkRastreio, List<Evento> Eventos, bool Entregue, DateTime? Previsao);

/// <summary>
///     Lê os pedidos da loja Samsung (plataforma VTEX) com o login guardado pelo navegador interno:
///     a página da conta consulta /api/oms/user/orders (lista) e /api/oms/user/orders/{pedido} (detalhe);
///     o app faz as mesmas consultas de dentro da página.
/// </summary>
internal static class SamsungConta
{
  private const string Base = "https://shop.samsung.com/br";

  /// <summary>Pedidos dos últimos <paramref name="dias" /> dias (e os que <paramref name="manter" /> pedir); <c>null</c> se o login expirou.</summary>
  internal static async Task<List<PedidoSamsung>?> LerAsync (IntPtr janela, int dias, ISet<string> manter)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    ctl.IsVisible = false;
    var web = ctl.CoreWebView2;
    try
    {
      if (!await NavegarAsync (web, Base + "/account"))
        throw new HttpRequestException ("A Samsung não respondeu.");
      var lista = await BuscarAsync (web, "/api/oms/user/orders/?page=1&per_page=20");
      if (lista is null)
        return null;
      using var doc = JsonDocument.Parse (lista);
      if (!doc.RootElement.TryGetProperty ("list", out var itens) || itens.ValueKind != JsonValueKind.Array)
        return null;
      // Ainda logado: guarda os cookies de login renovados (senão somem ao fechar o app e a conta "desconecta").
      await ConexaoForm.GuardarSessaoAsync (web.CookieManager, new Uri (Base));

      var pedidos = new List<PedidoSamsung> ();
      var limite = DateTime.Today.AddDays (-dias);
      foreach (var o in itens.EnumerateArray ())
      {
        var id = Texto (o, "orderId");
        var data = Data (Texto (o, "creationDate"));
        if (id.Length == 0 || (data < limite && !manter.Contains (id)))
          continue;
        var detalhe = await BuscarAsync (web, "/api/oms/user/orders/" + Uri.EscapeDataString (id));
        pedidos.Add (Ler (o, detalhe));
      }
      return pedidos;
    }
    finally
    {
      ctl.Close ();
    }
  }

  private static PedidoSamsung Ler (JsonElement o, string? detalhe)
  {
    var id = Texto (o, "orderId");
    var status = Texto (o, "statusDescription") is { Length: > 0 } sd ? sd : Texto (o, "status");
    var cancelado = Regex.IsMatch (Texto (o, "status"), "cancel", RegexOptions.IgnoreCase);
    var entregue = o.TryGetProperty ("isAllDelivered", out var tudo) && tudo.ValueKind == JsonValueKind.True;
    DateTime? previsao = Data (Texto (o, "ShippingEstimatedDateMax"));
    var titulo = "";
    string? rastreio = null, link = null;
    var eventos = new List<Evento> ();

    if (detalhe is not null)
    {
      using var d = JsonDocument.Parse (detalhe);
      var r = d.RootElement;
      if (r.TryGetProperty ("items", out var itens) && itens.ValueKind == JsonValueKind.Array)
      {
        var nomes = itens.EnumerateArray ().Select (i => Texto (i, "name")).Where (n => n.Length > 0).Distinct ().ToList ();
        titulo = nomes.Count switch { 0 => "", 1 => nomes[0], _ => $"{nomes[0]} (+{nomes.Count - 1})" };
      }
      if (r.TryGetProperty ("packageAttachment", out var pa) && pa.ValueKind == JsonValueKind.Object
          && pa.TryGetProperty ("packages", out var pacotes) && pacotes.ValueKind == JsonValueKind.Array)
        foreach (var p in pacotes.EnumerateArray ())
        {
          rastreio ??= Texto (p, "trackingNumber") is { Length: > 0 } t ? t : null;
          link ??= Texto (p, "trackingUrl") is { Length: > 0 } l ? l : null;
          if (p.TryGetProperty ("courierStatus", out var cs) && cs.ValueKind == JsonValueKind.Object)
          {
            if (cs.TryGetProperty ("finished", out var fim) && fim.ValueKind == JsonValueKind.True)
              entregue = true;
            if (cs.TryGetProperty ("data", out var evs) && evs.ValueKind == JsonValueKind.Array)
              foreach (var e in evs.EnumerateArray ())
                if (Data (Texto (e, "createDate")) is { } quando && Texto (e, "description") is { Length: > 0 } desc)
                {
                  var local = string.Join (" ", new[] { Texto (e, "city"), Texto (e, "state") }.Where (x => x.Length > 0));
                  eventos.Add (new Evento (quando, local.Length > 0 ? $"{desc} - {local}" : desc));
                }
          }
        }
    }
    if (eventos.Count == 0 && status.Length > 0)
      eventos.Add (new Evento (Data (Texto (o, "lastChange")) ?? DateTime.Now, entregue ? "Entregue" : status));
    return new PedidoSamsung (id, Data (Texto (o, "creationDate")), status, cancelado, titulo, rastreio, link,
        eventos.OrderByDescending (e => e.Quando).ToList (), entregue, previsao);
  }

  /// <summary>
  ///     Faz o GET de dentro da página (com o login dela). ExecuteScriptAsync não espera promessas,
  ///     então o resultado fica numa variável da página e é lido depois.
  /// </summary>
  private static async Task<string?> BuscarAsync (CoreWebView2 web, string caminho)
  {
    var chave = "__rastreio" + Guid.NewGuid ().ToString ("N");
    await web.ExecuteScriptAsync ($$"""
      window.{{chave}} = null;
      fetch('{{Base}}{{caminho}}', { credentials: 'include', headers: { 'Accept': 'application/json' } })
        .then(r => r.ok ? r.text() : 'ERRO ' + r.status)
        .then(t => window.{{chave}} = t, e => window.{{chave}} = 'ERRO ' + e);
      """);
    for (var i = 0; i < 60; i++)
    {
      await Task.Delay (300);
      var r = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync ($"window.{chave}"));
      if (r is null)
        continue;
      await web.ExecuteScriptAsync ($"delete window.{chave}");
      if (r.StartsWith ("ERRO ", StringComparison.Ordinal))
        return r is "ERRO 401" or "ERRO 403" ? null : throw new HttpRequestException ("A Samsung respondeu " + r[5..]);
      return r.TrimStart ().StartsWith ('{') ? r : null;
    }
    throw new HttpRequestException ("A Samsung não respondeu.");
  }

  private static DateTime? Data (string s) =>
      DateTime.TryParse (s, CultureInfo.InvariantCulture, DateTimeStyles.AdjustToUniversal | DateTimeStyles.AssumeUniversal, out var d)
          ? DateTime.SpecifyKind (d, DateTimeKind.Utc).ToLocalTime ()
          : null;

  private static string Texto (JsonElement e, string nome) =>
      e.TryGetProperty (nome, out var v) && v.ValueKind == JsonValueKind.String ? Regex.Replace (v.GetString () ?? "", @"\s+", " ").Trim () : "";

  private static async Task<bool> NavegarAsync (CoreWebView2 web, string url)
  {
    var pronto = new TaskCompletionSource<bool> ();
    // A loja troca de página pela própria página (a navegação "falha" com ConnectionAborted): só importa ter terminado.
    void Fim (object? s, CoreWebView2NavigationCompletedEventArgs e) => pronto.TrySetResult (true);
    web.NavigationCompleted += Fim;
    try
    {
      web.Navigate (url);
      return await Task.WhenAny (pronto.Task, Task.Delay (TimeSpan.FromSeconds (40))) == pronto.Task && pronto.Task.Result;
    }
    finally
    {
      web.NavigationCompleted -= Fim;
    }
  }
}
