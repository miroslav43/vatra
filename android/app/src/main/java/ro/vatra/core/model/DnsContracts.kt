package ro.vatra.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * DNS-ul de familie (`/shield/dns-token`): oglinda backend/app/contracts_dns.py.
 * Adresa DoH conține tokenul; se arată o singură dată și nu se salvează pe telefon.
 */

/** Răspunsul la `POST /shield/dns-token`: adresa completă `https://…/v1/dns/<token>/dns-query`. */
@Serializable
data class DnsTokenCreated(
    val url: String,
    @SerialName("created_at") val createdAt: String,
)

/** `GET` și `DELETE /shield/dns-token`: dacă omul are o adresă pornită și de când. */
@Serializable
data class DnsTokenStatus(
    val active: Boolean,
    @SerialName("created_at") val createdAt: String? = null,
)
