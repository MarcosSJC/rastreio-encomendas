package com.rastreio.app

import android.content.Context
import com.rastreio.app.data.AvisosRepository
import com.rastreio.app.data.ConfiguracoesRepository
import com.rastreio.app.data.PacotesRepository
import com.rastreio.app.data.local.AppDatabase
import kotlinx.coroutines.CoroutineScope

/** Injeção de dependências manual: um objeto por app. */
class AppContainer(context: Context, escopo: CoroutineScope) {
    private val banco = AppDatabase.criar(context)
    val config = ConfiguracoesRepository(context)
    val avisos = AvisosRepository(context, banco.avisos(), config, escopo)
    val pacotes = PacotesRepository(banco.pacotes(), avisos, config)
}
