namespace RastreioEncomendas;

/// <summary>Feriados nacionais do Brasil (fixos e os que dependem da Páscoa).</summary>
internal static class Feriados
{
  internal static bool Eh (DateTime dia)
  {
    var d = dia.Date;
    if ((d.Month, d.Day) is (1, 1) or (4, 21) or (5, 1) or (9, 7) or (10, 12) or (11, 2) or (11, 15) or (11, 20) or (12, 25))
      return true;
    var pascoa = Pascoa (d.Year);
    return d == pascoa.AddDays (-48) || d == pascoa.AddDays (-47) // Carnaval (segunda e terça)
           || d == pascoa.AddDays (-2) // Sexta-feira Santa
           || d == pascoa.AddDays (60); // Corpus Christi
  }

  /// <summary>Domingo de Páscoa (algoritmo de Meeus/Jones/Butcher).</summary>
  private static DateTime Pascoa (int ano)
  {
    int a = ano % 19, b = ano / 100, c = ano % 100, d = b / 4, e = b % 4, f = (b + 8) / 25, g = (b - f + 1) / 3;
    int h = (19 * a + b - d - g + 15) % 30, i = c / 4, k = c % 4, l = (32 + 2 * e + 2 * i - h - k) % 7;
    int m = (a + 11 * h + 22 * l) / 451, mes = (h + l - 7 * m + 114) / 31, dia = (h + l - 7 * m + 114) % 31 + 1;
    return new DateTime (ano, mes, dia);
  }

  /// <summary>Tipo do dia para os lembretes: 7 se for feriado, senão o dia da semana (0 = domingo).</summary>
  internal static int TipoDoDia (DateTime dia) => Eh (dia) ? 7 : (int)dia.DayOfWeek;
}
