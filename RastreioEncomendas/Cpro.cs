using System.Globalization;
using System.Text.Json;
using System.Text.RegularExpressions;
using Microsoft.Web.WebView2.Core;

namespace RastreioEncomendas;

/// <summary>Uma encomenda registrada na portaria do condomínio (CPRO).</summary>
internal sealed record EncomendaPortaria (
    DateTime Recebido, string? Porteiro, string Descricao, string? Destinatario,
    bool Retirado, DateTime? Baixa, string? RetiradoPor)
{
  /// <summary>Identifica a encomenda entre uma leitura e outra (para avisar só das novas).</summary>
  public string Chave => Recebido.ToString ("yyyyMMddHHmmss", CultureInfo.InvariantCulture) + "|" + Descricao;

  /// <summary>Códigos de rastreio escritos na descrição pela portaria (ex.: "1 PACOTE AMAZON TBR123456789").</summary>
  public IEnumerable<string> Codigos =>
      Regex.Matches (Descricao, @"\b[A-Z]{2,4}\d{8,}[A-Z]{0,2}\b|\b\d{10,}\b").Select (m => m.Value);
}

/// <summary>
///     Lê o "Relatório Encomendas" do CPRO (site da administradora do condomínio) com o login guardado pelo
///     navegador interno. Só lê a tabela que a página mostra.
/// </summary>
internal static class Cpro
{
  internal const string Pagina = "https://acessar.cpro.com.br/relatorio-encomendas.php?Dashboard";

  /// <summary>Logado = abriu o relatório de encomendas (e não a tela de login).</summary>
  internal static bool NoRelatorio (Uri u) =>
      u.Host.EndsWith ("cpro.com.br", StringComparison.OrdinalIgnoreCase)
      && u.AbsolutePath.Contains ("relatorio-encomendas", StringComparison.OrdinalIgnoreCase);

