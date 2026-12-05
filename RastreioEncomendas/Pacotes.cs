using System.Text.Json;

namespace RastreioEncomendas;

/// <summary>Um evento do histórico de rastreio.</summary>
internal sealed record Evento (DateTime Quando, string Descricao);

/// <summary>Uma encomenda cadastrada pelo usuário.</summary>
internal sealed class Pacote
{
  public string Codigo { get; set; } = "";
  public string Apelido { get; set; } = "";
  public string Transportadora { get; set; } = "Shopee";
  public List<Evento> Eventos { get; set; } = new ();
  public DateTime? ConsultadoEm { get; set; }
  public string? Erro { get; set; }

  public bool Entregue => Eventos.Count > 0 && Eventos[0].Descricao.StartsWith ("Pedido entregue", StringComparison.OrdinalIgnoreCase);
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
  }
}
