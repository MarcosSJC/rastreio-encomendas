using System.Text.Json;
using Microsoft.Win32;

namespace RastreioEncomendas;

/// <summary>Preferências do app, em %APPDATA%\RastreioEncomendas\config.json.</summary>
internal sealed class Configuracoes
{
  public bool IniciarMinimizado { get; set; }

  /// <summary>De quanto em quanto tempo verificar os pacotes (minutos).</summary>
  public int IntervaloMinutos { get; set; } = 60;

  /// <summary>Larguras das colunas que ele ajustou ("lista"/"historico"), em pixels a 100%.</summary>
  public Dictionary<string, int[]> LargurasColunas { get; set; } = new ();

  /// <summary>Tamanho da letra de cada tabela (lista, historico, portaria, avisos), em pontos.</summary>
  public Dictionary<string, float> TamanhoFonte { get; set; } = new ();

  /// <summary>Alinhamento do texto de cada coluna (0 = esquerda, 1 = centro, 2 = direita), por tabela.</summary>
  public Dictionary<string, int[]> Alinhamento { get; set; } = new ();

  /// <summary>Ordem das colunas na tela ("lista"/"historico"): posição de cada coluna.</summary>
  public Dictionary<string, int[]> OrdemColunas { get; set; } = new ();

  /// <summary>Conta da Amazon conectada (login feito na janela do app).</summary>
  public bool AmazonConectado { get; set; }

  /// <summary>Pedidos da Amazon que o usuário excluiu (não voltam sozinhos).</summary>
  public List<string> AmazonIgnorados { get; set; } = new ();

  /// <summary>Conta da Shopee conectada (login feito na janela do app).</summary>
  public bool ShopeeConectado { get; set; }

  /// <summary>Última leitura da conta da Shopee (que é espaçada: ver <see cref="ShopeeConta.HoraDeLer" />).</summary>
  public DateTime ShopeeLidaEm { get; set; }

  /// <summary>Leituras seguidas da Shopee que caíram na tela de login.</summary>
  public int ShopeeQuedas { get; set; }

  /// <summary>A Shopee pediu uma verificação (captcha) e espera o usuário resolver.</summary>
  public bool ShopeeVerificar { get; set; }

  public bool UltrafarmaConectado { get; set; }

  public bool SamsungConectado { get; set; }

  public List<string> SamsungIgnorados { get; set; } = new ();

  public List<string> UltrafarmaIgnorados { get; set; } = new ();

  /// <summary>Compras da Shopee que o usuário excluiu (não voltam sozinhas).</summary>
  public List<string> ShopeeIgnorados { get; set; } = new ();

  /// <summary>Portaria do condomínio (CPRO) conectada.</summary>
  public bool CproConectado { get; set; }

  /// <summary>Encomendas da portaria arquivadas pelo usuário (chave da encomenda).</summary>
  public List<string> PortariaArquivados { get; set; } = new ();

  /// <summary>Encomendas da portaria excluídas pelo usuário (não voltam sozinhas).</summary>
  public List<string> PortariaExcluidos { get; set; } = new ();

  /// <summary>Encomendas da portaria já avisadas perto do relógio.</summary>
  public List<string> PortariaAvisados { get; set; } = new ();

  /// <summary>Avisos até este momento já foram vistos no histórico (os depois disso contam como novos).</summary>
  public DateTime AvisosVistosAte { get; set; }

  /// <summary>Avisar só quando uma compra é entregue (e quando chega algo na portaria), não a cada atualização.</summary>
  public bool AvisarSoEntregas { get; set; }

  /// <summary>Chave do PacoteVício (Correios), protegida pelo Windows.</summary>
  public string PacoteVicioChaveProtegida { get; set; } = "";

  /// <summary>Mandar os avisos também pelo Telegram (bot criado pela própria pessoa).</summary>
  public bool TelegramAtivo { get; set; }

  /// <summary>Token do bot (fica só neste PC).</summary>
  public string TelegramToken { get; set; } = "";

