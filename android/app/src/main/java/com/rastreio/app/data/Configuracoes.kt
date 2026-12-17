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
import com.rastreio.app.modelo.LembreteRetirada
import com.rastreio.app.modelo.Lembretes
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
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
    /** Avisos por e-mail (o EmailForm do PC): conta que envia, destino (vazio = a própria conta) e a senha de app protegida. */
    val emailAtivo: Boolean = false,
    val emailConta: String = "",
    val emailPara: String = "",
    val emailSenhaProtegida: String = "",
    /** Chave do PacoteVício (Correios), protegida pelo [Cofre]. */
    val pacoteVicioChave: String = "",
    val tema: Tema = Tema.SISTEMA,
    val coresDoSistema: Boolean = false,
    val ordem: Ordem = Ordem.ATUALIZACAO,
    val ordemCrescente: Boolean = false,
    val atualizadoEm: Long = 0,
    /** Lojas conectadas (nomes de [com.rastreio.app.data.conexoes.Loja]). */
    val conectadas: Set<String> = emptySet(),
    /** Lojas que pediram verificação (captcha) e esperam a pessoa resolver (nomes de Loja). */
    val verificar: Set<String> = emptySet(),
    /** Compras das lojas que o usuário excluiu (código, chave ou pedido): não voltam na próxima leitura. */
    val ignorados: Set<String> = emptySet(),
    /** Portaria: encomendas já avisadas (as mais recentes) e as excluídas pelo usuário. */
    val portariaAvisados: List<String> = emptyList(),
    val portariaExcluidos: Set<String> = emptySet(),
    /** Portaria: hora da última leitura que deu certo e o erro da última que falhou (null se deu certo). */
    val portariaLidaEm: Long = 0,
    val portariaErro: String? = null,
    /** Shopee: hora da última leitura da conta e quantas leituras seguidas caíram na tela de login. */
    val shopeeLidaEm: Long = 0,
    val shopeeQuedas: Int = 0,
    /** Horários de retirada na portaria (o LembretesRetirada do PC). */
    val lembretes: List<LembreteRetirada> = emptyList(),
    val lembrarSoComEncomenda: Boolean = true,
) {
    fun conectada(loja: com.rastreio.app.data.conexoes.Loja) = loja.name in conectadas

    val telegramPronto: Boolean get() = telegramAtivo && telegramChat != 0L && telegramToken.isNotBlank()

    /** Como o Email.Ligado do PC. */
    val emailLigado: Boolean get() = emailAtivo && emailConta.contains('@') && emailSenhaProtegida.isNotEmpty()

    companion object {
        val INTERVALOS = listOf(
            // As mesmas do PC (o intervalo vai de um para o outro pela conta).
            10 to "10 minutos", 20 to "20 minutos", 30 to "30 minutos", 40 to "40 minutos", 50 to "50 minutos",
            60 to "1 hora", 120 to "2 horas",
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
        val EMAIL_ATIVO = booleanPreferencesKey("email_ativo")
        val EMAIL_CONTA = stringPreferencesKey("email_conta")
        val EMAIL_PARA = stringPreferencesKey("email_para")
        val EMAIL_SENHA = stringPreferencesKey("email_senha_protegida")
        val PACOTEVICIO = stringPreferencesKey("pacotevicio_chave_protegida")
        val TEMA = stringPreferencesKey("tema")
        val CORES = booleanPreferencesKey("cores_do_sistema")
        val ORDEM = stringPreferencesKey("ordem")
        val CRESCENTE = booleanPreferencesKey("ordem_crescente")
        val ATUALIZADO = longPreferencesKey("atualizado_em")
        val CONECTADAS = stringSetPreferencesKey("lojas_conectadas")
        val IGNORADOS = stringSetPreferencesKey("ignorados")
        val VERIFICAR = stringSetPreferencesKey("lojas_verificar")
        val PORTARIA_AVISADOS = stringPreferencesKey("portaria_avisados")
        val PORTARIA_EXCLUIDOS = stringSetPreferencesKey("portaria_excluidos")
        val SHOPEE_LIDA = longPreferencesKey("shopee_lida_em")
        val SHOPEE_QUEDAS = intPreferencesKey("shopee_quedas")
        val PORTARIA_LIDA = longPreferencesKey("portaria_lida_em")
        val PORTARIA_ERRO = stringPreferencesKey("portaria_erro")
        val LEMBRETES = stringPreferencesKey("lembretes_retirada")
        val SO_COM_ENCOMENDA = booleanPreferencesKey("lembrar_so_com_encomenda")
    }

    val config: Flow<Config> = store.data
        .catch { if (it is IOException) emit(emptyPreferences()) else throw it }
        .map { p ->
            Config(
                // Opção que não existe mais (ex.: 15 minutos): fica a mais próxima.
                intervaloMinutos = p[K.INTERVALO]?.let { m -> Config.INTERVALOS.minBy { kotlin.math.abs(it.first - m) }.first } ?: 60,
                // Antes era só "Somente entregas" (sim/não).
                avisos = NivelAvisos.entries.firstOrNull { it.name == p[K.NIVEL] }
                    ?: if (p[K.SO_ENTREGAS] == true) NivelAvisos.ENTREGAS else NivelAvisos.TODAS,
                notificacoes = p[K.NOTIFICACOES] ?: true,
                telegramAtivo = p[K.TG_ATIVO] ?: false,
                telegramToken = p[K.TG_TOKEN] ?: "",
                telegramChat = p[K.TG_CHAT] ?: 0,
                telegramNome = p[K.TG_NOME] ?: "",
                emailAtivo = p[K.EMAIL_ATIVO] ?: false,
                emailConta = p[K.EMAIL_CONTA] ?: "",
                emailPara = p[K.EMAIL_PARA] ?: "",
                emailSenhaProtegida = p[K.EMAIL_SENHA] ?: "",
                pacoteVicioChave = p[K.PACOTEVICIO] ?: "",
                tema = Tema.entries.firstOrNull { it.name == p[K.TEMA] } ?: Tema.SISTEMA,
                coresDoSistema = p[K.CORES] ?: false,
                ordem = Ordem.entries.firstOrNull { it.name == p[K.ORDEM] } ?: Ordem.ATUALIZACAO,
                ordemCrescente = p[K.CRESCENTE] ?: false,
                atualizadoEm = p[K.ATUALIZADO] ?: 0,
                conectadas = p[K.CONECTADAS] ?: emptySet(),
                ignorados = p[K.IGNORADOS] ?: emptySet(),
                verificar = p[K.VERIFICAR] ?: emptySet(),
                portariaAvisados = p[K.PORTARIA_AVISADOS]?.split('\n')?.filter { it.isNotEmpty() } ?: emptyList(),
                portariaExcluidos = p[K.PORTARIA_EXCLUIDOS] ?: emptySet(),
                portariaLidaEm = p[K.PORTARIA_LIDA] ?: 0,
                shopeeLidaEm = p[K.SHOPEE_LIDA] ?: 0,
                shopeeQuedas = p[K.SHOPEE_QUEDAS] ?: 0,
                portariaErro = p[K.PORTARIA_ERRO],
                lembretes = p[K.LEMBRETES]?.let { runCatching { json.decodeFromString(listaLembretes, it) }.getOrNull() } ?: emptyList(),
                lembrarSoComEncomenda = p[K.SO_COM_ENCOMENDA] ?: true,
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
        if (v && loja == com.rastreio.app.data.conexoes.Loja.SHOPEE) {
            // Acabou de entrar (ou de resolver a verificação): lê já, sem esperar a próxima vez.
            it.remove(K.SHOPEE_LIDA)
            it.remove(K.SHOPEE_QUEDAS)
        }
        it[K.CONECTADAS] = if (v) atual + loja.name else atual - loja.name
    }

    /** Marca (ou desmarca) a loja como "precisa de verificação"; devolve true se mudou. */
    suspend fun verificar(loja: com.rastreio.app.data.conexoes.Loja, v: Boolean): Boolean {
        var mudou = false
        store.edit {
            val atual = it[K.VERIFICAR] ?: emptySet()
            val novo = if (v) atual + loja.name else atual - loja.name
            mudou = novo != atual
            if (mudou) it[K.VERIFICAR] = novo
        }
        return mudou
    }

    /** A conta da Shopee foi lida agora; [quedas] = leituras seguidas que caíram na tela de login. */
    suspend fun shopeeLida(quedas: Int) = store.edit {
        it[K.SHOPEE_LIDA] = System.currentTimeMillis()
        it[K.SHOPEE_QUEDAS] = quedas
    }

    /** Resultado da leitura da portaria: sem [erro], guarda a hora; com erro, guarda a mensagem. */
    suspend fun portariaLeitura(erro: String?) = store.edit {
        if (erro == null) {
            it[K.PORTARIA_LIDA] = System.currentTimeMillis()
            it.remove(K.PORTARIA_ERRO)
        } else {
            it[K.PORTARIA_ERRO] = erro
        }
    }

    /** Esquece as compras excluídas: as das lojas voltam na próxima atualização. */
    suspend fun esquecerIgnorados() = store.edit { it.remove(K.IGNORADOS) }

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

    private val json = Json { ignoreUnknownKeys = true }
    private val listaLembretes = ListSerializer(LembreteRetirada.serializer())

    private suspend fun lembretes(muda: (List<LembreteRetirada>) -> List<LembreteRetirada>) = store.edit {
        val atual = it[K.LEMBRETES]?.let { t -> runCatching { json.decodeFromString(listaLembretes, t) }.getOrNull() } ?: emptyList()
        it[K.LEMBRETES] = json.encodeToString(listaLembretes, muda(atual))
    }

    /** Inclui o horário (ou junta os dias, se a hora já existe). */
    suspend fun incluirLembrete(hora: String, dias: Collection<Int>) = lembretes { Lembretes.incluir(it, hora, dias) }
    suspend fun apagarLembrete(hora: String) = lembretes { l -> l.filter { it.hora != hora } }
    suspend fun lembrarSoComEncomenda(v: Boolean) = store.edit { it[K.SO_COM_ENCOMENDA] = v }

    suspend fun emailConectado(conta: String, para: String, senhaProtegida: String) = store.edit {
        it[K.EMAIL_CONTA] = conta
        it[K.EMAIL_PARA] = para
        it[K.EMAIL_SENHA] = senhaProtegida
        it[K.EMAIL_ATIVO] = true
    }

    /** Chave do PacoteVício já protegida ("" = desconecta). */
    suspend fun pacoteVicio(protegida: String) = store.edit {
        if (protegida.isEmpty()) it.remove(K.PACOTEVICIO) else it[K.PACOTEVICIO] = protegida
    }

    suspend fun emailAtivo(v: Boolean) = store.edit { it[K.EMAIL_ATIVO] = v }

    suspend fun telegramAtivo(v: Boolean) = store.edit { it[K.TG_ATIVO] = v }
    suspend fun telegramConectado(token: String, chat: Long, nome: String) = store.edit {
        it[K.TG_TOKEN] = token.trim()
        it[K.TG_CHAT] = chat
        it[K.TG_NOME] = nome
        it[K.TG_ATIVO] = true
    }
}
