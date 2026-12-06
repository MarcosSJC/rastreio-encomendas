package com.rastreio.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

enum class Tema(val texto: String) {
    SISTEMA("Seguir o sistema"),
    CLARO("Claro"),
    ESCURO("Escuro"),
}

/** Quais novidades viram aviso (notificação e Telegram). */
enum class NivelAvisos(val texto: String, val detalhe: String) {
    TODAS("Todas as atualizações", "Cada movimentação de cada pedido"),
    IMPORTANTES("Só o importante", "Saiu para entrega, entregue, pronto para retirar e problemas"),
    ENTREGAS("Somente entregas", "Só quando a compra é entregue"),
}

/** Ordem da lista (as colunas do app de Windows). */
enum class Ordem(val texto: String) {
    ATUALIZACAO("Última atualização"),
    COMPRA("Data da compra"),
    PREVISAO("Previsão de entrega"),
    TEMPO("Tempo decorrido"),
    APELIDO("Apelido"),
    LOJA("Loja"),
}

data class Config(
    val intervaloMinutos: Int = 60,
    val avisos: NivelAvisos = NivelAvisos.TODAS,
    val notificacoes: Boolean = true,
    val telegramAtivo: Boolean = false,
    val telegramToken: String = "",
    val telegramChat: Long = 0,
    val telegramNome: String = "",
    val tema: Tema = Tema.SISTEMA,
    val coresDoSistema: Boolean = false,
    val ordem: Ordem = Ordem.ATUALIZACAO,
    val ordemCrescente: Boolean = false,
    val atualizadoEm: Long = 0,
    /** Lojas conectadas (nomes de [com.rastreio.app.data.conexoes.Loja]). */
    val conectadas: Set<String> = emptySet(),
    /** Compras das lojas que o usuário excluiu (código, chave ou pedido): não voltam na próxima leitura. */
    val ignorados: Set<String> = emptySet(),
    /** Portaria: encomendas já avisadas (as mais recentes) e as excluídas pelo usuário. */
    val portariaAvisados: List<String> = emptyList(),
    val portariaExcluidos: Set<String> = emptySet(),
) {
    fun conectada(loja: com.rastreio.app.data.conexoes.Loja) = loja.name in conectadas

    val telegramPronto: Boolean get() = telegramAtivo && telegramChat != 0L && telegramToken.isNotBlank()

    companion object {
        val INTERVALOS = listOf(
            15 to "15 minutos", 30 to "30 minutos", 60 to "1 hora", 120 to "2 horas",
            180 to "3 horas", 360 to "6 horas", 720 to "12 horas",
        )

        fun textoIntervalo(minutos: Int) =
            INTERVALOS.firstOrNull { it.first == minutos }?.second ?: "$minutos minutos"
    }
}

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "config")