  private static readonly string Arquivo = Path.Combine (
      Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas", "portaria.json");

  internal static List<EncomendaPortaria> Carregar ()
  {
    try
    {
      if (File.Exists (Arquivo))
        return JsonSerializer.Deserialize<List<EncomendaPortaria>> (File.ReadAllText (Arquivo)) ?? new ();
    }
    catch
    {
      // arquivo corrompido: começa vazio
    }
    return new ();
  }

  internal static void Salvar (List<EncomendaPortaria> lista)
  {
    Directory.CreateDirectory (Path.GetDirectoryName (Arquivo)!);
    File.WriteAllText (Arquivo, JsonSerializer.Serialize (lista, new JsonSerializerOptions { WriteIndented = true }));
  }

  /// <summary>Encomendas da tabela, ou <c>null</c> se o login expirou.</summary>
  internal static async Task<List<EncomendaPortaria>?> LerAsync (IntPtr janela)
  {
    var amb = await MercadoLivre.AmbienteAsync ();
    var ctl = await amb.CreateCoreWebView2ControllerAsync (janela);
    try
    {
      ctl.IsVisible = false;
      var web = ctl.CoreWebView2;
      var pronto = new TaskCompletionSource<bool> ();
      web.NavigationCompleted += (_, e) => pronto.TrySetResult (e.IsSuccess);
      web.Navigate (Pagina);
      if (await Task.WhenAny (pronto.Task, Task.Delay (TimeSpan.FromSeconds (40))) != pronto.Task)
        throw new HttpRequestException ("O CPRO não respondeu.");
      if (web.Source is not { } fonte || !NoRelatorio (new Uri (fonte)))
        return null;
      await ProlongarSessaoAsync (web);

      // A tabela pode ser montada depois da página: tenta por alguns segundos.
      for (var i = 0; i < 20; i++)
      {
        var json = JsonSerializer.Deserialize<string?> (await web.ExecuteScriptAsync (Script));
        if (json is { Length: > 2 } && json != "[]")
          return Ler (json);
        await Task.Delay (1000);
      }
      return new List<EncomendaPortaria> ();
    }
    finally
    {
      ctl.Close ();
    }
  }

  /// <summary>
  ///     O CPRO guarda o login num cookie que some ao fechar o navegador. A cada leitura com sucesso o app o
  ///     regrava para durar o máximo aceito (400 dias), inclusive se o site tiver trocado o cookie.
  /// </summary>
  private static async Task ProlongarSessaoAsync (CoreWebView2 web)
  {
    try
    {
      var cookies = web.CookieManager;
      foreach (var c in await cookies.GetCookiesAsync ("https://acessar.cpro.com.br"))
        if (c.IsSession || c.Name.Equals ("PHPSESSID", StringComparison.OrdinalIgnoreCase))
        {
          c.Expires = DateTime.Now.AddDays (400);
          cookies.AddOrUpdateCookie (c);
        }
    }
    catch
    {
      // não conseguiu regravar: vale o prazo anterior
    }
  }

  private static List<EncomendaPortaria> Ler (string json)
  {
    var lista = new List<EncomendaPortaria> ();
    using var doc = JsonDocument.Parse (json);
    foreach (var l in doc.RootElement.EnumerateArray ())
    {
      string C (string nome) => l.TryGetProperty (nome, out var v) ? v.GetString () ?? "" : "";
      var (recebido, porteiro) = DataEPessoa (C ("recebido"));
      if (recebido is null)
        continue;
      var (baixa, _) = DataEPessoa (C ("baixa"));
      var descricao = Regex.Replace (C ("descricao"), @"\s+", " ").Trim ();
      lista.Add (new EncomendaPortaria (recebido.Value, porteiro, descricao,
          Linhas (C ("destinatario")).FirstOrDefault (),
          C ("retirado").Trim ().StartsWith ("Sim", StringComparison.OrdinalIgnoreCase),
          baixa, Linhas (C ("retiradoPor")).FirstOrDefault ()));
    }
    return lista;
  }

  private static string[] Linhas (string s) =>
      s.Split ('\n', StringSplitOptions.RemoveEmptyEntries | StringSplitOptions.TrimEntries);

  /// <summary>"05/12/2026\n10:31:37\nNOME" → data e hora + quem registrou.</summary>
  private static (DateTime?, string?) DataEPessoa (string celula)
  {
    var m = Regex.Match (celula, @"(\d{2}/\d{2}/\d{4})\s*(\d{2}:\d{2}(?::\d{2})?)?");
    if (!m.Success)
      return (null, null);
    var texto = m.Groups[2].Success ? m.Groups[1].Value + " " + m.Groups[2].Value : m.Groups[1].Value;
    if (!DateTime.TryParseExact (texto, new[] { "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm", "dd/MM/yyyy" },
            CultureInfo.InvariantCulture, DateTimeStyles.None, out var d))
      return (null, null);
    var pessoa = Linhas (celula[(m.Index + m.Length)..]).FirstOrDefault ();
    return (d, pessoa);
  }

  /// <summary>Lê a tabela pelos títulos das colunas (Recebido Em, Descrição, Destinatário, Retirado…).</summary>
  private const string Script = """
    (() => {
      const norm = s => (s || '').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().trim();
      for (const t of document.querySelectorAll('table')) {
        const cab = [...t.querySelectorAll('thead th')].map(th => norm(th.innerText));
        const col = n => cab.findIndex(c => c.startsWith(n));
        if (col('recebido') < 0 || col('descricao') < 0) continue;
        const idx = { recebido: col('recebido'), descricao: col('descricao'), destinatario: col('destinatario'),
                      retirado: col('retirado'), baixa: col('baixa'), retiradoPor: col('retirado por') };
        if (idx.retirado === idx.retiradoPor) idx.retirado = cab.findIndex(c => c === 'retirado');
        const out = [];
        for (const tr of t.querySelectorAll('tbody tr')) {
          const td = [...tr.children];
          if (td.length < cab.length - 2) continue;
          const o = {};
          for (const k in idx) o[k] = idx[k] >= 0 && td[idx[k]] ? td[idx[k]].innerText : '';
          out.push(o);
        }
        return JSON.stringify(out);
      }
      return '[]';
    })()
    """;
}
