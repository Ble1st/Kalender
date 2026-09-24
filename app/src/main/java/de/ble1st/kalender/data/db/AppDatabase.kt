package de.ble1st.kalender.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import de.ble1st.kalender.data.crypto.CredentialStore
import android.util.Log
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.io.File

@Database(
    entities = [CalDavAccountEntity::class, CalendarEntity::class, CalendarObjectEntity::class],
    version = 2,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): CalDavAccountDao
    abstract fun calendarDao(): CalendarDao
    abstract fun calendarObjectDao(): CalendarObjectDao

    companion object {
        /** v1 -> v2: Unique-Index gegen doppelte calendar_objects-Zeilen mit derselben href, plus
         * cleartextConfirmed-Spalte für Konten (siehe CalendarObjectEntity/CalDavAccountEntity).
         * App wurde noch nicht gegen einen echten Server produktiv eingesetzt, daher genügt eine
         * einfache additive Migration ohne Datenübernahme-Logik. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE caldav_accounts ADD COLUMN cleartextConfirmed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_calendar_objects_href ON calendar_objects(href)")
            }
        }

        private const val TAG = "AppDatabase"
        private const val DB_NAME = "kalender.db"

        /**
         * SQLCipher über `net.zetetic:sqlcipher-android` (Nachfolger der abgekündigten
         * `android-database-sqlcipher`, Audit 2026-09-23, M4). Beide Bibliotheken sind SQLCipher 4 mit
         * identischen Standardparametern (PBKDF2-HMAC-SHA512, 256 000 Iterationen, 4-KiB-Seiten), und
         * die Passphrase wird in beiden Fällen als dieselben Roh-Bytes an `sqlite3_key` übergeben –
         * eine mit der alten Bibliothek angelegte `kalender.db` öffnet daher ohne `cipher_migrate`.
         * Die native Bibliothek lädt [de.ble1st.kalender.KalenderApp.onCreate].
         */
        fun create(context: Context): AppDatabase {
            val passphrase = CredentialStore(context).getOrCreateDatabasePassphrase()
            if (passphrase.newlyCreated) quarantineUnreadableDatabase(context)
            val factory = SupportOpenHelperFactory(passphrase.bytes)
            return Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, DB_NAME)
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2)
                .build()
        }

        /** Gibt es schon eine Datenbankdatei, aber keine (lesbare) Passphrase mehr, ist sie mit der neuen
         * nicht zu öffnen – Room würde bei jedem Start mit "file is not a database" abstürzen. Statt zu
         * löschen, wird sie samt WAL/SHM beiseitegelegt; die Termine kommen beim nächsten Sync vom
         * CalDAV-Server zurück, nur noch nicht hochgeladene lokale Änderungen gehen verloren. */
        private fun quarantineUnreadableDatabase(context: Context) {
            val db = context.getDatabasePath(DB_NAME)
            if (!db.exists()) return
            val suffix = ".unreadable-${System.currentTimeMillis()}"
            for (file in listOf(db, File(db.path + "-wal"), File(db.path + "-shm"), File(db.path + "-journal"))) {
                if (file.exists() && !file.renameTo(File(file.path + suffix))) file.delete()
            }
            Log.e(TAG, "Datenbank-Passphrase fehlte – bestehende $DB_NAME nach *$suffix verschoben, starte leer")
        }
    }
}
