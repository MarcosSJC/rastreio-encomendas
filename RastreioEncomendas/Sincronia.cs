using System.Net.Http.Json;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using System.Text.Json.Serialization;

namespace RastreioEncomendas;

/// <summary>
///     Conta do Rastreio de Encomendas (usuário e senha): a lista de compras fica igual no PC e no celular.
///     Cada compra tem dois blocos, cada um com a sua hora, e em cada um vale o mais recente: o que a pessoa muda (nome,
///     arquivada, excluída) e a última leitura que deu certo (rastreio). Os logins das lojas não vão: cada aparelho tem os seus.
///     O estado fica em %APPDATA%\RastreioEncomendas\sincronia.json, com o acesso protegido pelo Windows (DPAPI).
/// </summary>
internal sealed class Sincronia
{
  /// <summary>Servidor (Cloudflare). RASTREIO_SERVIDOR troca, para testar com o servidor no PC.</summary>
  internal static string Servidor => Environment.GetEnvironmentVariable ("RASTREIO_SERVIDOR") ?? "https://rastreio.avioes.workers.dev";

  /// <summary>Código que só os apps têm (o mesmo do wrangler.jsonc do servidor): quem só achou o endereço não cria conta.</summary>
  private const string Cadastro = "KfKSmdvRNGhUKLz6rGtpYqzN";

