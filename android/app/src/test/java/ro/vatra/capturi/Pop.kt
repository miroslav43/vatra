package ro.vatra.capturi

import ro.vatra.core.db.JournalEntryEntity
import ro.vatra.core.model.ApprovalOut
import ro.vatra.core.model.ChannelSuggestion
import ro.vatra.core.model.ConsentOut
import ro.vatra.core.model.Decision
import ro.vatra.core.model.DeliveryStatus
import ro.vatra.core.model.FamilyDetail
import ro.vatra.core.model.GateDecision
import ro.vatra.core.model.GuardianOfferOut
import ro.vatra.core.model.HelperRef
import ro.vatra.core.model.HistoryDay
import ro.vatra.core.model.HistoryItem
import ro.vatra.core.model.InboxItem
import ro.vatra.core.model.IncidentOut
import ro.vatra.core.model.IncidentState
import ro.vatra.core.model.ItemOut
import ro.vatra.core.model.KidAlertCategory
import ro.vatra.core.model.KidAlertOut
import ro.vatra.core.model.KidDeviceKind
import ro.vatra.core.model.KidDeviceOut
import ro.vatra.core.model.KidEventKind
import ro.vatra.core.model.KidOut
import ro.vatra.core.model.KidProfileContent
import ro.vatra.core.model.KidProfileOut
import ro.vatra.core.model.KidRequestOut
import ro.vatra.core.model.KidRequestState
import ro.vatra.core.model.KidTopic
import ro.vatra.core.model.MemberOut
import ro.vatra.core.model.MyFamilyResponse
import ro.vatra.core.model.PersonRef
import ro.vatra.core.model.PlanKind
import ro.vatra.core.model.PlanOut
import ro.vatra.core.model.PlanState
import ro.vatra.core.model.ProfileFact
import ro.vatra.core.model.ProfileNote
import ro.vatra.core.model.Role
import ro.vatra.core.model.SignalType
import ro.vatra.core.model.Situation
import ro.vatra.core.model.TargetKind
import ro.vatra.core.model.TierAdviceOut
import ro.vatra.core.model.Urgency
import ro.vatra.shield.KidZoneInfo
import ro.vatra.ui.elder.TrustedContact
import java.time.Instant
import java.time.LocalDate

