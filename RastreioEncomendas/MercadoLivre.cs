using System.Text;
using System.Text.Json;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma compra em andamento lida da página "Minhas compras" do Mercado Livre.</summary>
internal sealed record CompraMl (string Id, string Titulo, string Status, string Previsao, string? Link);

/// <summary>
///     Lê as compras em andamento do Mercado Livre usando o login guardado pelo navegador interno (WebView2).
///     A página "Minhas compras" já vem com os dados dentro dela (script __NORDIC_RENDERING_CTX__).
/// </summary>
internal static class MercadoLivre
{
  internal const string Transportadora = "Mercado Livre";
  internal const string PaginaCompras = "https://myaccount.mercadolivre.com.br/my_purchases/list";

  internal static readonly string PastaNavegador = Path.Combine (
      Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas", "navegador");

  private static Task<CoreWebView2Environment>? _ambiente;

  /// <summary>Mesmo ambiente (e mesmo login) para a janela de conexão e para as consultas.</summary>
  internal static Task<CoreWebView2Environment> AmbienteAsync () =>
      _ambiente ??= CoreWebView2Environment.CreateAsync (null, PastaNavegador);

  internal static bool JaConectou => Directory.Exists (PastaNavegador);

  /// <summary>Lista as compras em andamento, ou <c>null</c> se o login expirou.</summary>
  internal static async Task<List<CompraMl>?> LerComprasAsync (IntPtr janela)
  {
    var amb = await AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;
      var pronto = new TaskCompletionSource<bool> ();
      web.NavigationCompleted += (_, e) => pronto.TrySetResult (e.IsSuccess);
      web.Navigate (PaginaCompras);
      if (await Task.WhenAny (pronto.Task, Task.Delay (TimeSpan.FromSeconds (40))) != pronto.Task || !pronto.Task.Result)
        throw new HttpRequestException ("O Mercado Livre não respondeu.");

      var url = new Uri (web.Source);
      if (!url.Host.StartsWith ("myaccount.", StringComparison.OrdinalIgnoreCase)
          || !url.AbsolutePath.Contains ("my_purchases", StringComparison.OrdinalIgnoreCase))
        return null; // caiu na tela de login

      var json = await web.ExecuteScriptAsync (
          "(() => { const e = document.getElementById('__NORDIC_RENDERING_CTX__'); return e ? e.textContent : null; })()");
      var script = JsonSerializer.Deserialize<string?> (json);
      if (string.IsNullOrEmpty (script))
        throw new InvalidOperationException ("Não reconheci a página de compras do Mercado Livre.");
      return Extrair (script);
    }
    finally
    {
      ctl.Close ();
    }
  }

