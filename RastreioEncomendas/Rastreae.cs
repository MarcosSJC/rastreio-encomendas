using System.Globalization;
using System.Text;
using System.Text.Json;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma encomenda da conta do Rastreaê.</summary>
internal sealed record EncomendaRastreae (
    string Codigo, string? Titulo, string? Loja, string? Situacao, DateTime? Previsao, List<Evento> Eventos);

/// <summary>
///     Lê as encomendas da conta do Rastreaê (Mandaê) com o login guardado pelo navegador interno.
///     O app abre as páginas do próprio site, escondidas, e lê as respostas que a página recebe
///     (lista em /me/encomendas, histórico em /rastreamentos/&lt;código&gt;). Não chama o servidor por fora.
/// </summary>
internal static class Rastreae
{
  internal const string Transportadora = "Rastreaê";
  internal const string PaginaEncomendas = "https://rastreae.com.br/minhas-encomendas";
  private const string Api = "rastreae.api.mandae.com.br/v2/";

  internal static string PaginaResultado (string codigo) => "https://rastreae.com.br/resultado/" + Uri.EscapeDataString (codigo);

  /// <summary>Torna permanentes os cookies de sessão do site e da API (o login não cai ao fechar o app).</summary>
  internal static async Task GuardarSessaoAsync (Microsoft.Web.WebView2.Core.CoreWebView2 web)
  {
    await ConexaoForm.GuardarSessaoAsync (web.CookieManager, new Uri ("https://rastreae.com.br/"));
    await ConexaoForm.GuardarSessaoAsync (web.CookieManager, new Uri ("https://" + Api));
  }

  internal static bool EhListaDeEncomendas (string url) =>
      url.Contains (Api + "me/encomendas", StringComparison.OrdinalIgnoreCase);

  /// <summary>Encomendas em trânsito da conta, ou <c>null</c> se o login expirou.</summary>
  internal static async Task<List<EncomendaRastreae>?> LerEncomendasAsync (IntPtr janela)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;

      var listas = await CapturarListasAsync (web);
      if (listas.Count == 0)
      {
        // Sem a lista: ou caiu na tela de login, ou o site não respondeu.
        if (web.Source is { } fonte && !new Uri (fonte).Host.EndsWith ("rastreae.com.br", StringComparison.OrdinalIgnoreCase))
          return null;
        throw new HttpRequestException ("O Rastreaê não respondeu.");
      }

      // Ainda logado: guarda os cookies de login renovados (senão somem ao fechar o app).
      await Rastreae.GuardarSessaoAsync (web);

      var itens = new List<EncomendaRastreae> ();
      foreach (var lista in listas)
      {
      using var doc = JsonDocument.Parse (lista);
      if (!doc.RootElement.TryGetProperty ("encomendas", out var encomendas) || encomendas.ValueKind != JsonValueKind.Array)
        continue;
      foreach (var obj in encomendas.EnumerateArray ().Where (o => Codigo (o) is not null))
      {
        var codigo = Codigo (obj)!;
        if (itens.Any (i => i.Codigo == codigo))
          continue;
        itens.Add (new EncomendaRastreae (codigo,
            Primeiro (obj, "apelido", "nomeEncomenda", "descricao", "titulo", "nome"),
            Loja (obj),
            Primeiro (obj, "situacao", "status"),
            Data (Primeiro (obj, "previsaoEntrega", "dataPrevisaoEntrega", "previsao", "dataPrevista")),
            new List<Evento> ()));
      }
      }

