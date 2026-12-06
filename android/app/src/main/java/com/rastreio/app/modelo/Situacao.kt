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