  /// <summary>Abre uma página do Mercado Livre escondida e devolve o texto visível dela.</summary>
  internal static async Task<string?> TextoDaPaginaAsync (IntPtr janela, string url)
  {
    var amb = await AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;
      var pronto = new TaskCompletionSource<bool> ();
      web.NavigationCompleted += (_, e) => pronto.TrySetResult (e.IsSuccess);
      web.Navigate (url);
      if (await Task.WhenAny (pronto.Task, Task.Delay (TimeSpan.FromSeconds (40))) != pronto.Task || !pronto.Task.Result)
        return null;
      await Task.Delay (1500); // a página termina de montar
      return JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync ("document.body ? document.body.innerText : null"));
    }
    finally
    {
      ctl.Close ();
    }
  }

  private static readonly string[] Meses =
    { "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro" };

  /// <summary>
  ///     Acha a data da compra no texto da página do pedido: a primeira data ("5 de dezembro") depois de
  ///     "Detalhe da compra" (aparece no pagamento e em "Detalhes da transação").
  /// </summary>
  internal static DateTime? LerDataCompra (string? texto)
  {
    if (string.IsNullOrEmpty (texto))
      return null;
    var inicio = texto.IndexOf ("Detalhe da compra", StringComparison.OrdinalIgnoreCase);
    var m = System.Text.RegularExpressions.Regex.Match (texto[Math.Max (0, inicio)..],
        @"\b(\d{1,2}) de (" + string.Join ("|", Meses) + @")(?: de (\d{4}))?",
        System.Text.RegularExpressions.RegexOptions.IgnoreCase);
    if (!m.Success)
      return null;
    var dia = int.Parse (m.Groups[1].Value);
    var mes = Array.IndexOf (Meses, m.Groups[2].Value.ToLowerInvariant ()) + 1;
    var ano = m.Groups[3].Success ? int.Parse (m.Groups[3].Value) : DateTime.Today.Year;
    if (dia < 1 || dia > DateTime.DaysInMonth (ano, mes))
      return null;
    var data = new DateTime (ano, mes, dia);
    if (!m.Groups[3].Success && data > DateTime.Today)
      data = data.AddYears (-1); // "28 de dezembro" visto em janeiro
    return data;
  }

  /// <summary>Tira as compras das listas em andamento (tudo menos "past-list" e "loading-list").</summary>
  internal static List<CompraMl> Extrair (string script)
  {
    const string marca = "_n.ctx.r=";
    var i = script.IndexOf (marca, StringComparison.Ordinal);
    if (i < 0)
      throw new InvalidOperationException ("Não reconheci a página de compras do Mercado Livre.");
    var bytes = Encoding.UTF8.GetBytes (script[(i + marca.Length)..]);
    var leitor = new Utf8JsonReader (bytes);
    leitor.Read ();
    leitor.Skip ();
    using var doc = JsonDocument.Parse (bytes.AsMemory (0, (int)leitor.BytesConsumed));

    var compras = new List<CompraMl> ();
    var vistos = new HashSet<string> ();
    foreach (var lista in Todos (doc.RootElement, e => Texto (e, "uiType") == "list"))
    {
      var id = Texto (lista, "id") ?? "";
      if (!id.EndsWith ("-list") || id is "past-list" or "loading-list")
        continue;
      foreach (var item in Todos (lista, e => Texto (e, "uiType") == "list-item"))
      {
        var rotulo = item.TryGetProperty ("data", out var d) ? Texto (d, "srLabel") : null;
        if (string.IsNullOrWhiteSpace (rotulo))
          continue;
        var status = TextoDoBloco (item, "list-item-pill") ?? "";
        var previsao = TextoDoBloco (item, "paragraph-") ?? "";
        var link = Todos (item, e => Texto (e, "redirectUrl") is { } u && u.Contains ("/status"))
            .Select (e => Texto (e, "redirectUrl")).FirstOrDefault ();
        // Uma compra pode virar vários pacotes (packId); cada pacote é uma linha.
        var pacoteId = Todos (item, e => Texto (e, "pack_id") is not null)
            .Select (e => Texto (e, "pack_id")).FirstOrDefault ();
        var compraId = pacoteId ?? Todos (item, e => Texto (e, "purchase_id") is not null)
            .Select (e => Texto (e, "purchase_id")).FirstOrDefault () ?? Texto (item, "id") ?? rotulo;
        if (!vistos.Add (compraId))
          continue;

        var titulo = rotulo;
        var corte = status.Length > 0 ? rotulo.IndexOf (", " + status, StringComparison.Ordinal) : -1;
        if (corte > 0)
          titulo = rotulo[..corte];
        compras.Add (new CompraMl (compraId, titulo.Trim (), status.Trim (), previsao.Trim (), link));
      }
    }
    return compras;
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

  private static string? TextoDoBloco (JsonElement raiz, string prefixoId) =>
      Todos (raiz, e => (Texto (e, "id") ?? "").StartsWith (prefixoId, StringComparison.Ordinal))
          .Select (e => e.TryGetProperty ("data", out var d) ? Texto (d, "text") : null)
          .FirstOrDefault (t => !string.IsNullOrWhiteSpace (t));

  private static IEnumerable<JsonElement> Todos (JsonElement e, Func<JsonElement, bool> filtro)
  {
    var pilha = new Stack<JsonElement> ();
    pilha.Push (e);
    while (pilha.Count > 0)
    {
      var atual = pilha.Pop ();
      if (atual.ValueKind == JsonValueKind.Object)
      {
        if (filtro (atual))
          yield return atual;
        foreach (var p in atual.EnumerateObject ().Reverse ())
          pilha.Push (p.Value);
      }
      else if (atual.ValueKind == JsonValueKind.Array)
      {
        foreach (var v in atual.EnumerateArray ().Reverse ())
          pilha.Push (v);
      }
    }
  }
}
