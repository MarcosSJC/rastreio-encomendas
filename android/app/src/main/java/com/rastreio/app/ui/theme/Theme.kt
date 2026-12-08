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

// Escuro "Noite" (o mesmo degradê do widget): índigo no alto, quase preto no meio, verde-água embaixo.
private val NoiteAlto = Color(0xFF312E81)
private val NoiteMeio = Color(0xFF1E1B4B)
private val NoiteBaixo = Color(0xFF0F766E)

// Claro "Noite clara": o par do escuro, com o mesmo degradê em tons suaves (lavanda-índigo puxando para
// verde-água), cartões de vidro branco e botões em índigo (principal) e verde-água (secundário).
private val Indigo = Color(0xFF312E81)
private val AguaEscura = Color(0xFF0F766E)
private val TextoClaro = Color(0xFF1E1B4B)
private val NoiteClaraAlto = Color(0xFFC7D2FE)
private val NoiteClaraMeio = Color(0xFFE0E7FF)
private val NoiteClaraBaixo = Color(0xFF99F6E4)

private val Claro = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Indigo,
    onPrimaryContainer = Color.White,
    secondary = AguaEscura,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCFBF1),
    onSecondaryContainer = Color(0xFF042F2C),
    tertiary = AguaEscura,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCCFBF1),
    onTertiaryContainer = Color(0xFF042F2C),
    error = ErrorRed,
    background = NoiteClaraMeio,
    onBackground = TextoClaro,
    // Vidro branco por cima do degradê; menus e caixas de diálogo (surfaceContainer*) ficam opacos.
    surface = Color(0xB8FFFFFF),
    onSurface = TextoClaro,
    surfaceVariant = Color(0x80FFFFFF),
    onSurfaceVariant = Color(0xFF4A4880),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF7F8FF),
    surfaceContainer = Color(0xFFF1F3FF),
    surfaceContainerHigh = Color(0xFFEBEEFF),
    surfaceContainerHighest = Color(0xFFE4E8FF),
    outline = Color(0xFF7C7FB0),
    outlineVariant = Color(0x99FFFFFF),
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
    // Fundo no degradê "Noite"; os cartões são vidro translúcido por cima dele. Menus e caixas de diálogo
    // (surfaceContainer*) ficam opacos, num índigo um tom acima, para o que está atrás não atrapalhar.
    background = NoiteMeio,
    onBackground = Color(0xFFEEEFFA),
    surface = Color(0x1FFFFFFF),
    onSurface = Color(0xFFEEEFFA),
    surfaceVariant = Color(0x29FFFFFF),
    onSurfaceVariant = Color(0xFFBFC2E0),
    surfaceContainerLowest = Color(0xFF1A1842),
    surfaceContainerLow = Color(0xFF221F57),
    surfaceContainer = Color(0xFF282566),
    surfaceContainerHigh = Color(0xFF2E2B70),
    surfaceContainerHighest = Color(0xFF34317A),
    outline = Color(0xFF8A8CB8),
    outlineVariant = Color(0x33FFFFFF),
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
            // Barra transparente: o degradê sobe até a barra de status.
            barra = if (coresDoSistema) esquema.surfaceContainer else Color.Transparent,
            noBarra = Color.White,
            novidade = Color(0xFF5C4F22),
            entregue = Color(0xFF4DD9CB),
            fundo = if (coresDoSistema) {
                Brush.verticalGradient(listOf(esquema.background, esquema.background))
            } else {
                Brush.linearGradient(listOf(NoiteAlto, NoiteMeio, NoiteBaixo))
            },
        )
    } else {
        CoresExtras(
            // Barra transparente com texto escuro: o degradê sobe até a barra de status.
            barra = if (coresDoSistema) esquema.primary else Color.Transparent,
            noBarra = if (coresDoSistema) esquema.onPrimary else TextoClaro,
            novidade = Color(0xFFFFF1C2),
            entregue = Delivered,
            fundo = if (coresDoSistema) {
                Brush.verticalGradient(listOf(esquema.background, esquema.background))
            } else {
                Brush.linearGradient(listOf(NoiteClaraAlto, NoiteClaraMeio, NoiteClaraBaixo))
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
