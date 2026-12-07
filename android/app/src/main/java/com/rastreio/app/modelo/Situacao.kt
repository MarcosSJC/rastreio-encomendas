package com.rastreio.app.modelo

import com.rastreio.app.data.local.PacoteEntity

// Regras iguais às do app de Windows (Pacote.Entregue, PodeArquivar, Cancelado).

val PacoteEntity.entregue: Boolean
    get() = finalizado || ultimoEvento?.let {
        it.startsWith("Pedido entregue", ignoreCase = true) || it.startsWith("Entregue", ignoreCase = true)
    } == true

val PacoteEntity.cancelado: Boolean
    get() = ultimoEvento?.startsWith("Cancelad", ignoreCase = true) == true

/** Só arquiva o que já foi entregue ou está "Faturado"; o resto só pode ser excluído. */
val PacoteEntity.podeArquivar: Boolean
    get() = entregue || ultimoEvento.equals("Faturado", ignoreCase = true)

val PacoteEntity.nome: String
    get() = apelido.ifBlank { codigo }

/** Emoji da situação, como na coluna "Status atual". */
val PacoteEntity.icone: String
    get() = when {
        arquivado -> "📁"
        entregue -> "✅"
        else -> "🚚"
    }

/** Texto do status: erro, último evento ou "Consultando…". */
val PacoteEntity.textoStatus: String
    get() {
        val texto = erro ?: ultimoEvento ?: "Consultando…"
        val prev = previsao
        return if (erro == null && !prev.isNullOrEmpty() && texto.endsWith(" — $prev")) {
            texto.dropLast(prev.length + 3)
        } else {
            texto
        }
    }

/** Etapa da entrega, para a etiqueta colorida do cartão. */
enum class Etapa(val texto: String) {
    ENTREGUE("Entregue"),
    SAIU("Saiu para entrega"),
    RETIRAR("Retirar"),
    TRANSITO("Em trânsito"),
    PREPARANDO("Preparando"),
    PROBLEMA("Problema"),
    CONSULTANDO("Consultando"),
}

// Compiladas uma vez só: a etapa é calculada a cada cartão que aparece na rolagem.
private val PROBLEMA = Regex("devolv|ausente|não entregue|nao entregue|extravi|reembols|tentativa|recusad|atras")
private val SAIU = Regex("saiu para entrega|em rota|out for delivery|a caminho do (seu )?endereço")
private val RETIRAR = Regex("retirada|retirar|disponível para|aguardando retirada")
private val PREPARANDO =
    Regex("faturad|separa|prepara[nç]|aprovad|confirmad|pagamento|pedido (feito|realizado|recebido)|aguardando (envio|postagem)|nota fiscal")

val PacoteEntity.etapa: Etapa
    get() {
        val t = ultimoEvento.orEmpty().lowercase()
        return when {
            entregue -> Etapa.ENTREGUE
            cancelado || erro != null ||
                PROBLEMA.containsMatchIn(t) -> Etapa.PROBLEMA
            SAIU.containsMatchIn(t) -> Etapa.SAIU
            RETIRAR.containsMatchIn(t) -> Etapa.RETIRAR
            ultimoEvento == null -> Etapa.CONSULTANDO
            PREPARANDO.containsMatchIn(t) -> Etapa.PREPARANDO
            else -> Etapa.TRANSITO
        }
    }

/** A novidade deste pedido vira aviso no nível escolhido? */
fun com.rastreio.app.data.NivelAvisos.inclui(p: PacoteEntity): Boolean = when (this) {
    com.rastreio.app.data.NivelAvisos.TODAS -> true
    com.rastreio.app.data.NivelAvisos.IMPORTANTES -> p.etapa in setOf(Etapa.ENTREGUE, Etapa.SAIU, Etapa.RETIRAR, Etapa.PROBLEMA)
    com.rastreio.app.data.NivelAvisos.ENTREGAS -> p.entregue
}
