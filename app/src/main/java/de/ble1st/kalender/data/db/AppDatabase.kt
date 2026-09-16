package de.ble1st.kalender.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import de.ble1st.kalender.data.crypto.CredentialStore
import net.sqlcipher.database.SupportFactory

@Database(
    entities = [CalDavAccountEntity::class, CalendarEntity::class, CalendarObjectEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): CalDavAccountDao
    abstract fun calendarDao(): CalendarDao
    abstract fun calendarObjectDao(): CalendarObjectDao

    companion object {
        fun create(context: Context): AppDatabase {
            val passphrase = CredentialStore(context).getOrCreateDatabasePassphrase()
            val factory = SupportFactory(passphrase)
            return Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "kalender.db")
                .openHelperFactory(factory)
                .build()
        }
    }
}
