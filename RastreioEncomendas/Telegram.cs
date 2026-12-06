using System.Net.Http.Json;
using System.Text.Json;

namespace RastreioEncomendas;

/// <summary>
///     Manda os avisos por um bot do Telegram que a própria pessoa cria no @BotFather (gratuito e oficial).
///     O app só precisa do token do bot e do número da conversa com ela.
/// </summary>
internal static class Telegram
{
  internal const string BotFather = "https://t.me/BotFather";

  private static readonly HttpClient Http = new () { Timeout = TimeSpan.FromSeconds (30) };
  private static readonly object Trava = new ();

  /// <summary>Um envio de cada vez, na ordem dos avisos.</summary>
  private static Task s_fila = Task.CompletedTask;

  private static string Api (string token, string metodo) => $"https://api.telegram.org/bot{token.Trim ()}/{metodo}";

  /// <summary>Nome do bot (ex.: "MeusPacotesBot"), ou <c>null</c> se o token não vale.</summary>
  internal static async Task<string?> NomeDoBotAsync (string token)
  {
    try
    {
      using var doc = JsonDocument.Parse (await Http.GetStringAsync (Api (token, "getMe")));
      return doc.RootElement.GetProperty ("ok").GetBoolean ()
          ? doc.RootElement.GetProperty ("result").GetProperty ("username").GetString ()
          : null;
    }
    catch
    {
      return null;
    }
  }

  /// <summary>Conversa de quem mandou a última mensagem para o bot (ex.: /start), se houver.</summary>
  internal static async Task<(long Chat, string Nome)?> UltimaConversaAsync (string token)
  {
    try
    {
      using var doc = JsonDocument.Parse (await Http.GetStringAsync (Api (token, "getUpdates")));
      if (!doc.RootElement.GetProperty ("ok").GetBoolean ())
        return null;
      (long, string)? achada = null;
      foreach (var u in doc.RootElement.GetProperty ("result").EnumerateArray ())
        if (u.TryGetProperty ("message", out var m) && m.TryGetProperty ("chat", out var c)
            && c.TryGetProperty ("type", out var tipo) && tipo.GetString () == "private")
          achada = (c.GetProperty ("id").GetInt64 (),
              c.TryGetProperty ("first_name", out var n) ? n.GetString () ?? "" : "");
      return achada;
    }
    catch
    {
      return null;
    }
  }

  internal static async Task<bool> EnviarAsync (string token, long chat, string texto)
  {
    try
    {
      using var r = await Http.PostAsJsonAsync (Api (token, "sendMessage"), new { chat_id = chat, text = texto });
      return r.IsSuccessStatusCode;
    }
    catch
    {
      return false;
    }
  }

  /// <summary>Coloca na fila (não trava o app; se falhar, o aviso continua no histórico do app).</summary>
  internal static void Enfileirar (string token, long chat, string texto)
  {
    lock (Trava)
      s_fila = s_fila.ContinueWith (async _ =>
      {
        await EnviarAsync (token, chat, texto);
        await Task.Delay (TimeSpan.FromSeconds (1));
      }, TaskScheduler.Default).Unwrap ();
  }
}
