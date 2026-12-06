package com.rastreio.app.data.conexoes

import com.rastreio.app.data.fontes.texto
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Uma encomenda registrada na portaria do condomínio (CPRO). */
@Serializable
data class EncomendaPortaria(
    /** Data e hora em que a portaria recebeu (horário local, "yyyy-MM-ddTHH:mm:ss"). */
    val recebido: String,
    val porteiro: String? = null,
    val descricao: String,
    val destinatario: String? = null,
    val retirado: Boolean = false,
    val baixa: String? = null,
    val retiradoPor: String? = null,
) {
    val recebidoEm: LocalDateTime get() = LocalDateTime.parse(recebido)
    val baixaEm: LocalDateTime? get() = baixa?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }

    /** Identifica a encomenda entre uma leitura e outra (para avisar só das novas), igual ao PC. */
    val chave: String get() = recebidoEm.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + "|" + descricao
}

/**
 * Lê o "Relatório Encomendas" do CPRO (site da administradora do condomínio) com o login guardado pelo
 * navegador interno. Só lê a tabela que a página mostra.
 */
object Cpro {
    const val PAGINA = "https://acessar.cpro.com.br/relatorio-encomendas.php?Dashboard"

    /** Encomendas da tabela, ou null se o login expirou. */
    suspend fun ler(nav: Navegador): List<EncomendaPortaria>? {
        if (!nav.navegar(PAGINA)) Navegador.naoRespondeu("O CPRO")
        val u = nav.url ?: return null
        if (!u.host.orEmpty().endsWith("cpro.com.br", true) || !u.path.orEmpty().contains("relatorio-encomendas", true)) return null
        // A tabela pode ser montada depois da página: tenta por alguns segundos.
        repeat(20) {
            val json = nav.js(SCRIPT)
            if (json != null && json.length > 2 && json != "[]") return interpretar(json)
            delay(1000)
        }
        return emptyList()
    }

    internal fun interpretar(json: String): List<EncomendaPortaria> =
        (Json.parseToJsonElement(json) as? JsonArray).orEmpty().mapNotNull { l ->
            fun c(nome: String) = l.texto(nome).orEmpty()
            // texto() junta as linhas; a célula original vem em "…Bruto" com as quebras.
            fun bruto(nome: String) = (l as? kotlinx.serialization.json.JsonObject)?.get(nome)
                ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }.orEmpty()
            val (recebido, porteiro) = dataEPessoa(bruto("recebido")) ?: return@mapNotNull null
            val baixa = dataEPessoa(bruto("baixa"))?.first
            EncomendaPortaria(
                recebido.toString(),
                porteiro,
                Datas.limpar(c("descricao")),
                linhas(bruto("destinatario")).firstOrNull(),
                c("retirado").trim().startsWith("Sim", ignoreCase = true),
                baixa?.toString(),
                linhas(bruto("retiradoPor")).firstOrNull(),
            )
        }

    private fun linhas(s: String) = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** "05/12/2026\n10:31:37\nNOME" → data e hora + quem registrou. */
    private fun dataEPessoa(celula: String): Pair<LocalDateTime, String?>? {
        val m = Regex("(\\d{2}/\\d{2}/\\d{4})\\s*(\\d{2}:\\d{2}(?::\\d{2})?)?").find(celula) ?: return null
        val texto = if (m.groupValues[2].isNotEmpty()) m.groupValues[1] + " " + m.groupValues[2] else m.groupValues[1]
        val d = Datas.dataHora(texto) ?: return null
        return d to linhas(celula.substring(m.range.last + 1)).firstOrNull()
    }

    /** Lê a tabela pelos títulos das colunas (Recebido Em, Descrição, Destinatário, Retirado…). */
    private val SCRIPT = """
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
    """.trimIndent()
}
