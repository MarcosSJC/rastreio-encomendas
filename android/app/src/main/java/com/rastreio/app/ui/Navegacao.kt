package com.rastreio.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.rastreio.app.ui.adicionar.AdicionarScreen
import com.rastreio.app.ui.avisos.AvisosScreen
import com.rastreio.app.data.conexoes.Loja
import com.rastreio.app.ui.conexoes.ConexoesScreen
import com.rastreio.app.ui.conexoes.LoginLojaScreen
import com.rastreio.app.ui.configuracoes.ConfiguracoesScreen
import com.rastreio.app.ui.portaria.LembretesScreen
import com.rastreio.app.ui.portaria.PortariaScreen
import com.rastreio.app.ui.detalhe.AoVivoScreen
import com.rastreio.app.ui.detalhe.DetalheScreen
import com.rastreio.app.ui.lista.ListaScreen
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

@Serializable object ListaRota
@Serializable data class AdicionarRota(val texto: String = "", val camera: Boolean = false)
@Serializable data class DetalheRota(val id: Long)
@Serializable data class AoVivoRota(val id: Long)
@Serializable object AvisosRota
@Serializable object ConfiguracoesRota
@Serializable object ConexoesRota
@Serializable data class LoginLojaRota(val loja: String)
@Serializable object PortariaRota
@Serializable object LembretesRota

/** Pedidos de fora do app: notificação tocada ou texto compartilhado. */
sealed interface Destino {
    data class Pacote(val id: Long) : Destino
    data object Avisos : Destino
    /** Aviso de verificação pedida: abre a loja no app para a pessoa resolver. */
    data class AbrirLoja(val nome: String) : Destino
    data class Adicionar(val texto: String) : Destino
}

@Composable
fun Navegacao(destinos: Flow<Destino>) {
    val nav = rememberNavController()

    LaunchedEffect(nav) {
        destinos.collect { d ->
            when (d) {
                is Destino.Pacote -> nav.navigate(DetalheRota(d.id)) { launchSingleTop = true }
                Destino.Avisos -> nav.navigate(AvisosRota) { launchSingleTop = true }
                is Destino.AbrirLoja ->
                    // Aviso antigo de uma loja que não existe mais (Shopee): só abre o app.
                    if (Loja.entries.any { it.name == d.nome }) nav.navigate(LoginLojaRota(d.nome)) { launchSingleTop = true }
                is Destino.Adicionar -> nav.navigate(AdicionarRota(texto = d.texto))
            }
        }
    }

    NavHost(nav, startDestination = ListaRota) {
        composable<ListaRota> {
            ListaScreen(
                aoAdicionar = { nav.navigate(AdicionarRota()) },
                aoEscanear = { nav.navigate(AdicionarRota(camera = true)) },
                aoAbrir = { nav.navigate(DetalheRota(it)) },
                aoAbrirAvisos = { nav.navigate(AvisosRota) },
                aoAbrirConfiguracoes = { nav.navigate(ConfiguracoesRota) },
                aoAbrirConexoes = { nav.navigate(ConexoesRota) },
                aoAbrirPortaria = { nav.navigate(PortariaRota) },
            )
        }
        composable<AdicionarRota> { entrada ->
            val rota = entrada.toRoute<AdicionarRota>()
            AdicionarScreen(
                textoInicial = rota.texto,
                abrirCamera = rota.camera,
                aoVoltar = { nav.popBackStack() },
                aoAdicionar = { id ->
                    nav.navigate(DetalheRota(id)) { popUpTo<AdicionarRota> { inclusive = true } }
                },
            )
        }
        composable<DetalheRota> { entrada ->
            DetalheScreen(
                entrada.toRoute<DetalheRota>().id,
                aoVoltar = { nav.popBackStack() },
                aoVerAoVivo = { nav.navigate(AoVivoRota(it)) },
            )
        }
        composable<AoVivoRota> { entrada ->
            AoVivoScreen(entrada.toRoute<AoVivoRota>().id, aoVoltar = { nav.popBackStack() })
        }
        composable<AvisosRota> {
            AvisosScreen(aoVoltar = { nav.popBackStack() }, aoAbrirPacote = { nav.navigate(DetalheRota(it)) })
        }
        composable<ConfiguracoesRota> { ConfiguracoesScreen(aoVoltar = { nav.popBackStack() }) }
        composable<ConexoesRota> {
            ConexoesScreen(
                aoVoltar = { nav.popBackStack() },
                aoConectar = { nav.navigate(LoginLojaRota(it.name)) },
            )
        }
        composable<LoginLojaRota> { entrada ->
            LoginLojaScreen(Loja.valueOf(entrada.toRoute<LoginLojaRota>().loja), aoVoltar = { nav.popBackStack() })
        }
        composable<PortariaRota> {
            PortariaScreen(
                aoVoltar = { nav.popBackStack() },
                aoConectar = { nav.navigate(LoginLojaRota(Loja.PORTARIA.name)) },
                aoAbrirHorarios = { nav.navigate(LembretesRota) },
            )
        }
        composable<LembretesRota> { LembretesScreen(aoVoltar = { nav.popBackStack() }) }
    }
}