      // Histórico de cada uma: a página de resultado do próprio site.
      for (var i = 0; i < itens.Count; i++)
      {
        itens[i] = await ComHistoricoAsync (web, itens[i]) ?? itens[i];
      }
      return itens;
    }
    finally
    {
      ctl.Close ();
    }
  }

  /// <summary>Histórico de encomendas pelo código: a página de resultado abre sem login. As que o site não mostrar ficam de fora.</summary>
  internal static async Task<List<EncomendaRastreae>> LerPorCodigoAsync (IntPtr janela, IEnumerable<string> codigos)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var itens = new List<EncomendaRastreae> ();
      foreach (var codigo in codigos)
        if (await ComHistoricoAsync (ctl.CoreWebView2, new EncomendaRastreae (codigo, null, null, null, null, new List<Evento> ()))
            is { Eventos.Count: > 0 } e)
          itens.Add (e);
      return itens;
    }
    finally
    {
      ctl.Close ();
    }
  }

  /// <summary>Abre a página de resultado da encomenda e completa com o que ela recebe, ou <c>null</c> se não vier nada.</summary>
  private static async Task<EncomendaRastreae?> ComHistoricoAsync (CoreWebView2 web, EncomendaRastreae e)
  {
    var json = await CapturarAsync (web, PaginaResultado (e.Codigo),
        u => u.Contains (Api + "rastreamentos/", StringComparison.OrdinalIgnoreCase));
    if (json is null)
      return null;
    using var d = JsonDocument.Parse (json);
    var raiz = d.RootElement;
    return e with
    {
      Eventos = Historico (raiz),
      Previsao = e.Previsao ?? Data (Primeiro (raiz, "dataChegadaVendida", "previsaoEntrega")),
      Situacao = e.Situacao ?? Primeiro (raiz, "situacaoEncomenda", "situacao"),
      // O Rastreaê não diz a loja; mostra a transportadora (ex.: "Dias_hub" → "Dias hub").
      Titulo = e.Titulo ?? Primeiro (raiz, "transportadora")?.Replace ('_', ' ')
    };
  }

  /// <summary>Situações da aba "Finalizadas" do Rastreaê (entregue, cancelada, devolvida…).</summary>
  private static readonly HashSet<string> Finais = new (StringComparer.OrdinalIgnoreCase)
    { "Entregue", "Extraviada", "Cancelada", "Devolvida", "DevolvidaParaRemetente", "Bloqueada" };

  internal static bool Entregue (string? situacao) => situacao is not null && Finais.Contains (situacao);

  /// <summary>Situação do Rastreaê ("EmTransito") em texto ("Em trânsito").</summary>
  internal static string TextoSituacao (string? situacao) => situacao switch
  {
    null or "" => "",
    "EmTransito" => "Em trânsito",
    "SaiuParaEntrega" => "Saiu para entrega",
    "AguardandoRetiradaDestinatario" => "Aguardando retirada",
    "DevolvidaParaRemetente" => "Devolvida ao remetente",
    "EmDevolucao" => "Em devolução",
    "NaoColetada" => "Não coletada",
    _ => System.Text.RegularExpressions.Regex.Replace (situacao, "(?<=[a-zà-ú])(?=[A-Z])", " ") is var t && t.Length > 1
        ? t[..1] + t[1..].ToLower (new CultureInfo ("pt-BR"))
        : situacao
  };

  /// <summary>
  ///     Abre "Minhas encomendas" e junta as listas das duas abas. Com "Em trânsito" vazia a própria página
  ///     troca para "Finalizadas"; se não trocar, o app clica na aba "Finalizadas".
  /// </summary>
  private static async Task<List<string>> CapturarListasAsync (CoreWebView2 web)
  {
    var listas = new List<string> ();
    var chegou = new SemaphoreSlim (0);
    async void AoReceber (object? s, CoreWebView2WebResourceResponseReceivedEventArgs e)
    {
      try
      {
        if (!EhListaDeEncomendas (e.Request.Uri) || e.Response.StatusCode != 200)
          return;
        using var fluxo = await e.Response.GetContentAsync ();
        if (fluxo is null)
          return;
        using var leitor = new StreamReader (fluxo, Encoding.UTF8);
        lock (listas)
          listas.Add (leitor.ReadToEndAsync ().Result);
        chegou.Release ();
      }
      catch
      {
        // resposta sem corpo: ignora
      }
    }
    web.WebResourceResponseReceived += AoReceber;
    try
    {
      web.Navigate (PaginaEncomendas);
      if (!await chegou.WaitAsync (TimeSpan.FromSeconds (40)))
        return listas;
      // A página pode trocar sozinha de aba logo em seguida.
      await chegou.WaitAsync (TimeSpan.FromSeconds (4));
      if (listas.Count < 2)
      {
        await web.ExecuteScriptAsync (
            "(() => { const b = [...document.querySelectorAll('button,[role=tab],a,li,div,span')]" +
            ".find(e => e.children.length <= 2 && (e.textContent || '').trim().startsWith('Finalizadas')); if (b) b.click(); })()");
        await chegou.WaitAsync (TimeSpan.FromSeconds (15));
      }
      lock (listas)
        return listas.ToList ();
    }
    finally
    {
      web.WebResourceResponseReceived -= AoReceber;
    }
  }

  /// <summary>Navega e espera a resposta da API que bate com o filtro (a página é que faz a chamada).</summary>
  private static async Task<string?> CapturarAsync (CoreWebView2 web, string url, Func<string, bool> filtro)
  {
    var resposta = new TaskCompletionSource<string?> (TaskCreationOptions.RunContinuationsAsynchronously);
    async void AoReceber (object? s, CoreWebView2WebResourceResponseReceivedEventArgs e)
    {
      try
      {
        if (!filtro (e.Request.Uri) || e.Response.StatusCode != 200)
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
    web.WebResourceResponseReceived += AoReceber;
    try
    {
      web.Navigate (url);
      var fim = await Task.WhenAny (resposta.Task, Task.Delay (TimeSpan.FromSeconds (40)));
      return fim == resposta.Task ? resposta.Task.Result : null;
    }
    finally
    {
      web.WebResourceResponseReceived -= AoReceber;
    }
  }

  private static List<Evento> Historico (JsonElement raiz)
  {
    var eventos = new List<Evento> ();
    if (!raiz.TryGetProperty ("historico", out var h) || h.ValueKind != JsonValueKind.Array)
      return eventos;
    foreach (var e in h.EnumerateArray ())
    {
      if (Data (Primeiro (e, "dataHora", "data")) is not { } quando)
        continue;
      var texto = Primeiro (e, "descricao", "mensagem", "titulo") ?? "";
      var local = Primeiro (e, "complemento", "local", "cidade");
      if (local is { Length: > 0 } && !texto.Contains (local, StringComparison.OrdinalIgnoreCase))
        texto = texto.Length > 0 ? $"{texto} - {local}" : local;
      if (texto.Length > 0)
        eventos.Add (new Evento (quando, texto));
    }
    return eventos.OrderByDescending (e => e.Quando).ToList ();
  }

  private static string? Codigo (JsonElement o) =>
      Primeiro (o, "codigoRastreamento", "codigoRastreio", "trackingCode", "codigo");

  private static string? Loja (JsonElement o)
  {
    foreach (var nome in new[] { "loja", "remetente", "embarcador", "vendedor", "nomeLoja", "nomeRemetente" })
      if (o.ValueKind == JsonValueKind.Object && o.TryGetProperty (nome, out var v))
      {
        if (v.ValueKind == JsonValueKind.String && v.GetString () is { Length: > 0 } s)
          return s;
        if (v.ValueKind == JsonValueKind.Object && Primeiro (v, "nome", "nomeFantasia", "razaoSocial") is { } n)
          return n;
      }
    return null;
  }

  private static string? Primeiro (JsonElement o, params string[] nomes)
  {
    if (o.ValueKind != JsonValueKind.Object)
      return null;
    foreach (var nome in nomes)
      foreach (var p in o.EnumerateObject ())
        if (p.Name.Equals (nome, StringComparison.OrdinalIgnoreCase))
        {
          var v = p.Value.ValueKind switch
          {
            JsonValueKind.String => p.Value.GetString (),
            JsonValueKind.Number => p.Value.GetRawText (),
            _ => null
          };
          if (!string.IsNullOrWhiteSpace (v))
            return v.Trim ();
        }
    return null;
  }

  private static DateTime? Data (string? s)
  {
    if (string.IsNullOrWhiteSpace (s))
      return null;
    if (DateTimeOffset.TryParse (s, CultureInfo.InvariantCulture, DateTimeStyles.AssumeLocal, out var d))
      return d.LocalDateTime;
    return DateTime.TryParseExact (s, new[] { "dd/MM/yyyy HH:mm", "dd/MM/yyyy" }, CultureInfo.InvariantCulture,
        DateTimeStyles.None, out var x) ? x : null;
  }

  private static IEnumerable<JsonElement> Objetos (JsonElement e)
  {
    var pilha = new Stack<JsonElement> ();
    pilha.Push (e);
    while (pilha.Count > 0)
    {
      var atual = pilha.Pop ();
      if (atual.ValueKind == JsonValueKind.Object)
      {
        yield return atual;
        foreach (var p in atual.EnumerateObject ().Reverse ())
          pilha.Push (p.Value);
      }
      else if (atual.ValueKind == JsonValueKind.Array)
        foreach (var v in atual.EnumerateArray ().Reverse ())
          pilha.Push (v);
    }
  }
}
