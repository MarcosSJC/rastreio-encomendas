using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma linha de "Meus pedidos" da Ultrafarma.</summary>
internal sealed record PedidoUltrafarma (string Numero, string Status, DateTime? Data, string Link);

/// <summary>Detalhe de um pedido: etapas com data/hora, produtos e o link de rastreio da transportadora.</summary>
internal sealed record DetalheUltrafarma (List<Evento> Eventos, string Titulo, string? Rastrear);

/// <summary>
///     Lê os pedidos da Ultrafarma na "Central do Cliente" com o login guardado pelo navegador interno:
///     lista "Meus pedidos" e, para cada pedido, as etapas (aprovado, separação, faturado, transporte, entregue).
///     O rastreio da transportadora (Packslog) tem verificação anti-robô, então fica só como link para abrir.
/// </summary>
internal static class Ultrafarma
{
  internal const string Transportadora = "Ultrafarma";
  internal const string PaginaPedidos = "https://www.ultrafarma.com.br/central-do-cliente/pedidos";

  internal static bool NosPedidos (Uri u) =>
      u.Host.EndsWith ("ultrafarma.com.br", StringComparison.OrdinalIgnoreCase)
      && u.AbsolutePath.StartsWith ("/central-do-cliente", StringComparison.OrdinalIgnoreCase);

  internal static bool Final (string status) =>
      Regex.IsMatch (status, @"^(Entregue|Cancelad|Devolvid)", RegexOptions.IgnoreCase);

  /// <summary>Abre "Meus pedidos"; devolve <c>null</c> na lista se o login expirou.</summary>
  internal static async Task<(List<PedidoUltrafarma>? Pedidos, Func<string, Task<DetalheUltrafarma?>> Detalhar, Action Fechar)>
      AbrirAsync (IntPtr janela)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    ctl.IsVisible = false;
    var web = ctl.CoreWebView2;
    void Fechar () => ctl.Close ();
    Task<DetalheUltrafarma?> Detalhar (string link) => DetalharAsync (web, link);

    if (!await NavegarAsync (web, PaginaPedidos))
      throw new HttpRequestException ("A Ultrafarma não respondeu.");
    if (!NosPedidos (new Uri (web.Source)))
      return (null, Detalhar, Fechar);
    // Ainda logado: guarda o cookie de login (o site troca a cada visita) para não deslogar ao fechar o app.
    await ConexaoForm.GuardarSessaoAsync (web.CookieManager, new Uri (web.Source));

    // A tabela é montada depois do carregamento: espera as linhas aparecerem.
    string json = "[]";
    for (var i = 0; i < 20; i++)
    {
      json = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync (ScriptLista)) ?? "[]";
      if (json != "[]")
        break;
      await Task.Delay (500);
    }
    var pedidos = new List<PedidoUltrafarma> ();
    using var doc = JsonDocument.Parse (json);
    foreach (var e in doc.RootElement.EnumerateArray ())
    {
      var numero = Limpar (e.GetProperty ("numero").GetString ());
      if (numero.Length == 0)
        continue;
      pedidos.Add (new PedidoUltrafarma (numero, Etapa (e.GetProperty ("status").GetString ()),
          DataHora (e.GetProperty ("data").GetString ()), e.GetProperty ("link").GetString () ?? PaginaPedidos));
    }
    return (pedidos, Detalhar, Fechar);
  }

  private static async Task<DetalheUltrafarma?> DetalharAsync (CoreWebView2 web, string link)
  {
    if (!await NavegarAsync (web, link))
      return null;
    string? json = null;
    for (var i = 0; i < 20; i++)
    {
      json = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync (ScriptDetalhe));
      if (!string.IsNullOrEmpty (json))
        break;
      await Task.Delay (500);
    }
    if (string.IsNullOrEmpty (json))
      return null;
    using var doc = JsonDocument.Parse (json);
    var r = doc.RootElement;
    var eventos = new List<Evento> ();
    foreach (var e in r.GetProperty ("etapas").EnumerateArray ())
      if (DataHora ((e.GetProperty ("data").GetString () + " " + e.GetProperty ("hora").GetString ()).Trim ()) is { } quando)
        eventos.Add (new Evento (quando, Etapa (e.GetProperty ("nome").GetString ())));
    var produtos = r.GetProperty ("produtos").EnumerateArray ().Select (p => Limpar (p.GetString ())).Where (p => p.Length > 0).ToList ();
    var titulo = produtos.Count switch
    {
      0 => "",
      1 => produtos[0],
      _ => $"{produtos[0]} (+{produtos.Count - 1})"
    };
    return new DetalheUltrafarma (eventos.OrderByDescending (e => e.Quando).ToList (), titulo,
        r.GetProperty ("rastrear").GetString () is { Length: > 0 } l ? l : null);
  }

  /// <summary>Nome da etapa como o site escreve ("separacao", "TRANSPORTE") → texto da lista.</summary>
  private static string Etapa (string? nome)
  {
    var t = Limpar (nome);
    return t.ToLowerInvariant () switch
    {
      "aprovado" => "Pagamento aprovado",
      "separacao" or "separação" => "Em separação",
      "faturado" => "Faturado (nota fiscal emitida)",
      "transporte" => "Em transporte",
      "entregue" => "Entregue",
      "cancelado" => "Cancelado",
      "" => "",
      _ => char.ToUpper (t[0]) + t[1..].ToLowerInvariant ()
    };
  }

  private static DateTime? DataHora (string? texto) =>
      DateTime.TryParseExact (Limpar (texto), new[] { "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy" },
          CultureInfo.InvariantCulture, DateTimeStyles.None, out var d) ? d : null;

  private static string Limpar (string? s) => Regex.Replace (s ?? "", @"\s+", " ").Trim ();

  private const string ScriptLista = """
    (() => {
      const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
      return JSON.stringify([...document.querySelectorAll('.orders .table-body .table-item')].map(l => {
        const ps = [...l.querySelectorAll(':scope > p')];
        const a = l.querySelector('a[href*="/pedido/"]');
        return { numero: txt(ps[0]), status: txt(ps[1]), data: txt(l.querySelector('.order-date')), link: a ? a.href : '' };
      }));
    })()
    """;

  private const string ScriptDetalhe = """
    (() => {
      const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
      const passos = [...document.querySelectorAll('.order-progress .step.selected .step-info')];
      if (!document.querySelector('.order-details') ) return '';
      const etapas = passos.map(s => {
        const ps = [...s.querySelectorAll('p')];
        const dt = [...s.querySelectorAll('.step-info-datetime')].map(txt);
        return { nome: txt(ps.find(p => !p.classList.contains('step-info-datetime'))), data: dt[0] || '', hora: dt[1] || '' };
      });
      const produtos = [...document.querySelectorAll('.order-product-item > span')].map(txt);
      const r = [...document.querySelectorAll('a[href]')].find(a => /sigaentrega|packslog|rastre/i.test(a.href) && /rastrear/i.test(txt(a)));
      return JSON.stringify({ etapas, produtos, rastrear: r ? r.href : '' });
    })()
    """;

  private static async Task<bool> NavegarAsync (CoreWebView2 web, string url)
  {
    var pronto = new TaskCompletionSource<bool> ();
    void Fim (object? s, CoreWebView2NavigationCompletedEventArgs e) => pronto.TrySetResult (e.IsSuccess);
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
