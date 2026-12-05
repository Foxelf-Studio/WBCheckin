package foxelf.workbuddy.checkin.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.MotionScheme
import androidx.wear.compose.material3.Typography

val LocalScreenRound = staticCompositionLocalOf { true }

/**
 * 绿色强调色（取自 WorkBuddy 图标的主色），深色底 + 高对比薄荷绿。
 */
private val GreenScheme = ColorScheme(
    primary = Color(0xFF4EE0A6),
    primaryDim = Color(0xFF38C78F),
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF00513C),
    onPrimaryContainer = Color(0xFF79F8C2),
    secondary = Color(0xFFB2CCBE),
    secondaryDim = Color(0xFF98B2A4),
    onSecondary = Color(0xFF1D352A),
    secondaryContainer = Color(0xFF334C40),
    onSecondaryContainer = Color(0xFFCEE9DA),
    tertiary = Color(0xFF8CD6B4),
    tertiaryDim = Color(0xFF72BC9B),
    onTertiary = Color(0xFF00382A),
    tertiaryContainer = Color(0xFF00513C),
    onTertiaryContainer = Color(0xFFA8F2D2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color.Black,
    onBackground = Color(0xFFE1E9E3),
    onSurface = Color(0xFFE1E9E3),
    onSurfaceVariant = Color(0xFFBFC9C2),
    outline = Color(0xFF89938D),
    outlineVariant = Color(0xFF3F4944),
    surfaceContainerLow = Color(0xFF101815),
    surfaceContainer = Color(0xFF16211C),
    surfaceContainerHigh = Color(0xFF1F2B25),
)

@Composable
fun WbTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalScreenRound provides LocalConfiguration.current.isScreenRound) {
        MaterialTheme(
            colorScheme = GreenScheme,
            typography = Typography(defaultFontFamily = FontFamily.Default),
            motionScheme = MotionScheme.expressive(),
            content = content,
        )
    }
}