  internal static string Arquivo { get; set; } = Path.Combine (
      Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas", "sincronia.json");

  private static readonly HttpClient Http = new () { Timeout = TimeSpan.FromSeconds (40) };

  private static readonly JsonSerializerOptions Json = new (JsonSerializerDefaults.Web)
  {
    DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull
  };

  public string Usuario { get; set; } = "";

  /// <summary>Acesso dado pelo servidor, protegido pelo Windows.</summary>
  public string Acesso { get; set; } = "";

  /// <summary>Hora do servidor na última rodada: na próxima, ele manda só o que mudou depois.</summary>
  public long Desde { get; set; }

  public DateTime? UltimaEm { get; set; }
  public string? Erro { get; set; }

  /// <summary>Como cada compra estava no servidor na última rodada: o que estiver diferente aqui foi mudado neste PC.</summary>
  public Dictionary<string, Marca> Marcas { get; set; } = new ();

  /// <summary>Como cada configuração compartilhada estava no servidor na última rodada (nome → valor).</summary>
  public Dictionary<string, string> MarcasAjustes { get; set; } = new ();

  internal sealed class Marca
  {
    public string Apelido { get; set; } = "";
    public bool Arquivado { get; set; }
    public bool Apagado { get; set; }
    public long EditadoEm { get; set; }
    public long RastreadoEm { get; set; }
  }

  [JsonIgnore]
  internal bool Conectada => Acesso.Length > 0;

  internal static Sincronia Carregar ()
  {
    try
    {
      if (File.Exists (Arquivo))
        return JsonSerializer.Deserialize<Sincronia> (File.ReadAllText (Arquivo)) ?? new ();
    }
    catch
    {
      // arquivo estragado: começa desconectado
    }
    return new ();
  }

  internal void Salvar ()
  {
    Directory.CreateDirectory (Path.GetDirectoryName (Arquivo)!);
    var tmp = Arquivo + ".tmp";
    File.WriteAllText (tmp, JsonSerializer.Serialize (this, new JsonSerializerOptions { WriteIndented = true }));
    File.Move (tmp, Arquivo, true);
  }

  private string Token ()
  {
    try
    {
      return Encoding.UTF8.GetString (ProtectedData.Unprotect (Convert.FromBase64String (Acesso), null, DataProtectionScope.CurrentUser));
    }
    catch
    {
      return "";
    }
  }

  // ---------------------------------------------------------------- conta

  /// <summary>Entra (ou cria a conta) e guarda o acesso. A lista começa do zero: a primeira rodada junta a deste PC com a da conta.</summary>
  internal async Task EntrarAsync (string usuario, string senha, bool criar)
  {
    var r = await PedirAsync (criar ? "/api/conta" : "/api/entrar", new { usuario, senha, app = true, cadastro = Cadastro }, null);
    Usuario = r.GetProperty ("usuario").GetString () ?? usuario;
    Acesso = Convert.ToBase64String (ProtectedData.Protect (Encoding.UTF8.GetBytes (r.GetProperty ("token").GetString ()!), null,
        DataProtectionScope.CurrentUser));
    Desde = 0;
    Marcas.Clear ();
    MarcasAjustes.Clear ();
    Erro = null;
    UltimaEm = null;
    Salvar ();
  }

  internal async Task TrocarSenhaAsync (string atual, string nova)
  {
    var r = await PedirAsync ("/api/senha", new { atual, nova }, Token ());
    Acesso = Convert.ToBase64String (ProtectedData.Protect (Encoding.UTF8.GetBytes (r.GetProperty ("token").GetString ()!), null,
        DataProtectionScope.CurrentUser));
    Salvar ();
  }

  /// <summary>Sai da conta neste PC (a lista daqui fica como está).</summary>
  internal void Sair ()
  {
    Acesso = "";
    Desde = 0;
    Marcas.Clear ();
    MarcasAjustes.Clear ();
    Erro = null;
    Salvar ();
  }

  /// <summary>O servidor respondeu com erro (a mensagem já é para a pessoa). <see cref="Acesso" /> = precisa entrar de novo.</summary>
  internal sealed class Recusa (string mensagem, bool acesso) : Exception (mensagem)
  {
    internal bool Acesso { get; } = acesso;
  }

  private static async Task<JsonElement> PedirAsync (string rota, object corpo, string? token)
  {
    using var msg = new HttpRequestMessage (HttpMethod.Post, Servidor + rota) { Content = JsonContent.Create (corpo, options: Json) };
    if (token is not null)
      msg.Headers.Authorization = new ("Bearer", token);
    HttpResponseMessage resp;
    try
    {
      resp = await Http.SendAsync (msg);
    }
    catch (Exception e) when (e is HttpRequestException or TaskCanceledException)
    {
      throw new Recusa ("Sem conexão com o servidor da conta.", false);
    }
    using (resp)
    {
      var texto = await resp.Content.ReadAsStringAsync ();
      JsonElement r;
      try
      {
        r = JsonDocument.Parse (texto).RootElement.Clone ();
      }
      catch (JsonException)
      {
        throw new Recusa ($"O servidor da conta respondeu {(int)resp.StatusCode}.", false);
      }
      if (!resp.IsSuccessStatusCode)
        throw new Recusa (r.TryGetProperty ("erro", out var e) ? e.GetString () ?? "Erro no servidor." : "Erro no servidor.",
            resp.StatusCode == System.Net.HttpStatusCode.Unauthorized && token is not null);
      return r;
    }
  }

  // ---------------------------------------------------------------- compras

  /// <summary>Uma compra é a mesma nos dois apps pela transportadora e pelo código (ou a chave, quando o código muda: Samsung).</summary>
  internal static string ChaveDe (Pacote p) => $"{p.Transportadora}|{(string.IsNullOrEmpty (p.Chave) ? p.Codigo : p.Chave)}";

  private static long Ms (DateTime? d) => d is { } x ? new DateTimeOffset (x).ToUnixTimeMilliseconds () : 0;
  private static DateTime? Data (long? ms) => ms is > 0 ? DateTimeOffset.FromUnixTimeMilliseconds (ms.Value).LocalDateTime : null;

  /// <summary>Hora da última leitura que deu certo (com erro, a leitura daqui não vale para o outro aparelho).</summary>
  private static long RastreadoEm (Pacote p) => p.Erro is null ? Ms (p.ConsultadoEm) : 0;

  /// <summary>Bloco do rastreio, igual no app do Android: datas em milissegundos.</summary>
  internal sealed record Bloco (
      string Transportadora, string Codigo, string? Chave, string? Link, string? LinkEnvio, string? Pedido, string? Rastreio,
      string? LinkRastreio, string? Previsao, long? PrevisaoInicio, long? PrevisaoFim, long? DataCompra, bool Finalizado, bool AoVivo,
      List<EventoBloco> Eventos);

  internal sealed record EventoBloco (long Quando, string Descricao, bool SemHora = false);

  private sealed record Remota (string Chave, string Apelido, bool Arquivado, bool Apagado, long EditadoEm, Bloco? Rastreio, long RastreadoEm);

  private sealed record Ajuste (string Nome, string Valor, long EditadoEm);

  private sealed record Resposta (long Agora, List<Remota> Compras, List<Ajuste>? Ajustes);

  private static Bloco BlocoDe (Pacote p) => new (p.Transportadora, p.Codigo, p.Chave, p.Link, p.LinkEnvio, p.Pedido, p.Rastreio,
      p.LinkRastreio, p.Previsao, Ms (p.PrevisaoInicio) is > 0 and var i ? i : null, Ms (p.PrevisaoFim) is > 0 and var f ? f : null,
      Ms (p.DataCompra) is > 0 and var c ? c : null, p.Finalizado, p.AoVivo,
      p.Eventos.Select (e => new EventoBloco (Ms (e.Quando), e.Descricao, e.SemHora)).ToList ());

  /// <summary>Põe na compra a leitura feita no outro aparelho.</summary>
  private static void Aplicar (Pacote p, Bloco b, long rastreadoEm)
  {
    p.Codigo = b.Codigo;
    p.Chave = b.Chave ?? p.Chave;
    p.Link = b.Link ?? p.Link;
    p.LinkEnvio = b.LinkEnvio ?? p.LinkEnvio;
    p.Pedido = b.Pedido ?? p.Pedido;
    p.Rastreio = b.Rastreio ?? p.Rastreio;
    p.LinkRastreio = b.LinkRastreio ?? p.LinkRastreio;
    p.Previsao = b.Previsao;
    p.PrevisaoInicio = Data (b.PrevisaoInicio);
    p.PrevisaoFim = Data (b.PrevisaoFim);
    p.DataCompra = Data (b.DataCompra) ?? p.DataCompra;
    p.Finalizado = b.Finalizado;
    p.AoVivo = b.AoVivo;
    // Mais os passos que só este PC tem (pela descrição): os dois apps leem a mesma loja um pouco diferente (o status da lista
    // de compras do ML entra com a hora em que apareceu). Se a leitura do outro apagasse o passo, a próxima daqui o traria de
    // novo e avisaria de novo.
    var remotos = b.Eventos.Select (e => new Evento (Data (e.Quando) ?? DateTime.MinValue, e.Descricao, e.SemHora)).ToList ();
    var nomes = remotos.Select (e => e.Descricao.Trim ()).ToHashSet ();
    var extras = p.Eventos.Where (e => !nomes.Contains (e.Descricao.Trim ())).DistinctBy (e => e.Descricao.Trim ()).ToList ();
    p.Eventos = extras.Count == 0 ? remotos : remotos.Concat (extras).OrderByDescending (e => e.Quando).ToList ();
    p.ConsultadoEm = Data (rastreadoEm);
    p.Erro = null;
  }

  /// <summary>
  ///     Uma rodada: manda o que mudou neste PC e põe na <paramref name="pacotes" /> o que mudou no servidor.
  ///     <paramref name="excluida" /> recebe as compras que o outro aparelho excluiu (para a leitura da loja não trazer de volta).
  ///     Devolve quantas compras mudaram aqui. Chamar na thread da tela: a lista não pode mudar ao mesmo tempo por outro lado.
  ///     <paramref name="ajustes" /> lê as configurações compartilhadas deste PC (nome → valor; ex.: "intervalo" em minutos) e
  ///     <paramref name="ajusteRemoto" /> recebe as que mudaram no outro aparelho.
  /// </summary>
  internal async Task<int> SincronizarAsync (List<Pacote> pacotes, Action<Pacote> excluida,
      Func<Dictionary<string, string>>? ajustes = null, Action<string, string>? ajusteRemoto = null)
  {
    var token = Token ();
    if (token.Length == 0)
      throw new Recusa ("Entre de novo com usuário e senha.", true);
    var agora = DateTimeOffset.Now.ToUnixTimeMilliseconds ();
    var primeira = Desde == 0;
    var enviadas = new List<object> ();
    // Como cada uma estava ao mandar: se a pessoa mudar algo enquanto o servidor responde, a mudança dela fica.
    var fotos = new Dictionary<string, (string Apelido, bool Arquivado)> ();
    var existiam = new HashSet<string> ();
    foreach (var p in pacotes)
    {
      var k = ChaveDe (p);
      if (!existiam.Add (k))
        continue;
      Marcas.TryGetValue (k, out var m);
      fotos[k] = (p.Apelido, p.Arquivado);
      var editou = m is null || m.Apagado || m.Apelido != p.Apelido || m.Arquivado != p.Arquivado;
      var lida = RastreadoEm (p);
      var leu = m is null || lida > m.RastreadoEm;
      if (!editou && !leu)
        continue;
      // Na primeira rodada depois de entrar, o nome e o arquivado da conta valem mais que os daqui.
      var editadoEm = !editou ? m!.EditadoEm : m is null && primeira ? 1 : agora;
      enviadas.Add (new
      {
        chave = k, apelido = p.Apelido, arquivado = p.Arquivado, apagado = false, editadoEm,
        rastreio = leu ? BlocoDe (p) : null, rastreadoEm = leu ? lida : 0
      });
    }
    foreach (var (k, m) in Marcas)
      if (!m.Apagado && !existiam.Contains (k))
        enviadas.Add (new { chave = k, apagado = true, editadoEm = agora });

    // Configurações: manda a que mudou aqui. A que nunca foi para a conta vai com hora 1: se a conta já tem uma, a da conta vale.
    var ajustesAntes = ajustes?.Invoke () ?? new ();
    var ajustesEnviados = ajustesAntes
      .Where (a => !MarcasAjustes.TryGetValue (a.Key, out var m) || m != a.Value)
      .Select (a => new { nome = a.Key, valor = a.Value, editadoEm = MarcasAjustes.ContainsKey (a.Key) ? agora : 1 })
      .ToList ();

    Resposta r;
    try
    {
      r = (await PedirAsync ("/api/sync", new { desde = Desde, compras = enviadas, ajustes = ajustesEnviados }, token))
        .Deserialize<Resposta> (Json)!;
    }
    catch (Recusa e)
    {
      Erro = e.Message;
      if (e.Acesso)
        Acesso = "";
      Salvar ();
      throw;
    }

    var mudaram = 0;
    var atuais = new Dictionary<string, Pacote> ();
    foreach (var p in pacotes)
      atuais.TryAdd (ChaveDe (p), p);
    foreach (var c in r.Compras)
    {
      atuais.TryGetValue (c.Chave, out var p);
      Marcas.TryGetValue (c.Chave, out var antes);
      Marcas[c.Chave] = new Marca
      {
        Apelido = c.Apelido, Arquivado = c.Arquivado, Apagado = c.Apagado, EditadoEm = c.EditadoEm, RastreadoEm = c.RastreadoEm
      };
      if (c.Apagado)
      {
        if (p is not null)
        {
          pacotes.Remove (p);
          excluida (p);
          mudaram++;
        }
        continue;
      }
      if (p is null)
      {
        // Existia ao mandar e sumiu enquanto o servidor respondia: a pessoa excluiu agora; vai na próxima rodada.
        if (existiam.Contains (c.Chave) || c.Rastreio is null)
        {
          if (existiam.Contains (c.Chave))
            Marcas[c.Chave].Apagado = false;
          else
            Marcas.Remove (c.Chave);
          continue;
        }
        p = new Pacote { Transportadora = c.Rastreio.Transportadora, Codigo = c.Rastreio.Codigo };
        Aplicar (p, c.Rastreio, c.RastreadoEm);
        p.Apelido = c.Apelido;
        p.Arquivado = c.Arquivado;
        pacotes.Add (p);
        atuais[c.Chave] = p;
        mudaram++;
        continue;
      }
      var foto = fotos.TryGetValue (c.Chave, out var f) ? f : (antes?.Apelido ?? p.Apelido, antes?.Arquivado ?? p.Arquivado);
      var mexeuAgora = p.Apelido != foto.Item1 || p.Arquivado != foto.Item2;
      if (!mexeuAgora && (p.Apelido != c.Apelido || p.Arquivado != c.Arquivado))
      {
        p.Apelido = c.Apelido;
        p.Arquivado = c.Arquivado;
        mudaram++;
      }
      if (c.Rastreio is not null && c.RastreadoEm > RastreadoEm (p))
      {
        Aplicar (p, c.Rastreio, c.RastreadoEm);
        mudaram++;
      }
    }
    var ajustesAgora = ajustes?.Invoke () ?? new ();
    foreach (var a in r.Ajustes ?? new ())
    {
      MarcasAjustes[a.Nome] = a.Valor;
      ajustesAntes.TryGetValue (a.Nome, out var antes);
      ajustesAgora.TryGetValue (a.Nome, out var atual);
      // Se a pessoa mudou enquanto o servidor respondia, a mudança dela fica (vai na próxima rodada).
      if (antes == atual && atual != a.Valor)
        ajusteRemoto?.Invoke (a.Nome, a.Valor);
    }
    Desde = r.Agora;
    UltimaEm = DateTime.Now;
    Erro = null;
    Salvar ();
    return mudaram;
  }
}
