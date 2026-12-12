package ro.vatra.core.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import ro.vatra.core.model.Category
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.GateDecision
import ro.vatra.core.model.HelpKind
import ro.vatra.core.model.JournalEntryOut
import ro.vatra.core.model.ShieldAction
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Situation
import ro.vatra.core.model.VerdictSource

/*
 * Enumerările se salvează prin numele lor (convertorul implicit Room pentru enum).
 * Pentru enumerările MAJUSCULE numele coincide cu valoarea din JSON.
 */

/**
 * Coada locală pentru cererile de ajutor (F4). `requestId` este și cheia de idempotență pe server.
 * status: PENDING (încă pe telefon) → SENT (serverul a primit) → DELIVERED → ACKNOWLEDGED, sau FAILED.
 */
@Entity(tableName = "outbox")
data class OutboxItem(
    @PrimaryKey @ColumnInfo(name = "request_id") val requestId: String,
    val kind: HelpKind,
    val situation: Situation? = null,
    val status: DeliveryStatus = DeliveryStatus.PENDING,
    @ColumnInfo(name = "incident_id") val incidentId: String? = null,
    /** Milisecunde de la epoch, pe ceasul telefonului. */
    @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
)

/** Copia locală a jurnalului (oglinda JournalEntryOut). */
@Entity(tableName = "journal_entries")
data class JournalEntryEntity(
    @PrimaryKey val id: String,
    @ColumnInfo(name = "signal_type") val signalType: SignalType,
    @ColumnInfo(name = "recipient_name") val recipientName: String? = null,
    /** Numele câmpurilor trimise (nu valorile). Salvat ca JSON prin Converters. */
    val fields: List<String>,
    @ColumnInfo(name = "grant_version") val grantVersion: Int? = null,
    val decision: GateDecision,
    val reason: String? = null,
    /** ISO-8601, cum vine de la server. */
    @ColumnInfo(name = "created_at") val createdAt: String,
)

fun JournalEntryOut.toEntity(): JournalEntryEntity = JournalEntryEntity(
    id = id,
    signalType = signalType,
    recipientName = recipientName,
    fields = fields,
    grantVersion = grantVersion,
    decision = decision,
    reason = reason,
    createdAt = createdAt,
)

fun JournalEntryEntity.toOut(): JournalEntryOut = JournalEntryOut(
    id = id,
    signalType = signalType,
    recipientName = recipientName,
    fields = fields,
    grantVersion = grantVersion,
    decision = decision,
    reason = reason,
    createdAt = createdAt,
)

/** Un domeniu cunoscut de scut: din listele din assets (LIST) sau din verdictele serverului (AI, REVIEW). */
@Entity(tableName = "shield_domains")
data class ShieldDomain(
    @PrimaryKey val domain: String,
    val category: Category,
    val source: VerdictSource,
    val action: ShieldAction,
)

/** Chei simple ale scutului, de exemplu versiunea listelor (vezi ShieldMetaKeys). */
@Entity(tableName = "shield_meta")
data class ShieldMeta(
    @PrimaryKey val key: String,
    val value: String,
)

object ShieldMetaKeys {
    /** Ultima versiune primită de la `GET /shield/lists?since=N`. */
    const val LISTS_VERSION = "lists_version"

    /** Contorul zilnic de blocări (WP-C3): `aaaa-ll-zz|n`. Fără domenii, fără istoric (ShieldStats). */
    const val BLOCKED_TODAY = "blocked_today"

    /** Ultima stare trimisă cu succes la `POST /shield/status`: "true" sau "false" (ShieldStatusWorker). */
    const val STATUS_SENT = "status_sent"
}
