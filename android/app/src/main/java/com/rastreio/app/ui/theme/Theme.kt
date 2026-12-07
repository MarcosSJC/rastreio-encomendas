package com.rastreio.app.ui.theme

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalContentColor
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
private val PrimaryVariant = Color(0xFF3700B3)
private val Delivered = Color(0xFF00897B)
private val ErrorRed = Color(0xFFC62828)
private val Ciano = Color(0xFF09F8E3)
private val FundoEscuro = Color(0xFF1F1A30)
private val FundoEscuroBaixo = Color(0xFF1F1A30)

// Claro no mesmo estilo do escuro: barra roxo-escuro, fundo lavanda bem clara e destaques em verde-água
// (o ciano do escuro é claro demais para texto sobre branco).
private val Agua = Color(0xFF00A396)
private val TextoClaro = Color(0xFF1F1A30)

private val Claro = lightColorScheme(
    primary = Agua,
    onPrimary = Color(0xFF06201F),
    primaryContainer = Agua,
    onPrimaryContainer = Color(0xFF06201F),
    secondary = Agua,
    onSecondary = Color(0xFF06201F),
    secondaryContainer = Color(0xFFCDF5F0),
    onSecondaryContainer = Color(0xFF00201D),
    tertiary = Delivered,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCDF5F0),
    onTertiaryContainer = Color(0xFF00201C),
    error = ErrorRed,
    background = Color(0xFFF6F4FB),
    onBackground = TextoClaro,
    surface = Color.White,
    onSurface = TextoClaro,
    surfaceVariant = Color(0xFFECE9F5),
    onSurfaceVariant = Color(0xFF5E5873),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8F7FC),
    surfaceContainer = Color(0xFFF2F0F8),
    surfaceContainerHigh = Color(0xFFECE9F5),
    surfaceContainerHighest = Color(0xFFE6E2F1),
    outline = Color(0xFF8C86A0),
    outlineVariant = Color(0xFFD9D4E8),
)

private val Escuro = darkColorScheme(
    // Ciano vivo (Tiffany) nos botões e links, sobre o fundo roxo-escuro.
    primary = Ciano,
    onPrimary = Color(0xFF0B2226),
    primaryContainer = Ciano,
    onPrimaryContainer = Color(0xFF0B2226),
    secondary = Ciano,
    onSecondary = Color(0xFF0B2226),
    secondaryContainer = Color(0xFF14524F),
    onSecondaryContainer = Color(0xFFB8F5EE),
    tertiary = Color(0xFF4DD9CB),
    onTertiary = Color(0xFF00201C),
    tertiaryContainer = Color(0xFF14524F),
    onTertiaryContainer = Color(0xFFB8F5EE),
    error = Color(0xFFEF9A9A),
    // Roxo-escuro azulado (não preto), cartões um tom acima.
    background = FundoEscuro,
    onBackground = Color(0xFFECEAF4),
    surface = Color(0xFF312847),
    onSurface = Color(0xFFECEAF4),
    surfaceVariant = Color(0xFF3A314E),
    onSurfaceVariant = Color(0xFFA9A3BC),
    surfaceContainerLowest = Color(0xFF241E37),
    surfaceContainerLow = Color(0xFF2B2440),
    surfaceContainer = Color(0xFF312847),
    surfaceContainerHigh = Color(0xFF352D4B),
    surfaceContainerHighest = Color(0xFF3A314E),
    outline = Color(0xFF7E7894),
    outlineVariant = Color(0xFF453C5C),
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
    CoresExtras(PrimaryVariant, Color.White, Color(0xFFFFF1C2), Delivered, Brush.verticalGradient(listOf(Color.White, Color.White)))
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
            barra = if (coresDoSistema) esquema.surfaceContainer else FundoEscuro,
            noBarra = Color.White,
            novidade = Color(0xFF5C4F22),
            entregue = Color(0xFF4DD9CB),
            // Cor lisa da referência (roxo-escuro azulado).
            fundo = if (coresDoSistema) {
                Brush.verticalGradient(listOf(esquema.background, esquema.background))
            } else {
                Brush.verticalGradient(listOf(FundoEscuro, FundoEscuroBaixo))
            },
        )
    } else {
        CoresExtras(
            barra = if (coresDoSistema) esquema.primary else FundoEscuro,
            noBarra = if (coresDoSistema) esquema.onPrimary else Color.White,
            novidade = Color(0xFFFFF1C2),
            entregue = Delivered,
            // Lavanda bem clara, puxando para o roxo da barra.
            fundo = if (coresDoSistema) {
                Brush.verticalGradient(listOf(esquema.background, esquema.background))
            } else {
                Brush.verticalGradient(listOf(Color(0xFFF6F4FB), Color(0xFFE9E5F5)))
            },
        )
    }
    MaterialTheme(colorScheme = esquema, typography = Typography()) {
        // Telas com fundo transparente (o degradê) herdam esta cor de texto; sem ela o texto
        // solto saía preto no modo escuro.
        CompositionLocalProvider(LocalCoresExtras provides extras, LocalContentColor provides esquema.onBackground) {
            Box(Modifier.fillMaxSize().background(extras.fundo)) { content() }
        }
    }
}
