package ro.vatra.capturi

import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.FamilyDetail
import ro.vatra.core.model.HelperRef
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.Role
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Situation
import ro.vatra.core.model.Urgency
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.elder.TrustedContact
import java.time.Instant

/** Familia Pop, inventată, ca în demo: bunica Maria, Ioana și Andrei. */
internal object Pop {
    val maria = MemberOut("m-maria", "Maria", Role.ELDER, isMinor = false)
    val ioana = MemberOut("m-ioana", "Ioana", Role.ADULT, isMinor = false)
    val andrei = MemberOut("m-andrei", "Andrei", Role.MINOR, isMinor = true)
    private fun ref(member: MemberOut) = PersonRef(member.id, member.displayName)
    private val now = Instant.now().toString()

    val family = MyFamilyResponse(
        family = FamilyDetail("f-pop", "Familia Pop", "Europe/Bucharest"),
        members = listOf(maria, ioana, andrei),
        helperTimes = listOf(HelperRef(andrei.id, andrei.displayName)),
        supported = listOf(ref(maria)),
    )
    val shield = InboxItem(SignalType.SHIELD_STATUS, subjectId = andrei.id, subjectName = "Andrei", active = true, createdAt = now)
    val fraudRequest = InboxItem(
        SignalType.HELP_REQUEST, incidentId = "i-1", subjectId = maria.id, subjectName = "Maria",
        situation = Situation.POSSIBLE_BANK_FRAUD, urgency = Urgency.HIGH, state = IncidentState.HELP_REQUESTED, createdAt = now,
    )
    val incident = IncidentOut(
        "i-1", maria.id, IncidentState.HELP_REQUESTED, Situation.POSSIBLE_BANK_FRAUD, Urgency.HIGH, "Maria",
        helperName = null, deliveryStatus = DeliveryStatus.DELIVERED,
    )
    val kid = KidOut(
        andrei.id, "Andrei", tier = 2, minutesToday = 42, hasPin = true, noticeSeen = true, openRequests = 2, unseenAlerts = 0,
        guardians = listOf(ref(ioana)), devices = emptyList(),
    )
    val zone = KidZoneInfo(andrei.id, tier = 2, noticeVersion = 1, noticeSeen = true)
    val contacts = listOf(TrustedContact(ref(andrei), "0722123456"), TrustedContact(ref(ioana), null))
}
