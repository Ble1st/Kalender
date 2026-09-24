package de.ble1st.kalender

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import de.ble1st.kalender.ui.nav.AppNavHost
import de.ble1st.kalender.ui.theme.KalenderTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Termine und Kontodaten nicht in der Übersicht der zuletzt genutzten Apps, nicht in
        // Screenshots/Bildschirmaufnahmen. Nur im Debug-Build aus, damit UI-Screenshots für Design-
        // Checks möglich bleiben (Audit 2026-09-23, H7).
        if (!BuildConfig.DEBUG) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        }
        enableEdgeToEdge()
        setContent {
            KalenderTheme {
                AppNavHost()
            }
        }
    }
}
