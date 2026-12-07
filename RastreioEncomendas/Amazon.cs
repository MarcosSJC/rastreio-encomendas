using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Um envio de um pedido da Amazon (um pedido pode ter vários envios).</summary>
internal sealed record EnvioAmazon (string Codigo, string Titulo, string Status, string? Link, DateTime? DataCompra);

/// <summary>Histórico e previsão lidos da página "Rastrear pacote".</summary>
internal sealed record RastreioAmazon (List<Evento> Eventos, string? Status, string? Previsao, string? Transportadora);

/// <summary>
///     Lê os pedidos da Amazon Brasil com o login guardado pelo navegador interno (WebView2):
///     página "Seus pedidos" e, para cada envio, a página "Rastrear pacote". Só lê o que a página mostra.
/// </summary>
internal static class Amazon
{
  internal const string Transportadora = "Amazon";
  internal const string PaginaPedidos = "https://www.amazon.com.br/gp/css/order-history";

  /// <summary>Logado = abriu a lista de pedidos (e não a tela de login).</summary>
  internal static bool NaPaginaDePedidos (Uri u) =>
      u.Host.EndsWith ("amazon.com.br", StringComparison.OrdinalIgnoreCase)
      && (u.AbsolutePath.Contains ("order-history", StringComparison.OrdinalIgnoreCase)
          || u.AbsolutePath.Contains ("your-orders", StringComparison.OrdinalIgnoreCase));

  /// <summary>Lista os envios da primeira página de pedidos, ou <c>null</c> se o login expirou.</summary>
  internal static async Task<(List<EnvioAmazon>? Envios, Func<string, Task<RastreioAmazon?>> Rastrear, Action Fechar)>
      AbrirAsync (IntPtr janela)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    ctl.IsVisible = false;
    var web = ctl.CoreWebView2;
    void Fechar () => ctl.Close ();
    Task<RastreioAmazon?> Rastrear (string link) => RastrearAsync (web, link);

    if (!await NavegarAsync (web, PaginaPedidos))
      throw new HttpRequestException ("A Amazon não respondeu.");
    var u = new Uri (web.Source);
    if (u.AbsolutePath.Contains ("validateCaptcha", StringComparison.OrdinalIgnoreCase))
      throw new InvalidOperationException ("A Amazon pediu uma verificação — clique em Conectar Amazon e confira.");
    if (!NaPaginaDePedidos (u))
      return (null, Rastrear, Fechar);
    // Ainda logado: guarda os cookies de login renovados (senão somem ao fechar o app).
    await ConexaoForm.GuardarSessaoAsync (web.CookieManager, u);

