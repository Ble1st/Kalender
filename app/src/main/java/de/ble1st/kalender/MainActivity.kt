package de.ble1st.kalender

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.kalender.ui.nav.AppNavHost
import de.ble1st.kalender.ui.theme.KalenderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KalenderTheme {
                AppNavHost()
            }
        }
    }
}