/** Familia Pop, inventată, ca în demo: bunica Maria, Ioana și Andrei. */
@Suppress("MaxLineLength")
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
    private fun ago(days: Long, hours: Long = 0) = Instant.now().minusSeconds(days * 86_400 + hours * 3_600).toString()
    private fun day(back: Long) = LocalDate.now().minusDays(back).toString()

    val elena = MemberOut("m-elena", "Elena", Role.ADULT, isMinor = false)
    private fun video(id: String, title: String, channel: String, seconds: Int) =
        ItemOut(TargetKind.VIDEO, id, title, channelId = "c-$channel", channelTitle = channel, durationS = seconds)
    private fun channel(title: String) = ItemOut(TargetKind.CHANNEL, "c-$title", title)
    private fun site(domain: String) = ItemOut(TargetKind.SITE, domain, domain)
    private val volcano = video("v1", "De ce erup vulcanii?", "Știința pe scurt", 432)
    private val guitar = video("v2", "Chitară pentru începători: primele trei acorduri", "Ora de chitară", 780)

    val devices = listOf(
        KidDeviceOut("d1", KidDeviceKind.TV, "Televizorul din sufragerie", lastSeenAt = ago(0, 2)),
        KidDeviceOut("d2", KidDeviceKind.BROWSER, "Chrome pe laptop", lastSeenAt = ago(3), silent = true),
        KidDeviceOut("d3", KidDeviceKind.PHONE, "Telefonul lui Andrei", lastSeenAt = ago(0, 1)),
    )
    val kidFull = kid.copy(
        dailyMinutes = 60, devices = devices, guardians = listOf(ref(ioana), ref(elena)), unseenAlerts = 1,
        tierAdvice = TierAdviceOut("a1", 2, 3, "Trei săptămâni la rând a cerut voie și aproape totul a fost în regulă.", ago(1)),
    )
    val kidCalm = kid.copy(openRequests = 0, dailyMinutes = 60, devices = devices.filterNot { it.silent })
    val kidNew = KidOut(
        "k-mara", "Mara", tier = 1, minutesToday = 0, hasPin = false, noticeSeen = false, openRequests = 0, unseenAlerts = 0,
        guardians = listOf(ref(ioana)), devices = emptyList(),
    )
    /** Cu cont și telefon conectat, dar fără oameni de sprijin și fără PIN; cineva e propus ca tutore. */
    val kidAlone = kidFull.copy(
        accountUsername = "andrei.pop", hasHelpers = false, hasPin = false, noticeSeen = false,
        pendingGuardians = listOf(PersonRef("m-sorin", "Sorin")),
    )
    /** Cu cont, PIN și oameni de sprijin: totul la locul lui. */
    val kidSet = kidFull.copy(accountUsername = "andrei.pop", pendingGuardians = listOf(PersonRef("m-sorin", "Sorin")))
    val offers = listOf(GuardianOfferOut(PersonRef("m-mara", "Mara"), "Ioana", ago(0, 2)))
    val unclaimed = listOf(PersonRef("m-radu", "Radu"))
    val requests = listOf(
        KidRequestOut("r1", volcano, channel("Știința pe scurt"), KidRequestState.OPEN, ago(0, 1)),
        KidRequestOut("r2", site("jocuri-logice.ro"), null, KidRequestState.OPEN, ago(0, 3)),
    )
    val alerts = listOf(
        KidAlertOut(
            "al1", KidAlertCategory.BULLYING, ago(0, 4), seen = false,
            advice = listOf("Întreabă-l cum a fost la școală, fără să pomenești căutarea.", "Ascultă întâi, apoi hotărâți împreună ce faceți."),
        ),
    )
    val approvals = listOf(
        ApprovalOut("p1", channel("Știința pe scurt"), Decision.ALLOW, KidTopic.SCIENCE, ago(2)),
        ApprovalOut("p2", guitar, Decision.ALLOW, KidTopic.MUSIC, ago(4)),
        ApprovalOut("p3", site("wikipedia.org"), Decision.ALLOW, null, ago(6)),
    )
    val history = listOf(
        HistoryDay(
            day(0), 42,
            listOf(
                HistoryItem(KidEventKind.WATCH, ago(0, 1), 24, volcano, deviceLabel = "Televizorul din sufragerie"),
                HistoryItem(KidEventKind.SEARCH, ago(0, 2), query = "cum se face un vulcan din lut", deviceLabel = "Chrome pe laptop"),
                HistoryItem(KidEventKind.BLOCKED, ago(0, 3), item = site("pariuri-demo.ro"), deviceLabel = "Telefonul lui Andrei"),
            ),
        ),
        HistoryDay(day(1), 18, listOf(HistoryItem(KidEventKind.WATCH, ago(1), 18, guitar), HistoryItem(KidEventKind.SITE, ago(1, 2), item = site("wikipedia.org")))),
    )
    val profile = KidProfileOut(
        day(5), ago(1), "AI",
        KidProfileContent(
            "Săptămâna asta s-a uitat mai ales la știință și a început să învețe chitară.",
            interests = listOf(ProfileNote("Știința îl prinde: s-a întors la aceleași canale.", listOf("f1")), ProfileNote("A apărut chitara.", listOf("f2"))),
            changes = listOf(ProfileNote("Mai puține jocuri decât săptămâna trecută.", listOf("f3"))),
            talkAbout = listOf(ProfileNote("Întreabă-l ce piesă vrea să cânte întâi.", listOf("f2"))),
            facts = listOf(
                ProfileFact("f1", "92 de minute de știință, în 4 zile"),
                ProfileFact("f2", "3 video-uri despre chitară"),
                ProfileFact("f3", "Jocuri: 12 minute, față de 40"),
            ),
        ),
        suggestions = listOf(ChannelSuggestion(channel("Atelierul de experimente"), KidTopic.SCIENCE, "Fiindcă se uită des la știință.")),
        kidReply = "Da, dar chitara e pentru școală.",
    )

    private fun plan(id: String, kind: PlanKind, state: PlanState, mine: Boolean, with: MemberOut, due: Boolean = false) = PlanOut(
        id, kind, state, mine, ref(with), ago(9), acceptedAt = if (state == PlanState.PROPOSED) null else ago(8),
        endedAt = if (state == PlanState.ENDED) ago(1) else null, endedByMe = if (state == PlanState.ENDED) true else null, questionDue = due,
    )
    val plans = listOf(
        plan("pl1", PlanKind.CALL_BEFORE_PAYING, PlanState.PROPOSED, false, maria),
        plan("pl2", PlanKind.WEEKLY_CALL, PlanState.ACTIVE, true, maria, due = true),
        plan("pl3", PlanKind.SHIELD_TALK, PlanState.PROPOSED, true, andrei),
        plan("pl4", PlanKind.CHECK_TOGETHER, PlanState.ENDED, true, maria),
    )
    val helpGrant = ConsentOut("g1", andrei.id, "Andrei", SignalType.HELP_REQUEST, autoSend = true, version = 2)
    val consents = listOf(
        helpGrant,
        ConsentOut("g2", ioana.id, "Ioana", SignalType.ALL_GOOD, autoSend = false, version = 1),
        ConsentOut("g3", ioana.id, "Ioana", SignalType.HELP_REQUEST, autoSend = false, version = 1, revokedAt = ago(2)),
    )
    val journal = listOf(
        JournalEntryEntity("j1", SignalType.HELP_REQUEST, "Andrei", listOf("situation", "urgency", "signal_id", "created_at"), 2, GateDecision.ALLOW, null, ago(0, 2)),
        JournalEntryEntity("j2", SignalType.HELP_REQUEST, "Ioana", listOf("situation", "urgency", "signal_id"), null, GateDecision.REJECT, "NO_CONSENT", ago(1)),
        JournalEntryEntity("j3", SignalType.HELP_NOW, "Andrei", listOf("signal_id", "created_at"), null, GateDecision.ALLOW, null, ago(3)),
    )
    val proposal = InboxItem(SignalType.PROPOSAL, subjectId = maria.id, subjectName = "Maria", createdAt = now)

    val zone = KidZoneInfo(andrei.id, tier = 2, noticeVersion = 1, noticeSeen = true)
    val contacts = listOf(TrustedContact(ref(andrei), "0722123456"), TrustedContact(ref(ioana), null))
}
