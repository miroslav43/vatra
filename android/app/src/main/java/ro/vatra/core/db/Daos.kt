package ro.vatra.core.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import ro.vatra.core.model.DeliveryStatus

@Dao
interface OutboxDao {
    /** Idempotent: același requestId nu se inserează de două ori. Întoarce -1 dacă exista deja. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(item: OutboxItem): Long

    @Query("SELECT * FROM outbox WHERE request_id = :requestId")
    suspend fun get(requestId: String): OutboxItem?

    @Query("SELECT * FROM outbox WHERE request_id = :requestId")
    fun observe(requestId: String): Flow<OutboxItem?>

    @Query("SELECT * FROM outbox ORDER BY created_at DESC")
    fun observeAll(): Flow<List<OutboxItem>>

    @Query("SELECT * FROM outbox WHERE status = :status ORDER BY created_at ASC")
    suspend fun withStatus(status: DeliveryStatus = DeliveryStatus.PENDING): List<OutboxItem>

    @Query("UPDATE outbox SET status = :status, incident_id = COALESCE(:incidentId, incident_id) WHERE request_id = :requestId")
    suspend fun updateStatus(requestId: String, status: DeliveryStatus, incidentId: String? = null)

    @Query("DELETE FROM outbox WHERE request_id = :requestId")
    suspend fun delete(requestId: String)
}

@Dao
interface JournalDao {
    @Query("SELECT * FROM journal_entries ORDER BY created_at DESC")
    fun observeAll(): Flow<List<JournalEntryEntity>>

    @Upsert
    suspend fun upsertAll(entries: List<JournalEntryEntity>)

    @Query("DELETE FROM journal_entries")
    suspend fun deleteAll()

    /** Înlocuiește copia locală cu lista primită de la `GET /me/journal`. */
    @Transaction
    suspend fun replaceAll(entries: List<JournalEntryEntity>) {
        deleteAll()
        upsertAll(entries)
    }
}

@Dao
interface ShieldDomainDao {
    @Query("SELECT * FROM shield_domains ORDER BY domain")
    fun observeAll(): Flow<List<ShieldDomain>>

    @Query("SELECT * FROM shield_domains WHERE domain = :domain")
    suspend fun find(domain: String): ShieldDomain?

    @Query("SELECT * FROM shield_domains")
    suspend fun all(): List<ShieldDomain>

    @Upsert
    suspend fun upsertAll(domains: List<ShieldDomain>)

    @Query("DELETE FROM shield_domains WHERE domain IN (:domains)")
    suspend fun deleteAll(domains: List<String>)

    @Query("SELECT COUNT(*) FROM shield_domains")
    suspend fun count(): Int
}

@Dao
interface ShieldMetaDao {
    @Query("SELECT value FROM shield_meta WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Query("SELECT value FROM shield_meta WHERE `key` = :key")
    fun observe(key: String): Flow<String?>

    @Upsert
    suspend fun put(meta: ShieldMeta)
}