    var json = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync (ScriptPedidos)) ?? "[]";
    var envios = new List<EnvioAmazon> ();
    using var doc = JsonDocument.Parse (json);
    foreach (var e in doc.RootElement.EnumerateArray ())
    {
      var pedido = e.GetProperty ("pedido").GetString () ?? "";
      var n = e.GetProperty ("n").GetInt32 ();
      envios.Add (new EnvioAmazon (
          n > 0 ? $"AMZ {pedido} ({n + 1})" : $"AMZ {pedido}",
          Limpar (e.GetProperty ("titulo").GetString ()),
          Limpar (e.GetProperty ("status").GetString ()),
          e.GetProperty ("link").GetString () is { Length: > 0 } l ? new Uri (u, l).ToString () : null,
          Data (e.GetProperty ("data").GetString (), DateTime.Today)));
    }
    return (envios, Rastrear, Fechar);
  }

  /// <summary>Entregue / Devolvido / Cancelado: não precisa mais consultar.</summary>
  internal static bool Final (string status) =>
      Regex.IsMatch (status, @"^(Entregue|Devolvid|Reembolsad|Cancelad|Pedido cancelad)", RegexOptions.IgnoreCase);

  private static async Task<RastreioAmazon?> RastrearAsync (CoreWebView2 web, string link)
  {
    if (!await NavegarAsync (web, link))
      return null;
    await Task.Delay (800);
    var json = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync (ScriptRastreio));
    if (string.IsNullOrEmpty (json))
      return null;
    using var doc = JsonDocument.Parse (json);
    var r = doc.RootElement;

    // Eventos: cabeçalho de dia ("quinta-feira, 4 de dezembro") seguido de hora + mensagem + local.
    var eventos = new List<Evento> ();
    DateTime? dia = null;
    foreach (var e in r.GetProperty ("eventos").EnumerateArray ())
    {
      var tipo = e.GetProperty ("t").GetString ();
      var texto = Limpar (e.GetProperty ("v").GetString ());
      if (tipo == "dia")
        dia = Data (texto, DateTime.Today) ?? dia;
      else if (tipo == "ev" && dia is { } d && texto.Length > 0)
      {
        var hora = Limpar (e.GetProperty ("h").GetString ());
        // "10:12 AM" / "3:47 PM" (às vezes "14:32"; alguns eventos vêm sem hora).
        var quando = DateTime.TryParseExact (hora.Replace (' ', ' ').ToUpperInvariant (), new[] { "h:mm tt", "hh:mm tt", "H:mm", "HH:mm" },
            CultureInfo.InvariantCulture, DateTimeStyles.None, out var h) ? d.Date + h.TimeOfDay : d.Date;
        var local = Limpar (e.GetProperty ("l").GetString ());
        eventos.Add (new Evento (quando, local.Length > 0 ? $"{texto} - {local}" : texto));
      }
    }
    return new RastreioAmazon (eventos.OrderByDescending (e => e.Quando).ToList (),
        Limpar (r.GetProperty ("status").GetString ()) is { Length: > 0 } s ? s : null,
        Limpar (r.GetProperty ("previsao").GetString ()) is { Length: > 0 } p ? p : null,
        Limpar (r.GetProperty ("transportadora").GetString ()) is { Length: > 0 } t ? t : null);
  }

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

  private static string Limpar (string? s) => Regex.Replace (s ?? "", @"\s+", " ").Trim ();

  /// <summary>"3 de dezembro de 2026", "quinta-feira, 4 de dezembro", "hoje", "ontem".</summary>
  internal static DateTime? Data (string? texto, DateTime hoje)
  {
    if (string.IsNullOrWhiteSpace (texto))
      return null;
    var t = texto.ToLowerInvariant ();
    if (t.Contains ("hoje"))
      return hoje.Date;
    if (t.Contains ("ontem"))
      return hoje.Date.AddDays (-1);
    var m = Regex.Match (t, @"\b(\d{1,2})(?: de)? (" + string.Join ("|", MercadoLivre.Meses) + @")(?: de (\d{4}))?");
    if (!m.Success)
      return null;
    var dia = int.Parse (m.Groups[1].Value);
    var mes = Array.IndexOf (MercadoLivre.Meses, m.Groups[2].Value) + 1;
    var ano = m.Groups[3].Success ? int.Parse (m.Groups[3].Value) : hoje.Year;
    if (dia > DateTime.DaysInMonth (ano, mes))
      return null;
    var data = new DateTime (ano, mes, dia);
    if (!m.Groups[3].Success && data > hoje.AddDays (60))
      data = data.AddYears (-1);
    return data;
  }

  /// <summary>Lê os cartões de pedido da página "Seus pedidos" (um item por envio).</summary>
  private const string ScriptPedidos = """
    (() => {
      const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
      const cards = [...document.querySelectorAll('.order-card, .js-order-card, .a-box-group.order')];
      const out = [];
      for (const c of cards) {
        const t = txt(c);
        const pedido = (t.match(/\d{3}-\d{7}-\d{7}/) || [''])[0];
        if (!pedido) continue;
        const data = (t.match(/PEDIDO (?:REALIZADO|FEITO)\s*\n?\s*([^\n]+)/i) || ['', ''])[1];
        let envios = [...c.querySelectorAll('.delivery-box, .shipment')];
        if (envios.length === 0) envios = [c];
        envios.forEach((s, n) => {
          const status = txt(s.querySelector('.delivery-box__primary-text, .yohtmlc-shipment-status-primaryText, .js-shipment-info-container .a-text-bold'))
            || ((txt(s).match(/^(Entregue[^\n]*|Chegar[^\n]*|Chega[^\n]*|A caminho[^\n]*|Enviado[^\n]*|Pedido [^\n]*|Saiu para entrega[^\n]*|Devolvido[^\n]*|Reembolsado[^\n]*|Cancelado[^\n]*)$/im) || ['', ''])[1]);
          const titulos = [...s.querySelectorAll('.yohtmlc-product-title, .yohtmlc-item a.a-link-normal, a[href*="/dp/"], a[href*="/gp/product/"]')]
            .map(txt).filter(x => x.length > 3);
          const link = [...s.querySelectorAll('a[href]')].map(a => a.getAttribute('href'))
            .find(h => /progress-tracker|ship-track|track-package/i.test(h)) || '';
          out.push({ pedido, n, data, status, titulo: titulos.length > 1 ? titulos[0] + ' (+' + (titulos.length - 1) + ')' : (titulos[0] || ''), link });
        });
      }
      return JSON.stringify(out);
    })()
    """;

  /// <summary>Lê status, previsão, transportadora e eventos da página "Rastrear pacote".</summary>
  private const string ScriptRastreio = """
    (() => {
      const txt = e => e ? (e.innerText || e.textContent || '').trim() : '';
      const status = txt(document.querySelector('#primaryStatus, .pt-status-main-status, .milestone-primaryMessage'));
      const previsao = txt(document.querySelector('#promiseMessage, .pt-promise-main-slot, #secondaryStatus'));
      const transportadora = txt(document.querySelector('#carrierRelatedInfo-container, .carrierRelatedInfo-mfn-providerTitle, .pt-delivery-card-trackingId'));
      const eventos = [];
      // Os eventos ficam na janelinha "Ver todas as atualizações" (já vem na página, escondida).
      for (const e of document.querySelectorAll('.tracking-event-date-header, .tracking-event-message')) {
        if (e.classList.contains('tracking-event-date-header')) { eventos.push({ t: 'dia', v: txt(e.querySelector('.tracking-event-date') || e), h: '', l: '' }); continue; }
        const msg = txt(e);
        if (!msg) continue;
        let linha = e.parentElement;
        while (linha && !linha.querySelector('.tracking-event-time') && !linha.classList.contains('tracking-events-modal-inner')) linha = linha.parentElement;
        const local = txt(e.parentElement && e.parentElement.querySelector('.tracking-event-location'));
        eventos.push({ t: 'ev', v: msg, h: txt(linha && linha.querySelector('.tracking-event-time')), l: local });
      }
      return JSON.stringify({ status, previsao, transportadora, eventos });
    })()
    """;
}
