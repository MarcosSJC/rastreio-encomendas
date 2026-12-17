using System.Text;
using System.Text.Json;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma compra da conta da Shopee com código de rastreio e o histórico mostrado no pedido.</summary>
internal sealed record CompraShopee (
    string Pedido, string Codigo, string? Titulo, DateTime? DataCompra, List<Evento> Eventos, bool Finalizado);

/// <summary>
///     Lê "Minhas compras" da conta da Shopee com o login guardado pelo navegador interno. O app abre a página
///     do próprio site, escondida, e lê as respostas que ela recebe. O rastreio de cada código continua
///     pela consulta pública da SPX (<see cref="Shopee" />).
/// </summary>
internal static class ShopeeConta
{
  internal const string PaginaCompras = "https://shopee.com.br/user/purchase";

  /// <summary>Logado = abriu "Minhas compras" (e não a tela de login).</summary>
  internal static bool NasCompras (Uri u) =>
      u.Host.EndsWith ("shopee.com.br", StringComparison.OrdinalIgnoreCase)
      && u.AbsolutePath.StartsWith ("/user/purchase", StringComparison.OrdinalIgnoreCase);

  private const string ApiLista = "/api/v4/order/get_all_order_and_checkout_list";

  /// <summary>A resposta é a lista de pedidos da conta: só chega para quem está logado e sem verificação pendente.</summary>
  internal static bool EhListaDePedidos (string url, string corpo) =>
      url.Contains (ApiLista, StringComparison.OrdinalIgnoreCase) && corpo.Contains ("order_or_checkout_data");

  /// <summary>
  ///     Está na hora de abrir a conta? Cada leitura abre o site inteiro com o login da pessoa; a cada poucos
  ///     minutos a Shopee passa a pedir verificação e login de novo. A conta só serve para achar compra nova (o
  ///     andamento vem do rastreio público da SPX), então basta de vez em quando. Com verificação pendente não
  ///     insiste: espera a pessoa resolver.
  /// </summary>
  internal static bool HoraDeLer (DateTime lidaEm, DateTime agora, bool manual, bool verificar) =>
      !verificar && (lidaEm > agora || agora - lidaEm >= (manual ? TimeSpan.FromMinutes (10) : TimeSpan.FromHours (4)));

  /// <summary>A Shopee mandou a leitura para a verificação anti-robô: o login continua valendo.</summary>
  internal sealed class VerificacaoException () : Exception ("A Shopee pediu uma verificação — clique em Verificar Shopee nas Conexões.");

  /// <summary>A página foi para a tela de login, mas o cookie do login continua aqui.</summary>
  internal sealed class PediuLoginException () : Exception ("A Shopee pediu o login — confiro de novo na próxima leitura.");

  /// <summary>Sem o cookie SPC_U com o número da conta (o site põe "-" ou apaga quando sai).</summary>
  private static async Task<bool> SemCookieAsync (CoreWebView2 web)
  {
    var usuario = (await web.CookieManager.GetCookiesAsync ("https://shopee.com.br")).FirstOrDefault (c => c.Name == "SPC_U")?.Value;
    return string.IsNullOrWhiteSpace (usuario) || usuario == "-";
  }

  private static bool NoLogin (string? endereco) => CaminhoContem (endereco, "login") || CaminhoContem (endereco, "signup");

  private static bool NaVerificacao (string? endereco) => CaminhoContem (endereco, "/verify/");

  private static bool CaminhoContem (string? endereco, string parte) =>
      Uri.TryCreate (endereco, UriKind.Absolute, out var u) && u.AbsolutePath.Contains (parte, StringComparison.OrdinalIgnoreCase);

  /// <summary>Chave guardada no pacote para saber de que pedido ele veio.</summary>
  internal static string Chave (string pedido) => "shopee:" + pedido;

  /// <summary>
  ///     Compras com código de rastreio, ou <c>null</c> se o login expirou. <paramref name="pular" /> diz
  ///     que pedidos não precisam ser abertos de novo (já finalizados no app).
  /// </summary>
  internal static async Task<List<CompraShopee>?> LerComprasAsync (IntPtr janela, Func<string, bool> pular)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;

