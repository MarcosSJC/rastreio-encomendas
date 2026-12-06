package com.rastreio.app.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.rastreio.app.data.Tema

// Mesma paleta do app de Windows (e do Sempre Online).
private val Primary = Color(0xFF6200EE)
private val PrimaryVariant = Color(0xFF3700B3)
private val Secondary = Color(0xFF03DAC5)
private val Delivered = Color(0xFF00897B)
private val ErrorRed = Color(0xFFC62828)

private val Claro = lightColorScheme(
    primary = Primary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEADDFF),
    onPrimaryContainer = Color(0xFF21005D),
    secondary = Secondary,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFFB8F5EE),
    onSecondaryContainer = Color(0xFF00201D),
    tertiary = Delivered,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB2DFDB),
    onTertiaryContainer = Color(0xFF00201C),
    error = ErrorRed,
    background = Color(0xFFFBFDFF),
    onBackground = Color(0xFF212121),
    surface = Color.White,
    onSurface = Color(0xFF212121),
    onSurfaceVariant = Color(0xFF5F6B7A),
    surfaceVariant = Color(0xFFE1E1E1),
    outlineVariant = Color(0xFFCDD0D6),
)

private val Escuro = darkColorScheme(
    primary = Color(0xFFBB86FC),
    onPrimary = Color(0xFF21005D),
    primaryContainer = PrimaryVariant,
    onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Secondary,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF005048),
    onSecondaryContainer = Color(0xFFB8F5EE),
    tertiary = Color(0xFF4DB6AC),
    onTertiary = Color(0xFF00201C),
    tertiaryContainer = Color(0xFF00504A),
    onTertiaryContainer = Color(0xFFB2DFDB),
    error = Color(0xFFEF9A9A),
    background = Color(0xFF121212),
    surface = Color(0xFF1E1E1E),
)

/** Cores extras do app: barra de título, destaque de novidade e fundo degradê. */
@Immutable
data class CoresExtras(
    val barra: Color,
    val noBarra: Color,
    val novidade: Color,
    val entregue: Color,
    val fundo: Brush,
)

val LocalCoresExtras = staticCompositionLocalOf {
    CoresExtras(PrimaryVariant, Color.White, Color(0xFFFFE9A8), Delivered, Brush.verticalGradient(listOf(Color.White, Color.White)))
}

@Composable
fun temaEscuro(tema: Tema): Boolean = when (tema) {
    Tema.SISTEMA -> isSystemInDarkTheme()
    Tema.CLARO -> false
    Tema.ESCURO -> true
}

@Composable
fun RastreioTheme(tema: Tema = Tema.SISTEMA, coresDoSistema: Boolean = false, content: @Composable () -> Unit) {
    val escuro = temaEscuro(tema)
    val esquema = when {
        coresDoSistema && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val ctx = LocalContext.current
            if (escuro) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        }
        escuro -> Escuro
        else -> Claro
    }
    val extras = if (escuro) {
        CoresExtras(
            barra = if (coresDoSistema) esquema.surfaceContainer else Color(0xFF2A1A4A),
            noBarra = Color.White,
            novidade = Color(0xFF4A3F1A),
            entregue = Color(0xFF4DB6AC),
            fundo = Brush.verticalGradient(listOf(esquema.background, esquema.background)),
        )
    } else {
        CoresExtras(
            barra = if (coresDoSistema) esquema.primary else PrimaryVariant,
            noBarra = if (coresDoSistema) esquema.onPrimary else Color.White,
            novidade = Color(0xFFFFE9A8),
            entregue = Delivered,
            // Degradê do fundo da janela do PC.
            fundo = Brush.verticalGradient(listOf(Color(0xFFFBFDFF), Color(0xFFCFDEEF))),
        )
    }
    MaterialTheme(colorScheme = esquema, typography = Typography()) {
        CompositionLocalProvider(LocalCoresExtras provides extras) {
            Box(Modifier.fillMaxSize().background(extras.fundo)) { content() }
        }
    }
}
