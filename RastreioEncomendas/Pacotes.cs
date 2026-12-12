using System.Text.Json;

namespace RastreioEncomendas;

/// <summary>Um evento do histórico de rastreio.</summary>
/// <param name="SemHora">A transportadora só informa o dia (a hora não aparece na tela).</param>
internal sealed record Evento (DateTime Quando, string Descricao, bool SemHora = false)
{
  internal string QuandoTexto => Quando.ToString (SemHora ? "dd/MM" : "dd/MM HH:mm");
}

/// <summary>Uma encomenda cadastrada pelo usuário.</summary>
internal sealed class Pacote
{
  public string Codigo { get; set; } = "";
  public string Apelido { get; set; } = "";
  public string Transportadora { get; set; } = "Shopee";
  public List<Evento> Eventos { get; set; } = new ();
  public DateTime? ConsultadoEm { get; set; }
  public string? Erro { get; set; }

  /// <summary>Dia da compra (Mercado Livre: página do pedido; Shopee: primeiro evento do rastreio).</summary>
  public DateTime? DataCompra { get; set; }

  /// <summary>Link da página do pedido (Mercado Livre, Samsung).</summary>
  public string? Link { get; set; }

  /// <summary>Mercado Livre: página do envio (detalhe com o mapa).</summary>
  public string? LinkEnvio { get; set; }

  /// <summary>Mercado Livre: saiu para entrega — a página do envio mostra o entregador no mapa.</summary>
  public bool AoVivo { get; set; }

  /// <summary>Código de rastreio da transportadora quando o código do app é o pedido (Amazon: "TBR…").</summary>
  public string? Rastreio { get; set; }

  /// <summary>Página de rastreio da transportadora (Ultrafarma: Packslog), para abrir no navegador.</summary>
  public string? LinkRastreio { get; set; }

  /// <summary>Número do pedido na loja quando a compra veio da conta (Samsung).</summary>
  public string? Pedido { get; set; }

  /// <summary>Previsão de entrega como a loja escreve (Mercado Livre: "Chegará amanhã").</summary>
  public string? Previsao { get; set; }

  /// <summary>Previsão de entrega em datas (um dia, ou "entre" início e fim).</summary>
  public DateTime? PrevisaoInicio { get; set; }

  public DateTime? PrevisaoFim { get; set; }

  /// <summary>Texto da coluna "Previsão de entrega".</summary>
  public string TextoPrevisao
  {
    get
    {
      if (Entregue)
        return "";
      if (PrevisaoInicio is { } i)
        return PrevisaoFim is { } f && f.Date != i.Date
            ? (i.Month == f.Month ? $"{i:dd} a {f:dd/MM/yyyy}" : $"{i:dd/MM} a {f:dd/MM/yyyy}")
            : $"{i:dd/MM/yyyy}";
      var t = Previsao?.Trim () ?? "";
      return t.StartsWith ("Chegará ", StringComparison.OrdinalIgnoreCase) ? t[8..] : t;
    }
  }

  /// <summary>Chave usada na consulta quando ela não é o próprio código (Samsung: TRACKING_NO do link).</summary>
  public string? Chave { get; set; }

  /// <summary>Arquivada pelo usuário: some da lista (a não ser com "Mostrar arquivados").</summary>
  public bool Arquivado { get; set; }

  /// <summary>Marcado quando a compra saiu da lista "em andamento" do Mercado Livre.</summary>
  public bool Finalizado { get; set; }

  public bool DoMercadoLivre => Transportadora == MercadoLivre.Transportadora;

  public bool DoAmazon => Transportadora == Amazon.Transportadora;

  public bool DaUltrafarma => Transportadora == Ultrafarma.Transportadora;

  public bool DoRastreae => Transportadora == Rastreae.Transportadora;

  public bool Entregue => Finalizado
                          || (Eventos.Count > 0 && (Eventos[0].Descricao.StartsWith ("Pedido entregue", StringComparison.OrdinalIgnoreCase)
                                                    || Eventos[0].Descricao.StartsWith ("Entregue", StringComparison.OrdinalIgnoreCase)));
}

/// <summary>Guarda a lista de pacotes em %APPDATA%\RastreioEncomendas\pacotes.json.</summary>
internal static class Armazenamento
{
  private static readonly string Pasta =
      Path.Combine (Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas");

  private static readonly string Arquivo = Path.Combine (Pasta, "pacotes.json");

  private static readonly JsonSerializerOptions Opcoes = new () { WriteIndented = true };

  public static List<Pacote> Carregar ()
  {
    try
    {
      if (File.Exists (Arquivo))
        return JsonSerializer.Deserialize<List<Pacote>> (File.ReadAllText (Arquivo), Opcoes) ?? new ();
    }
    catch
    {
      // arquivo corrompido: começa vazio
    }
    return new ();
  }

  public static void Salvar (List<Pacote> pacotes)
  {
    Directory.CreateDirectory (Pasta);
    var tmp = Arquivo + ".tmp";
    File.WriteAllText (tmp, JsonSerializer.Serialize (pacotes, Opcoes));
    File.Move (tmp, Arquivo, true);
    Salvou?.Invoke ();
  }

  /// <summary>A lista foi gravada (a conta do app manda a mudança uns segundos depois).</summary>
  internal static event Action? Salvou;
}