      var lista = await CapturarAsync (web, PaginaCompras, ApiLista);
      if (web.Source is { } fonte && !NasCompras (new Uri (fonte)))
      {
        // Só a página de login quer dizer que o login acabou; na verificação anti-robô ele continua valendo.
        if (!NoLogin (fonte))
          throw new VerificacaoException ();
        if (await SemCookieAsync (web))
          return null;
        throw new PediuLoginException ();
      }
      if (lista is null)
        throw new HttpRequestException ("A Shopee não respondeu.");
      if (!lista.Contains ("order_or_checkout_data"))
      {
        // Sem login a API responde (erro 19), mas sem a lista. Outra recusa (limite de acessos) é passageira.
        if (System.Text.RegularExpressions.Regex.IsMatch (lista, @"""error""\s*:\s*19\b") || await SemCookieAsync (web))
          return null;
        throw new InvalidOperationException ("A Shopee não mostrou as compras agora — tento de novo depois.");
      }
      // Ainda logado: guarda os cookies de login renovados (senão somem ao fechar o app).
      await ConexaoForm.GuardarSessaoAsync (web.CookieManager, new Uri (web.Source));

      // Pedidos da primeira página de "Minhas compras" (os mais recentes).
      var pedidos = new List<string> ();
      using (var doc = JsonDocument.Parse (lista))
        if (doc.RootElement.TryGetProperty ("new_data", out var nd)
            && nd.TryGetProperty ("order_or_checkout_data", out var dados) && dados.ValueKind == JsonValueKind.Array)
          foreach (var d in dados.EnumerateArray ())
          {
            if (!d.TryGetProperty ("order_list_detail", out var det)
                || !det.TryGetProperty ("info_card", out var card) || !card.TryGetProperty ("order_id", out var id))
              continue;
            // Último movimento há mais de um mês: compra antiga, não precisa abrir.
            if (Caminho (det, "shipping", "tracking_info", "ctime") is { ValueKind: JsonValueKind.Number } ct
                && ct.TryGetInt64 (out var s) && s > 0
                && DateTimeOffset.FromUnixTimeSeconds (s).LocalDateTime < DateTime.Today.AddDays (-30))
              continue;
            // Cancelado: não tem o que rastrear.
            if (Caminho (det, "status", "list_view_status_label", "text")?.GetString () is { } st
                && st.Contains ("cancel", StringComparison.OrdinalIgnoreCase))
              continue;
            var pedido = id.GetRawText ();
            if (!pular (pedido))
              pedidos.Add (pedido);
          }

      var compras = new List<CompraShopee> ();
      foreach (var pedido in pedidos)
      {
        var json = await CapturarAsync (web, "https://shopee.com.br/user/purchase/order/" + pedido, "/api/v4/order/get_order_detail");
        if (json is null)
          continue;
        using var doc = JsonDocument.Parse (json);
        if (!doc.RootElement.TryGetProperty ("data", out var data))
          continue;
        if (Ler (data, pedido) is { } compra)
          compras.Add (compra);
      }
      return compras;
    }
    finally
    {
      ctl.Close ();
    }
  }

  private static CompraShopee? Ler (JsonElement data, string pedido)
  {
    // Um pedido pode ter mais de um pacote; o app usa o primeiro com código.
    if (Caminho (data, "pc_shipping", "forder_shipping_info_list") is not { ValueKind: JsonValueKind.Array } envios)
      return null;
    foreach (var envio in envios.EnumerateArray ())
    {
      var codigo = Caminho (envio, "tracking_number")?.GetString ()?.Trim ();
      if (string.IsNullOrEmpty (codigo))
        continue;
      var eventos = new List<Evento> ();
      if (Caminho (envio, "tracking_info_list") is { ValueKind: JsonValueKind.Array } lista)
        foreach (var e in lista.EnumerateArray ())
        {
          var texto = Caminho (e, "description")?.GetString ()?.Trim ();
          if (string.IsNullOrEmpty (texto) || Data (Caminho (e, "ctime")) is not { } quando)
            continue;
          if (eventos.Count == 0 || eventos[^1].Descricao != texto)
            eventos.Add (new Evento (quando, texto));
        }
      eventos = eventos.OrderByDescending (e => e.Quando).ToList ();

      string? titulo = null;
      if (Caminho (data, "info_card", "parcel_cards") is { ValueKind: JsonValueKind.Array } cards)
        foreach (var c in cards.EnumerateArray ())
          if (Caminho (c, "product_info", "item_groups") is { ValueKind: JsonValueKind.Array } grupos)
            foreach (var g in grupos.EnumerateArray ())
              if (Caminho (g, "items") is { ValueKind: JsonValueKind.Array } itens)
                foreach (var i in itens.EnumerateArray ())
                  titulo ??= Caminho (i, "name")?.GetString ();

      var info = Caminho (data, "pc_processing_info");
      var entregue = JaFoi (Data (info is { } a ? Caminho (a, "delivery_time") : null), eventos)
                     || JaFoi (Data (info is { } b ? Caminho (b, "complete_time") : null), eventos)
                     || (eventos.Count > 0 && System.Text.RegularExpressions.Regex.IsMatch (eventos[0].Descricao,
                         @"(?<!não )\bentregue\b|cancelad|devolvid", System.Text.RegularExpressions.RegexOptions.IgnoreCase));
      return new CompraShopee (pedido, codigo, titulo,
          Data (info is { } c2 ? Caminho (c2, "create_time") : null)?.Date, eventos, entregue);
    }
    return null;
  }

  /// <summary>
  ///     A hora de entrega/conclusão do pedido vale só se já passou e nada andou depois dela: em 14/12/2026 um pedido
  ///     "em separação no centro logístico" veio com ela preenchida e o app o deu como entregue.
  /// </summary>
  internal static bool JaFoi (DateTime? hora, List<Evento> eventos) =>
      hora is { } h && h <= DateTime.Now && (eventos.Count == 0 || eventos[0].Quando <= h.AddHours (1));

  private static DateTime? Data (JsonElement? e) =>
      e is { ValueKind: JsonValueKind.Number } n && n.TryGetInt64 (out var s) && s > 1_000_000_000
          ? DateTimeOffset.FromUnixTimeSeconds (s).LocalDateTime
          : null;

  private static JsonElement? Caminho (JsonElement e, params string[] nomes)
  {
    foreach (var nome in nomes)
    {
      if (e.ValueKind != JsonValueKind.Object || !e.TryGetProperty (nome, out var filho))
        return null;
      e = filho;
    }
    return e;
  }

  /// <summary>Navega e espera a resposta da API que a própria página chama.</summary>
  private static async Task<string?> CapturarAsync (CoreWebView2 web, string url, string api)
  {
    var resposta = new TaskCompletionSource<string?> (TaskCreationOptions.RunContinuationsAsynchronously);
    async void AoReceber (object? s, CoreWebView2WebResourceResponseReceivedEventArgs e)
    {
      try
      {
        if (!e.Request.Uri.Contains (api, StringComparison.OrdinalIgnoreCase) || e.Response.StatusCode != 200)
          return;
        using var fluxo = await e.Response.GetContentAsync ();
        if (fluxo is null)
          return;
        using var leitor = new StreamReader (fluxo, Encoding.UTF8);
        resposta.TrySetResult (await leitor.ReadToEndAsync ());
      }
      catch
      {
        // resposta sem corpo: espera a próxima
      }
    }
    var carregou = new TaskCompletionSource<bool> (TaskCreationOptions.RunContinuationsAsynchronously);
    void Fim (object? s, CoreWebView2NavigationCompletedEventArgs e) => carregou.TrySetResult (e.IsSuccess);
    web.WebResourceResponseReceived += AoReceber;
    web.NavigationCompleted += Fim;
    try
    {
      web.Navigate (url);
      // A resposta costuma chegar antes de a página terminar de carregar: usa assim que chegar.
      // Se cair no login, a resposta nunca vem: desiste logo depois que a página carregar.
      await Task.WhenAny (resposta.Task, carregou.Task, Task.Delay (TimeSpan.FromSeconds (40)));
      if (resposta.Task.IsCompleted)
        return resposta.Task.Result;
      // A página pode abrir as compras e só depois pular para a verificação: confere a cada meio segundo.
      for (var limite = DateTime.UtcNow.AddSeconds (20); DateTime.UtcNow < limite;)
      {
        if (NoLogin (web.Source) || NaVerificacao (web.Source))
          return null;
        if (await Task.WhenAny (resposta.Task, Task.Delay (500)) == resposta.Task)
          return resposta.Task.Result;
      }
      return null;
    }
    finally
    {
      web.WebResourceResponseReceived -= AoReceber;
      web.NavigationCompleted -= Fim;
    }
  }
}
