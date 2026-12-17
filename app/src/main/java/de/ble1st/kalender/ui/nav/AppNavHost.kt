package de.ble1st.kalender.ui.nav

import androidx.compose.runtime.Composable
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import de.ble1st.kalender.ui.accounts.AccountSetupScreen
import de.ble1st.kalender.ui.day.DayAgendaScreen
import de.ble1st.kalender.ui.event.EventEditorScreen
import de.ble1st.kalender.ui.month.MonthViewScreen
import de.ble1st.kalender.ui.settings.LizenzScreen
import de.ble1st.kalender.ui.settings.SettingsScreen
import java.time.LocalDate

/**
 * Routen tragen ausschließlich primitive Werte (ISO-8601-Datumsstrings, Long-IDs) als
 * Pfadsegmente – nie komplexe/kodierte Werte. Navigation-Compose dekodiert Pfadsegmente
 * automatisch; ein zusätzlicher manueller Decode-Schritt kann dabei prozentkodierte Zeichen
 * lautlos beschädigen (siehe der entsprechende Uri-Bug im Betrachter-Projekt). Da hier nie ein
 * Uri/String mit Sonderzeichen durch eine Route läuft, tritt diese Fehlerklasse gar nicht erst auf.
 */
private object Routes {
    const val MONTH = "month"
    const val DAY = "day/{dateIso}"
    const val EVENT_NEW = "event_new/{calendarId}/{dateIso}"
    const val EVENT_EDIT = "event_edit/{objectId}?instanceMillis={instanceMillis}"
    const val ACCOUNT_SETUP = "account_setup"
    const val SETTINGS = "settings"
    const val LIZENZEN = "lizenzen"

    /** -1 steht für „kein Vorkommen einer Serie geöffnet“ – Navigation-Compose kennt kein
     * nullable Long als Pfadargument. */
    const val NO_INSTANCE = -1L

    fun day(dateIso: String) = "day/$dateIso"
    fun eventNew(calendarId: Long, dateIso: String) = "event_new/$calendarId/$dateIso"
    fun eventEdit(objectId: Long, instanceMillis: Long? = null) = "event_edit/$objectId?instanceMillis=${instanceMillis ?: NO_INSTANCE}"
}

@Composable
fun AppNavHost() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.MONTH) {
        composable(Routes.MONTH) {
            MonthViewScreen(
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onNewEvent = { calendarId, date -> navController.navigate(Routes.eventNew(calendarId, date.toString())) },
                onOpenEvent = { objectId, instanceMillis -> navController.navigate(Routes.eventEdit(objectId, instanceMillis)) },
            )
        }
        composable(
            route = Routes.DAY,
            arguments = listOf(navArgument("dateIso") { type = NavType.StringType }),
        ) { entry ->
            val dateIso = entry.arguments?.getString("dateIso") ?: return@composable
            DayAgendaScreen(
                date = LocalDate.parse(dateIso),
                onBack = { navController.popBackStack() },
                onOpenEvent = { objectId, instanceMillis -> navController.navigate(Routes.eventEdit(objectId, instanceMillis)) },
                onNewEvent = { calendarId, date -> navController.navigate(Routes.eventNew(calendarId, date.toString())) },
            )
        }
        composable(
            route = Routes.EVENT_NEW,
            arguments = listOf(
                navArgument("calendarId") { type = NavType.LongType },
                navArgument("dateIso") { type = NavType.StringType },
            ),
        ) { entry ->
            val calendarId = entry.arguments?.getLong("calendarId") ?: return@composable
            val dateIso = entry.arguments?.getString("dateIso") ?: return@composable
            EventEditorScreen(
                objectId = null,
                instanceMillis = null,
                defaultCalendarId = calendarId,
                defaultDate = LocalDate.parse(dateIso),
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
                onDeleted = { navController.popBackStack() },
            )
        }
        composable(
            route = Routes.EVENT_EDIT,
            arguments = listOf(
                navArgument("objectId") { type = NavType.LongType },
                navArgument("instanceMillis") { type = NavType.LongType; defaultValue = Routes.NO_INSTANCE },
            ),
        ) { entry ->
            val objectId = entry.arguments?.getLong("objectId") ?: return@composable
            val instanceMillis = entry.arguments?.getLong("instanceMillis")?.takeIf { it != Routes.NO_INSTANCE }
            EventEditorScreen(
                objectId = objectId,
                instanceMillis = instanceMillis,
                defaultCalendarId = null,
                defaultDate = LocalDate.now(),
                onBack = { navController.popBackStack() },
                onSaved = { navController.popBackStack() },
                onDeleted = { navController.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                onBack = { navController.popBackStack() },
                onOpenAccountSetup = { navController.navigate(Routes.ACCOUNT_SETUP) },
                onOpenLizenzen = { navController.navigate(Routes.LIZENZEN) },
            )
        }
        composable(Routes.LIZENZEN) {
            LizenzScreen(onBack = { navController.popBackStack() })
        }
        composable(Routes.ACCOUNT_SETUP) {
            AccountSetupScreen(onBack = { navController.popBackStack() })
        }
    }
}
