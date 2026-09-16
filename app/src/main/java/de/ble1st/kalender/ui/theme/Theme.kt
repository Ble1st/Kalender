package de.ble1st.kalender.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val Indigo80 = Color(0xFFC3C7F5)
private val Indigo40 = Color(0xFF33397A)
private val Rose80 = Color(0xFFFFB3C1)
private val Ink90 = Color(0xFFF7F7FB)
private val Ink10 = Color(0xFF14172B)

private val LightColors = lightColorScheme(
    primary = Color(0xFF3B4291),
    onPrimary = Color.White,
    primaryContainer = Indigo80,
    onPrimaryContainer = Color(0xFF0A0F3D),
    secondary = Color(0xFFB23A54),
    secondaryContainer = Rose80,
    background = Ink90,
    surface = Ink90,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFBBC1F5),
    onPrimary = Indigo40,
    primaryContainer = Color(0xFF33397A),
    onPrimaryContainer = Indigo80,
    secondary = Color(0xFFF2637D),
    background = Ink10,
    surface = Ink10,
)

/** MaterialExpressiveTheme ist in material3 1.4.0 intern (gleiche Begründung wie in den
 * Geschwisterprojekten), daher wird der Expressive-Look über großzügigere Ecken-Radien auf Basis
 * der öffentlichen MaterialTheme-Composable nachgebildet. */
private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun KalenderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        shapes = ExpressiveShapes,
        content = content,
    )
}
