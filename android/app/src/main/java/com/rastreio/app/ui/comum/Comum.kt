package com.rastreio.app.ui.comum

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rastreio.app.AppContainer
import com.rastreio.app.RastreioApp
import com.rastreio.app.modelo.Lojas
import com.rastreio.app.ui.theme.LocalCoresExtras

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as RastreioApp).container

/** Selo da loja: quadrado arredondado nas cores da marca, com a sigla. */
@Composable
fun Selo(loja: String, modifier: Modifier = Modifier, tamanho: Dp = 40.dp) {
    val selo = Lojas.selo(loja)
    Box(
        modifier = modifier
            .size(tamanho)
            .background(selo.fundo, RoundedCornerShape(tamanho / 4)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            selo.sigla,
            color = selo.texto,
            fontWeight = FontWeight.Bold,
            fontSize = (tamanho.value * if (selo.sigla.length > 1) 0.36f else 0.5f).sp,
        )
    }
}

/** Cores da barra de título (roxo do app de Windows). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun coresDaBarra() = LocalCoresExtras.current.let {
    TopAppBarDefaults.topAppBarColors(
        containerColor = it.barra,
        titleContentColor = it.noBarra,
        navigationIconContentColor = it.noBarra,
        actionIconContentColor = it.noBarra,
    )
}
