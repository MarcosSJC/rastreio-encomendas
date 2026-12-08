using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;
using System.Text.Json;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma compra em andamento lida da página "Minhas compras" do Mercado Livre.</summary>
/// <summary>Página do envio: etapas, o endereço dela e se o entregador já saiu (mapa ao vivo).</summary>
internal sealed record EnvioMl (List<Evento> Etapas, string? Link, bool AoVivo);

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
      // Ainda logado: guarda os cookies de login renovados (senão somem ao fechar o app).
      await ConexaoForm.GuardarSessaoAsync (web.CookieManager, url);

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

  /// <summary>
  ///     Etapas do envio com data e hora reais, lidas da página "detalhe do envio" (bloco "story" dentro da página).
  ///     O link da compra (/status) é aberto e, se ele não trouxer as etapas, segue para a página do envio.
  /// </summary>
  internal static async Task<EnvioMl> EtapasAsync (IntPtr janela, string link)
  {
    var amb = await AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;
      string? envio = null;
      var html = await HtmlAsync (web, link);
      if (html is not null && html.Contains ("\"story\":[", StringComparison.Ordinal))
        envio = web.Source;
      if (html is not null && !html.Contains ("\"story\":[", StringComparison.Ordinal)
          && Regex.Match (html, @"shipments(?:\\u002F|/)(?:v2(?:\\u002F|/))?(\d{6,})(?:\\u002F|/)") is { Success: true } m)
      {
        envio = $"https://myaccount.mercadolivre.com.br/shipments/{m.Groups[1].Value}/detail";
        html = await HtmlAsync (web, envio);
      }
      return html is null
          ? new EnvioMl (new (), envio, false)
          : new EnvioMl (LerEtapas (html), envio, html.Contains ("\"shipment_substatus\":\"out_for_delivery\"", StringComparison.Ordinal));
    }
    finally
    {
      ctl.Close ();
    }
  }

  internal static List<Evento> LerEtapas (string html)
  {
    var eventos = new List<Evento> ();
    var i = html.IndexOf ("\"story\":[", StringComparison.Ordinal);
    if (i < 0)
      return eventos;
    var bytes = Encoding.UTF8.GetBytes (html[(i + 8)..]);
    var leitor = new Utf8JsonReader (bytes);
    if (!leitor.Read ())
      return eventos;
    leitor.Skip ();
    using var doc = JsonDocument.Parse (bytes.AsMemory (0, (int)leitor.BytesConsumed));
    foreach (var etapa in doc.RootElement.EnumerateArray ())
    {
      var nome = (Texto (etapa, "message") ?? "").Trim ();
      if (!etapa.TryGetProperty ("submilestones", out var subs) || subs.ValueKind != JsonValueKind.Array)
        continue;
      foreach (var s in subs.EnumerateArray ())
      {
        if (!DateTimeOffset.TryParse (Texto (s, "date"), CultureInfo.InvariantCulture, DateTimeStyles.None, out var quando))
          continue;
        var msg = Regex.Replace (Texto (s, "message") ?? "", @"\s+", " ").Trim ().TrimEnd ('.');
        var texto = nome.Length == 0 ? msg : msg.Length == 0 || msg.Equals (nome, StringComparison.OrdinalIgnoreCase) ? nome : $"{nome} — {msg}";
        if (texto.Length > 0)
          eventos.Add (new Evento (quando.LocalDateTime, texto));
      }
    }
    return eventos.OrderByDescending (e => e.Quando).ToList ();
  }

  private static async Task<string?> HtmlAsync (CoreWebView2 web, string url)
  {
    var pronto = new TaskCompletionSource<bool> ();
    void Fim (object? s, CoreWebView2NavigationCompletedEventArgs e) => pronto.TrySetResult (e.IsSuccess);
    web.NavigationCompleted += Fim;
    try
    {
      web.Navigate (url);
      if (await Task.WhenAny (pronto.Task, Task.Delay (TimeSpan.FromSeconds (40))) != pronto.Task || !pronto.Task.Result)
        return null;
    }
    finally
    {
      web.NavigationCompleted -= Fim;
    }
    return JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync ("document.documentElement.outerHTML"));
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

  internal static readonly string[] Meses =
    { "janeiro", "fevereiro", "março", "abril", "maio", "junho", "julho", "agosto", "setembro", "outubro", "novembro", "dezembro" };

  private static readonly string[] DiasDaSemana = { "domingo", "segunda", "terça", "quarta", "quinta", "sexta", "sábado" };

  /// <summary>
  ///     Transforma a previsão do Mercado Livre em datas: "Chegará hoje", "amanhã", "na sexta-feira",
  ///     "dia 9 de dezembro", "entre 8 e 9 de dezembro", "entre 30 de dezembro e 2 de janeiro".
  /// </summary>
  internal static (DateTime? Inicio, DateTime? Fim) LerPrevisao (string? texto, DateTime hoje)
  {
    if (string.IsNullOrWhiteSpace (texto))
      return (null, null);
    var t = texto.ToLowerInvariant ();
    var meses = string.Join ("|", Meses);
    var opc = System.Text.RegularExpressions.RegexOptions.IgnoreCase;

    var m = System.Text.RegularExpressions.Regex.Match (t, $@"\b(\d{{1,2}})(?: de ({meses}))? (?:e|a) (\d{{1,2}}) de ({meses})", opc);
    if (m.Success)
    {
      var fim = Data (int.Parse (m.Groups[3].Value), m.Groups[4].Value, hoje);
      var inicio = Data (int.Parse (m.Groups[1].Value), m.Groups[2].Success ? m.Groups[2].Value : m.Groups[4].Value, hoje);
      if (inicio is { } i && fim is { } f && i > f)
        inicio = i.AddYears (-1) >= hoje.AddDays (-7) ? i.AddYears (-1) : i;
      return (inicio, fim);
    }
    m = System.Text.RegularExpressions.Regex.Match (t, $@"\b(\d{{1,2}}) de ({meses})", opc);
    if (m.Success && Data (int.Parse (m.Groups[1].Value), m.Groups[2].Value, hoje) is { } dia)
      return (dia, dia);
    if (t.Contains ("hoje"))
      return (hoje.Date, hoje.Date);
    if (t.Contains ("amanhã"))
      return (hoje.Date.AddDays (1), hoje.Date.AddDays (1));
    for (var d = 0; d < 7; d++)
      if (System.Text.RegularExpressions.Regex.IsMatch (t, $@"\b{DiasDaSemana[d]}\b"))
      {
        var dias = ((d - (int)hoje.DayOfWeek) + 7) % 7;
        var data = hoje.Date.AddDays (dias == 0 ? 7 : dias);
        return (data, data);
      }
    return (null, null);
  }

  /// <summary>Dia/mês sem ano: o ano que deixa a data mais perto de hoje (previsões são sempre próximas).</summary>
  private static DateTime? Data (int dia, string mes, DateTime hoje)
  {
    var n = Array.IndexOf (Meses, mes.ToLowerInvariant ()) + 1;
    if (n < 1)
      return null;
    DateTime? melhor = null;
    foreach (var ano in new[] { hoje.Year - 1, hoje.Year, hoje.Year + 1 })
      if (dia >= 1 && dia <= DateTime.DaysInMonth (ano, n))
      {
        var d = new DateTime (ano, n, dia);
        if (melhor is null || Math.Abs ((d - hoje).TotalDays) < Math.Abs ((melhor.Value - hoje).TotalDays))
          melhor = d;
      }
    return melhor;
  }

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
