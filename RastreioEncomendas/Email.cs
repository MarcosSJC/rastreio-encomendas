using System.Net;
using System.Net.Mail;
using System.Security.Cryptography;
using System.Text;

namespace RastreioEncomendas;

/// <summary>
///     Manda os avisos por e-mail pela própria conta da pessoa (SMTP com "senha de app", como Gmail pede).
///     A senha fica no config.json protegida pelo Windows (DPAPI): só este usuário neste PC consegue ler.
/// </summary>
internal static class Email
{
  internal const string PaginaSenhaGmail = "https://myaccount.google.com/apppasswords";

  private static readonly object Trava = new ();
  private static Task s_fila = Task.CompletedTask;

  internal static string Proteger (string senha) =>
      Convert.ToBase64String (ProtectedData.Protect (Encoding.UTF8.GetBytes (senha), null, DataProtectionScope.CurrentUser));

  private static string Abrir (string protegida)
  {
    try
    {
      return Encoding.UTF8.GetString (ProtectedData.Unprotect (Convert.FromBase64String (protegida), null, DataProtectionScope.CurrentUser));
    }
    catch
    {
      return "";
    }
  }

  /// <summary>Servidor de envio pelo domínio do e-mail.</summary>
  internal static string Servidor (string conta)
  {
    var dominio = conta[(conta.LastIndexOf ('@') + 1)..].Trim ().ToLowerInvariant ();
    return dominio switch
    {
      "gmail.com" or "googlemail.com" => "smtp.gmail.com",
      "outlook.com" or "hotmail.com" or "live.com" or "msn.com" or "outlook.com.br" or "hotmail.com.br" => "smtp-mail.outlook.com",
      "yahoo.com" or "yahoo.com.br" => "smtp.mail.yahoo.com",
      "uol.com.br" => "smtps.uol.com.br",
      "icloud.com" or "me.com" => "smtp.mail.me.com",
      _ => "smtp." + dominio
    };
  }

  internal static bool Ligado (Configuracoes c) =>
      c.EmailAtivo && c.EmailConta.Contains ('@') && c.EmailSenhaProtegida.Length > 0;

  /// <summary>Envia já; devolve a mensagem de erro, ou <c>null</c> se foi.</summary>
  internal static async Task<string?> EnviarAsync (string conta, string senha, string para, string assunto, string texto)
  {
    try
    {
      using var smtp = new SmtpClient (Servidor (conta), 587)
      {
        EnableSsl = true, Credentials = new NetworkCredential (conta.Trim (), senha.Replace (" ", "")), Timeout = 30000
      };
      using var msg = new MailMessage (conta.Trim (), (para.Trim ().Length > 0 ? para : conta).Trim (), assunto, texto)
      {
        BodyEncoding = Encoding.UTF8, SubjectEncoding = Encoding.UTF8
      };
      await smtp.SendMailAsync (msg);
      return null;
    }
    catch (SmtpException ex) when (ex.StatusCode is SmtpStatusCode.MustIssueStartTlsFirst or SmtpStatusCode.ClientNotPermitted
                                       || ex.Message.Contains ("5.7", StringComparison.Ordinal))
    {
      return "A conta recusou a senha. Use uma senha de app (não a senha normal).";
    }
    catch (Exception ex)
    {
      return ex.InnerException?.Message ?? ex.Message;
    }
  }

  internal static Task<string?> EnviarAsync (Configuracoes c, string assunto, string texto) =>
      EnviarAsync (c.EmailConta, Abrir (c.EmailSenhaProtegida), c.EmailPara, assunto, texto);

  /// <summary>Coloca na fila (não trava o app; se falhar, o aviso continua no histórico do app).</summary>
  internal static void Enfileirar (Configuracoes c, string assunto, string texto)
  {
    var (conta, senha, para) = (c.EmailConta, c.EmailSenhaProtegida, c.EmailPara);
    lock (Trava)
      s_fila = s_fila.ContinueWith (_ => EnviarAsync (conta, Abrir (senha), para, assunto, texto), TaskScheduler.Default).Unwrap ();
  }
}
