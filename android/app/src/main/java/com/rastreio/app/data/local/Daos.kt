package com.rastreio.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface PacoteDao {
    @Query("SELECT * FROM pacotes")
    fun observarTodos(): Flow<List<PacoteEntity>>

    @Query("SELECT * FROM pacotes WHERE id = :id")
    fun observar(id: Long): Flow<PacoteEntity?>

    @Query("SELECT * FROM eventos WHERE pacoteId = :id ORDER BY posicao")
    fun observarEventos(id: Long): Flow<List<EventoEntity>>

    @Query("SELECT * FROM pacotes")
    suspend fun todos(): List<PacoteEntity>

    @Query("SELECT * FROM pacotes WHERE id = :id")
    suspend fun get(id: Long): PacoteEntity?

    @Query("SELECT * FROM eventos WHERE pacoteId = :id ORDER BY posicao")
    suspend fun eventos(id: Long): List<EventoEntity>

    @Insert
    suspend fun inserir(p: PacoteEntity): Long

    @Update
    suspend fun atualizar(p: PacoteEntity)

    @Query("DELETE FROM pacotes WHERE id IN (:ids)")
    suspend fun excluir(ids: List<Long>)

    @Query("UPDATE pacotes SET arquivado = :arquivado WHERE id IN (:ids)")
    suspend fun arquivar(ids: List<Long>, arquivado: Boolean)

    @Query("DELETE FROM eventos WHERE pacoteId = :id")
    suspend fun apagarEventos(id: Long)

    @Insert
    suspend fun inserirEventos(eventos: List<EventoEntity>)

    @Transaction
    suspend fun salvarComEventos(p: PacoteEntity, eventos: List<EventoEntity>) {
        atualizar(p)
        apagarEventos(p.id)
        inserirEventos(eventos)
    }
}

@Dao
interface AvisoDao {
    @Query("SELECT * FROM avisos ORDER BY quando DESC")
    fun observarTodos(): Flow<List<AvisoEntity>>

    @Query("SELECT * FROM avisos WHERE lido = 0")
    fun observarNaoLidos(): Flow<List<AvisoEntity>>

    @Insert
    suspend fun inserir(a: AvisoEntity): Long

    @Query("DELETE FROM avisos WHERE id = :id")
    suspend fun excluir(id: Long)

    @Query("DELETE FROM avisos")
    suspend fun excluirTodos()

    @Query("UPDATE avisos SET lido = 1 WHERE lido = 0")
    suspend fun marcarTodosLidos()

    @Query("UPDATE avisos SET lido = 1 WHERE refs LIKE '%,' || :pacoteId || ',%'")
    suspend fun marcarLidosDoPacote(pacoteId: Long)

    /** Guarda só os 500 mais recentes, como no PC. */
    @Query("DELETE FROM avisos WHERE id NOT IN (SELECT id FROM avisos ORDER BY quando DESC LIMIT 500)")
    suspend fun limitar()
}