  /// <summary>Conversa para onde os avisos vão.</summary>
  public long TelegramChat { get; set; }

  /// <summary>Horários em que a portaria entrega encomendas: na hora, o app lembra de ir retirar.</summary>
  public List<LembreteRetirada> LembretesRetirada { get; set; } = new ();

  /// <summary>Só lembrar quando houver encomenda esperando na portaria.</summary>
  public bool LembrarSoComEncomenda { get; set; } = true;

  /// <summary>Mandar os avisos também por e-mail.</summary>
  public bool EmailAtivo { get; set; }

  /// <summary>Conta que envia (ex.: Gmail da própria pessoa).</summary>
  public string EmailConta { get; set; } = "";

  /// <summary>Para onde os avisos vão (vazio = a própria conta).</summary>
  public string EmailPara { get; set; } = "";

  /// <summary>Senha de app da conta, protegida pelo Windows (só este usuário neste PC consegue ler).</summary>
  public string EmailSenhaProtegida { get; set; } = "";

  /// <summary>Conta do Rastreaê conectada (login feito na janela do app).</summary>
  public bool RastreaeConectado { get; set; }

  /// <summary>Encomendas do Rastreaê que o usuário excluiu (não voltam sozinhas).</summary>
  public List<string> RastreaeIgnorados { get; set; } = new ();

  /// <summary>Compras do Mercado Livre que o usuário removeu da lista (não voltam sozinhas).</summary>
  public List<string> MercadoLivreIgnorados { get; set; } = new ();

  private static readonly string Arquivo = Path.Combine (
      Environment.GetFolderPath (Environment.SpecialFolder.ApplicationData), "RastreioEncomendas", "config.json");

  public static Configuracoes Carregar ()
  {
    try
    {
      if (File.Exists (Arquivo))
        return JsonSerializer.Deserialize<Configuracoes> (File.ReadAllText (Arquivo)) ?? new ();
    }
    catch
    {
      // ignora arquivo inválido
    }
    return new ();
  }

  public void Salvar ()
  {
    try
    {
      Directory.CreateDirectory (Path.GetDirectoryName (Arquivo)!);
      File.WriteAllText (Arquivo, JsonSerializer.Serialize (this, new JsonSerializerOptions { WriteIndented = true }));
    }
    catch
    {
      // sem permissão de escrita: a opção vale só até fechar o app
    }
  }
}

/// <summary>Um horário de retirada na portaria e os dias em que vale (0 = domingo … 6 = sábado).</summary>
internal sealed class LembreteRetirada
{
  public string Hora { get; set; } = "08:00";
  public List<int> Dias { get; set; } = new ();
}

/// <summary>Entrada "Rastreio de Encomendas" em HKCU\...\Run, apontando para o exe atual.</summary>
internal static class Inicializacao
{
  private const string Chave = @"Software\Microsoft\Windows\CurrentVersion\Run";
  private const string Nome = "RastreioEncomendas";

  private static string Comando => "\"" + Environment.ProcessPath + "\"";

  public static bool Ativo
  {
    get
    {
      using var k = Registry.CurrentUser.OpenSubKey (Chave);
      return k?.GetValue (Nome) is string;
    }
    set
    {
      using var k = Registry.CurrentUser.CreateSubKey (Chave);
      if (value)
        k.SetValue (Nome, Comando);
      else
        k.DeleteValue (Nome, false);
    }
  }

  /// <summary>Se a opção estiver ligada, garante que a entrada aponta para este exe (caso ele tenha mudado de lugar).</summary>
  public static void Sincronizar ()
  {
    try
    {
      using var k = Registry.CurrentUser.OpenSubKey (Chave, true);
      if (k?.GetValue (Nome) is string atual && !string.Equals (atual, Comando, StringComparison.OrdinalIgnoreCase))
        k.SetValue (Nome, Comando);
    }
    catch
    {
      // sem acesso ao registro: deixa como está
    }
  }
}
