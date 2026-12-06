package com.rastreio.app.data

import android.content.Context
import com.rastreio.app.data.conexoes.EncomendaPortaria
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

/** Encomendas da portaria do condomínio (o portaria.json do PC). */
class PortariaRepository(context: Context) {
    private val arquivo = File(context.filesDir, "portaria.json")
    private val serializador = ListSerializer(EncomendaPortaria.serializer())
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val _encomendas = MutableStateFlow(carregar())
    val encomendas: StateFlow<List<EncomendaPortaria>> = _encomendas

    private fun carregar(): List<EncomendaPortaria> = runCatching {
        if (arquivo.exists()) json.decodeFromString(serializador, arquivo.readText()) else emptyList()
    }.getOrDefault(emptyList()) // arquivo corrompido: começa vazio

    suspend fun salvar(lista: List<EncomendaPortaria>) {
        _encomendas.value = lista
        withContext(Dispatchers.IO) {
            val tmp = File(arquivo.path + ".tmp")
            tmp.writeText(json.encodeToString(serializador, lista))
            tmp.renameTo(arquivo)
        }
    }
}
