package com.rastreio.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Uma encomenda (mesmos campos do Pacote do app de Windows). */
@Entity(tableName = "pacotes")
data class PacoteEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val codigo: String,
    val apelido: String = "",
    val transportadora: String,
    /** Chave usada na consulta quando não é o próprio código (Samsung: TRACKING_NO do link). */
    val chave: String? = null,
    /** Página do pedido (Samsung, Mercado Livre, Amazon…). */
    val link: String? = null,
    /** Número do pedido na loja quando a compra veio da conta (Samsung). */
    val pedido: String? = null,
    /** Código da transportadora quando o código do app é o pedido (Amazon: "TBR…"). */
    val rastreio: String? = null,
    /** Página de rastreio da transportadora, para abrir no navegador (Ultrafarma, Samsung). */
    val linkRastreio: String? = null,
    /** Previsão como a loja escreve. */
    val previsao: String? = null,
    val previsaoInicio: Long? = null,
    val previsaoFim: Long? = null,
    /** Dia da compra (primeiro evento do rastreio). */
    val dataCompra: Long? = null,
    val consultadoEm: Long? = null,
    val erro: String? = null,
    val arquivado: Boolean = false,
    val finalizado: Boolean = false,
    /** Último evento (cópia do primeiro do histórico, para a lista). */
    val ultimoEvento: String? = null,
    val ultimoEventoEm: Long? = null,
    /** Mercado Livre: o entregador saiu e a página da compra mostra o mapa ao vivo. */
    @ColumnInfo(defaultValue = "0") val aoVivo: Boolean = false,
    val criadoEm: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "eventos",
    foreignKeys = [
        ForeignKey(
            entity = PacoteEntity::class,
            parentColumns = ["id"],
            childColumns = ["pacoteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("pacoteId")],
)
data class EventoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val pacoteId: Long,
    /** 0 = mais recente. */
    val posicao: Int,
    val quando: Long,
    val descricao: String,
    /** A transportadora só informa o dia: a tela mostra "07/12", sem hora. */
    @ColumnInfo(defaultValue = "0") val semHora: Boolean = false,
)

/** Um aviso já mostrado, guardado para consultar depois. */
@Entity(tableName = "avisos")
data class AvisoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val quando: Long,
    val titulo: String,
    val texto: String,
    /** Encomendas do aviso, no formato ",12,15,". */
    val refs: String = "",
    val lido: Boolean = false,
) {
    val pacoteIds: List<Long> get() = refs.split(',').mapNotNull { it.toLongOrNull() }
}