/** Preferências do app (o config.json do PC). */
class ConfiguracoesRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object K {
        val INTERVALO = intPreferencesKey("intervalo_minutos")
        val SO_ENTREGAS = booleanPreferencesKey("avisar_so_entregas")
        val NIVEL = stringPreferencesKey("avisos_nivel")
        val NOTIFICACOES = booleanPreferencesKey("notificacoes")
        val TG_ATIVO = booleanPreferencesKey("telegram_ativo")
        val TG_TOKEN = stringPreferencesKey("telegram_token")
        val TG_CHAT = longPreferencesKey("telegram_chat")
        val TG_NOME = stringPreferencesKey("telegram_nome")
        val TEMA = stringPreferencesKey("tema")
        val CORES = booleanPreferencesKey("cores_do_sistema")
        val ORDEM = stringPreferencesKey("ordem")
        val CRESCENTE = booleanPreferencesKey("ordem_crescente")
        val ATUALIZADO = longPreferencesKey("atualizado_em")
        val CONECTADAS = stringSetPreferencesKey("lojas_conectadas")
        val IGNORADOS = stringSetPreferencesKey("ignorados")
        val PORTARIA_AVISADOS = stringPreferencesKey("portaria_avisados")
        val PORTARIA_EXCLUIDOS = stringSetPreferencesKey("portaria_excluidos")
    }

    val config: Flow<Config> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            Config(
                intervaloMinutos = p[K.INTERVALO] ?: 60,
                // Antes era só "Somente entregas" (sim/não).
                avisos = NivelAvisos.entries.firstOrNull { it.name == p[K.NIVEL] }
                    ?: if (p[K.SO_ENTREGAS] == true) NivelAvisos.ENTREGAS else NivelAvisos.TODAS,
                notificacoes = p[K.NOTIFICACOES] ?: true,
                telegramAtivo = p[K.TG_ATIVO] ?: false,
                telegramToken = p[K.TG_TOKEN] ?: "",
                telegramChat = p[K.TG_CHAT] ?: 0,
                telegramNome = p[K.TG_NOME] ?: "",
                tema = Tema.entries.firstOrNull { it.name == p[K.TEMA] } ?: Tema.SISTEMA,
                coresDoSistema = p[K.CORES] ?: false,
                ordem = Ordem.entries.firstOrNull { it.name == p[K.ORDEM] } ?: Ordem.ATUALIZACAO,
                ordemCrescente = p[K.CRESCENTE] ?: false,
                atualizadoEm = p[K.ATUALIZADO] ?: 0,
                conectadas = p[K.CONECTADAS] ?: emptySet(),
                ignorados = p[K.IGNORADOS] ?: emptySet(),
                portariaAvisados = p[K.PORTARIA_AVISADOS]?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList(),
                portariaExcluidos = p[K.PORTARIA_EXCLUIDOS] ?: emptySet(),
            )
        }

    suspend fun atual(): Config = config.first()

    suspend fun intervalo(min: Int) = store.edit { it[K.INTERVALO] = min }
    suspend fun avisos(v: NivelAvisos) = store.edit { it[K.NIVEL] = v.name }
    suspend fun notificacoes(v: Boolean) = store.edit { it[K.NOTIFICACOES] = v }
    suspend fun tema(v: Tema) = store.edit { it[K.TEMA] = v.name }
    suspend fun coresDoSistema(v: Boolean) = store.edit { it[K.CORES] = v }
    suspend fun atualizadoAgora() = store.edit { it[K.ATUALIZADO] = System.currentTimeMillis() }
    suspend fun ordem(o: Ordem, crescente: Boolean) = store.edit {
        it[K.ORDEM] = o.name
        it[K.CRESCENTE] = crescente
    }

    suspend fun conectada(loja: com.rastreio.app.data.conexoes.Loja, v: Boolean) = store.edit {
        val atual = it[K.CONECTADAS] ?: emptySet()
        it[K.CONECTADAS] = if (v) atual + loja.name else atual - loja.name
    }

    suspend fun ignorar(chaves: Collection<String>) = store.edit {
        it[K.IGNORADOS] = (it[K.IGNORADOS] ?: emptySet()) + chaves.filter { c -> c.isNotBlank() }
    }

    /** Guarda só as 200 mais recentes, como no PC. */
    suspend fun portariaAvisados(chaves: List<String>) = store.edit {
        val todas = ((it[K.PORTARIA_AVISADOS]?.split('\n') ?: emptyList()) + chaves).filter { c -> c.isNotEmpty() }
        it[K.PORTARIA_AVISADOS] = todas.takeLast(200).joinToString("\n")
    }

    suspend fun portariaExcluir(chaves: Collection<String>) = store.edit {
        it[K.PORTARIA_EXCLUIDOS] = (it[K.PORTARIA_EXCLUIDOS] ?: emptySet()) + chaves
    }

    suspend fun telegramAtivo(v: Boolean) = store.edit { it[K.TG_ATIVO] = v }
    suspend fun telegramConectado(token: String, chat: Long, nome: String) = store.edit {
        it[K.TG_TOKEN] = token.trim()
        it[K.TG_CHAT] = chat
        it[K.TG_NOME] = nome
        it[K.TG_ATIVO] = true
    }
}
