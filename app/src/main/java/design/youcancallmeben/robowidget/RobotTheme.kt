package design.youcancallmeben.robowidget

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight

private val light = lightColorScheme(
    primary = Color(0xFF9A3A0C), onPrimary = Color(0xFFFFFBF7),
    primaryContainer = Color(0xFFFFD8C4), onPrimaryContainer = Color(0xFF502007),
    secondary = Color(0xFF635950), onSecondary = Color(0xFFFAF9F7),
    secondaryContainer = Color(0xFFE9E2DB), onSecondaryContainer = Color(0xFF292524),
    background = Color(0xFFFAF9F7), onBackground = Color(0xFF292524),
    surface = Color(0xFFFAF9F7), onSurface = Color(0xFF292524),
    surfaceContainerLowest = Color(0xFFFFFEFC), surfaceContainerLow = Color(0xFFF0EDE9),
    surfaceContainer = Color(0xFFE9E7E4), surfaceContainerHigh = Color(0xFFEDE8E2),
    surfaceContainerHighest = Color(0xFFE2DBD3),
    surfaceVariant = Color(0xFFE9E7E4), onSurfaceVariant = Color(0xFF57534E),
    outline = Color(0xFF81776E), outlineVariant = Color(0xFFD8D0C8),
    error = Color(0xFF9A2E1A), onError = Color(0xFFFFFBF7),
)

private val dark = darkColorScheme(
    primary = Color(0xFFFDA574), onPrimary = Color(0xFF421700),
    primaryContainer = Color(0xFF6D2909), onPrimaryContainer = Color(0xFFFFD8C4),
    secondary = Color(0xFFD4C8BC), onSecondary = Color(0xFF28221D),
    secondaryContainer = Color(0xFF39312B), onSecondaryContainer = Color(0xFFF5F3F0),
    background = Color(0xFF1C1917), onBackground = Color(0xFFF5F3F0),
    surface = Color(0xFF1C1917), onSurface = Color(0xFFF5F3F0),
    surfaceContainerLowest = Color(0xFF151210), surfaceContainerLow = Color(0xFF282320),
    surfaceContainer = Color(0xFF302A25), surfaceContainerHigh = Color(0xFF39312B),
    surfaceContainerHighest = Color(0xFF453A32),
    surfaceVariant = Color(0xFF342D27), onSurfaceVariant = Color(0xFFCFC5BB),
    outline = Color(0xFFA8A29E), outlineVariant = Color(0xFF51473E),
    error = Color(0xFFFFB49D), onError = Color(0xFF581704),
)

private val inter = FontFamily(
    Font(R.font.inter, weight = FontWeight.Normal),
    Font(R.font.inter_medium, weight = FontWeight.Medium),
)

private val interTypography = Typography().let {
    Typography(
        displayLarge = it.displayLarge.copy(fontFamily = inter),
        displayMedium = it.displayMedium.copy(fontFamily = inter),
        displaySmall = it.displaySmall.copy(fontFamily = inter),
        headlineLarge = it.headlineLarge.copy(fontFamily = inter),
        headlineMedium = it.headlineMedium.copy(fontFamily = inter),
        headlineSmall = it.headlineSmall.copy(fontFamily = inter),
        titleLarge = it.titleLarge.copy(fontFamily = inter),
        titleMedium = it.titleMedium.copy(fontFamily = inter),
        titleSmall = it.titleSmall.copy(fontFamily = inter),
        bodyLarge = it.bodyLarge.copy(fontFamily = inter),
        bodyMedium = it.bodyMedium.copy(fontFamily = inter),
        bodySmall = it.bodySmall.copy(fontFamily = inter),
        labelLarge = it.labelLarge.copy(fontFamily = inter),
        labelMedium = it.labelMedium.copy(fontFamily = inter),
        labelSmall = it.labelSmall.copy(fontFamily = inter),
    )
}

@Composable
internal fun RobotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) dark else light,
        typography = interTypography,
        content = content,
    )
}
