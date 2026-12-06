using System.Text.Json;

namespace RastreioEncomendas;

/// <summary>Um aviso que apareceu perto do relógio, guardado para consultar depois.</summary>
/// <remarks><see cref="Refs" />: encomendas que geraram o aviso ("pacote:código" ou "portaria:chave").</remarks>
internal sealed record AvisoSalvo (DateTime Quando, string Titulo, string Texto, List<string>? Refs = null);

/// <summary>Histórico dos avisos (arquivo local, só neste PC).</summary>
internal static class Avisos
{
  private const int Maximo = 500;

  private static readonly string Arquivo = Path.Combine (
      Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas", "avisos.json");

  internal static List<AvisoSalvo> Carregar ()
  {
    try
    {
      if (File.Exists (Arquivo))
        return JsonSerializer.Deserialize<List<AvisoSalvo>> (File.ReadAllText (Arquivo)) ?? new ();
    }
    catch
    {
      // arquivo corrompido: começa vazio
    }
    return new ();
  }

  internal static void Salvar (List<AvisoSalvo> lista)
  {
    // Guarda só os mais recentes.
    if (lista.Count > Maximo)
      lista.RemoveRange (0, lista.Count - Maximo);
    Directory.CreateDirectory (Path.GetDirectoryName (Arquivo)!);
    File.WriteAllText (Arquivo, JsonSerializer.Serialize (lista, new JsonSerializerOptions { WriteIndented = true }));
  }
}
