package de.ble1st.kalender.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import de.ble1st.kalender.data.crypto.CredentialStore
import net.sqlcipher.database.SupportFactory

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

        fun create(context: Context): AppDatabase {
            val passphrase = CredentialStore(context).getOrCreateDatabasePassphrase()
            val factory = SupportFactory(passphrase)
            return Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "kalender.db")
                .openHelperFactory(factory)
                .addMigrations(MIGRATION_1_2)
                .build()
        }
    }
}
