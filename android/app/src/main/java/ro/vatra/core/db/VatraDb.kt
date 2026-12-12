package ro.vatra.core.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * Baza locală: coada de trimitere, copia jurnalului, listele scutului.
 * Hackathon: la o schimbare de schemă se crește `version`, iar baza se recreează (fără migrații).
 */
@Database(
    entities = [OutboxItem::class, JournalEntryEntity::class, ShieldDomain::class, ShieldMeta::class],
    version = 1,
    exportSchema = false,
)
@TypeConverters(Converters::class)
abstract class VatraDb : RoomDatabase() {
    abstract fun outbox(): OutboxDao
    abstract fun journal(): JournalDao
    abstract fun shieldDomains(): ShieldDomainDao
    abstract fun shieldMeta(): ShieldMetaDao

    companion object {
        private const val NAME = "vatra.db"

        @Volatile
        private var instance: VatraDb? = null

        fun get(context: Context): VatraDb =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(context.applicationContext, VatraDb::class.java, NAME)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { instance = it }
            }
    }
}
