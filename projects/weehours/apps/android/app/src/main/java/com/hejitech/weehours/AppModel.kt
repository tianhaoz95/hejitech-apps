package com.hejitech.weehours

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hejitech.weehours.core.AccessToken
import com.hejitech.weehours.core.mayChange
import com.hejitech.weehours.core.member
import com.hejitech.weehours.core.can
import com.hejitech.weehours.core.Permission
import com.hejitech.weehours.core.AuthSession
import com.hejitech.weehours.core.Baby
import com.hejitech.weehours.core.BackendConfig
import com.hejitech.weehours.core.BackendError
import com.hejitech.weehours.core.CSVExport
import com.hejitech.weehours.core.DerivedLog
import com.hejitech.weehours.core.DoctorVisitPack
import com.hejitech.weehours.core.Entitlement
import com.hejitech.weehours.core.EntryPhoto
import com.hejitech.weehours.core.FieldValue
import com.hejitech.weehours.core.NursingStep
import com.hejitech.weehours.core.GlassesPairingCode
import com.hejitech.weehours.core.Household
import com.hejitech.weehours.core.InputKind
import com.hejitech.weehours.core.KeywordDecisionModel
import com.hejitech.weehours.core.LogCoding
import com.hejitech.weehours.core.LogEvent
import com.hejitech.weehours.core.LogService
import com.hejitech.weehours.core.MilkStash
import com.hejitech.weehours.core.OAuthGrant
import com.hejitech.weehours.core.PartnerActivity
import com.hejitech.weehours.core.PresenceChannel
import com.hejitech.weehours.core.Provenance
import com.hejitech.weehours.core.Session
import com.hejitech.weehours.core.SQLiteLogStore
import com.hejitech.weehours.core.ShiftSummary
import com.hejitech.weehours.core.SolidsSummary
import com.hejitech.weehours.core.StatusSnapshot
import com.hejitech.weehours.core.SupabaseClient
import com.hejitech.weehours.core.Surface
import com.hejitech.weehours.core.SystemOneHTTPModel
import com.hejitech.weehours.core.SystemType
import com.hejitech.weehours.core.TiltCompass
import com.hejitech.weehours.core.VoiceInterpreter
import com.hejitech.weehours.core.uuidString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class AppPhase {
    READY,
    ONBOARDING
}

/** The bottom bar's items; Speak is an action (it starts listening), the rest are tabs. */
enum class BarItem(val key: String, val label: String) {
    NOW("now", "Now"), TIMELINE("timeline", "Timeline"), SPEAK("speak", "Speak"), SETTINGS("settings", "Settings");

    companion object {
        val standard = listOf(NOW, TIMELINE, SPEAK, SETTINGS)

        /** The saved order, keeping every item once: unknown names dropped, missing ones added at the end. */
        fun decode(saved: String?): List<BarItem> {
            val items = saved.orEmpty().split(",").mapNotNull { k -> entries.firstOrNull { it.key == k } }.distinct()
            return if (items.isEmpty()) standard else items + standard.filter { it !in items }
        }

        fun encode(items: List<BarItem>): String = if (items == standard) "" else items.joinToString(",") { it.key }
    }
}

enum class MainTab {
    NOW,
    TIMELINE,
    SETTINGS
}

enum class TimelineDensity(val label: String) {
    DAYS("Days"),
    GRID("24h Grid"),
    CARDS("Cards"),
    AUDIT("Audit Log")
}

class AppModel(application: Application) : AndroidViewModel(application) {
    private val appContext: Context = application.applicationContext
    private val prefs = appContext.getSharedPreferences("weehours_prefs", Context.MODE_PRIVATE)

    val store: SQLiteLogStore
    val supabase: SupabaseClient
    val service: LogService
    val voice: VoiceService
    val reminders: ReminderScheduler
    private var presence: PresenceChannel? = null

    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    private val _nowTick = MutableStateFlow(Date())
    val nowTick: StateFlow<Date> = _nowTick.asStateFlow()

    private val _phase = MutableStateFlow(AppPhase.READY)
    val phase: StateFlow<AppPhase> = _phase.asStateFlow()

    private val _currentTab = MutableStateFlow(MainTab.NOW)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    private val _selectedBabyIds = MutableStateFlow<Set<UUID>>(emptySet())
    val selectedBabyIds: StateFlow<Set<UUID>> = _selectedBabyIds.asStateFlow()

    private val _listeningSheetOpen = MutableStateFlow(false)
    val listeningSheetOpen: StateFlow<Boolean> = _listeningSheetOpen.asStateFlow()

    private val _reviewSheetOpen = MutableStateFlow(false)
    val reviewSheetOpen: StateFlow<Boolean> = _reviewSheetOpen.asStateFlow()

    private val _nightHudOverride = MutableStateFlow<Boolean?>(null)
    val nightHudOverride: StateFlow<Boolean?> = _nightHudOverride.asStateFlow()

    // The bottom bar's order, chosen under Settings (this phone only).
    private val _barOrder = MutableStateFlow(BarItem.decode(prefs.getString("bar_order", "")))
    val barOrder: StateFlow<List<BarItem>> = _barOrder.asStateFlow()

    fun setBarOrder(items: List<BarItem>) {
        prefs.edit().putString("bar_order", BarItem.encode(items)).apply()
        _barOrder.value = BarItem.decode(BarItem.encode(items))
    }

    /** Settings → Hide the Speak button: no mic in the bottom bar, the thumb dock or the night
     *  screen, so it can't be tapped by mistake. The widget, the watch and quick capture still listen. */
    private val _hideSpeak = MutableStateFlow(prefs.getBoolean("hide_speak_button", false))
    val hideSpeak: StateFlow<Boolean> = _hideSpeak.asStateFlow()

    private val _thumbZone = MutableStateFlow(prefs.getBoolean("thumb_zone", false))
    val thumbZone: StateFlow<Boolean> = _thumbZone.asStateFlow()

    private val _useFluidOz = MutableStateFlow(prefs.getBoolean("use_fl_oz", false))
    val useFluidOz: StateFlow<Boolean> = _useFluidOz.asStateFlow()

    private val _quickCapture = MutableStateFlow(prefs.getBoolean("quick_capture", false))
    val quickCapture: StateFlow<Boolean> = _quickCapture.asStateFlow()

    private val _speechLocale = MutableStateFlow(prefs.getString("speech_locale", "auto") ?: "auto")
    val speechLocale: StateFlow<String> = _speechLocale.asStateFlow()

    private val _layaEndpoint = MutableStateFlow(prefs.getString("laya_endpoint", "") ?: "")
    val layaEndpoint: StateFlow<String> = _layaEndpoint.asStateFlow()

    private val _timelineDensity = MutableStateFlow(
        TimelineDensity.entries.firstOrNull { it.name == prefs.getString("timeline_density", "CARDS") }
            ?: TimelineDensity.CARDS
    )
    val timelineDensity: StateFlow<TimelineDensity> = _timelineDensity.asStateFlow()

    private val _nowLayout = MutableStateFlow(NowLayout.decode(prefs.getString("now_layout", null)))
    val nowLayout: StateFlow<NowLayout> = _nowLayout.asStateFlow()

    private val _watchPinnedCategories = MutableStateFlow(
        (prefs.getString("watch_pinned", "bath,tummy_time,medicine,temperature") ?: "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    )
    val watchPinnedCategories: StateFlow<List<String>> = _watchPinnedCategories.asStateFlow()

    private val _watchCompassSlots = MutableStateFlow<Map<String, CompassSlot>>(
        CompassSlot.decodeOverrides(prefs.getString("watch_compass", null))
    )
    val watchCompassSlots: StateFlow<Map<String, CompassSlot>> = _watchCompassSlots.asStateFlow()

    private val _partnerActivity = MutableStateFlow<PartnerActivity?>(null)
    val partnerActivity: StateFlow<PartnerActivity?> = _partnerActivity.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _lastLoggedEvent = MutableStateFlow<LogEvent?>(null)
    val lastLoggedEvent: StateFlow<LogEvent?> = _lastLoggedEvent.asStateFlow()

    private val _entitlement = MutableStateFlow<Entitlement?>(null)
    val entitlement: StateFlow<Entitlement?> = _entitlement.asStateFlow()

    private val _accessTokens = MutableStateFlow<List<AccessToken>>(emptyList())
    val accessTokens: StateFlow<List<AccessToken>> = _accessTokens.asStateFlow()

    private val _grants = MutableStateFlow<List<OAuthGrant>>(emptyList())
    val grants: StateFlow<List<OAuthGrant>> = _grants.asStateFlow()

    val mcpUrl: String
        get() = BackendConfig.mcpUrl

    private val _glassesCode = MutableStateFlow<GlassesPairingCode?>(null)
    val glassesCode: StateFlow<GlassesPairingCode?> = _glassesCode.asStateFlow()

    private val _inviteCode = MutableStateFlow<String?>(null)
    val inviteCode: StateFlow<String?> = _inviteCode.asStateFlow()

    private val _caregiverPass = MutableStateFlow<String?>(null)
    val caregiverPass: StateFlow<String?> = _caregiverPass.asStateFlow()

    private val _syncInProgress = MutableStateFlow(false)
    val syncInProgress: StateFlow<Boolean> = _syncInProgress.asStateFlow()

    private val _deletingAccount = MutableStateFlow(false)
    val deletingAccount: StateFlow<Boolean> = _deletingAccount.asStateFlow()

    private val _showWhatsNew = MutableStateFlow(false)
    val showWhatsNew: StateFlow<Boolean> = _showWhatsNew.asStateFlow()

    private var timerJob: Job? = null
    private var settingsSaveJob: Job? = null

    companion object {
        const val CURRENT_VERSION = "1.2.6"
    }

    init {
        supabase = SupabaseClient(
            config = BackendConfig.production,
            initialSession = loadSavedSession()
        )
        supabase.onSessionUpdated = { persistSession(it) }

        val (openedStore, openedService) = CoreBridge.openStoreAndService(appContext, backend = supabase)
        store = openedStore
        service = openedService
        service.setInterpreter(buildInterpreter(_layaEndpoint.value))
        supabase.session?.userId?.let { adoptAccount(it) }

        reminders = ReminderScheduler(appContext)
        voice = VoiceService(appContext) { transcript, audioPath, captureId ->
            handleVoiceTranscript(transcript, audioPath, captureId)
        }
        voice.preferredLocale = _speechLocale.value

        val onboarded = prefs.getBoolean("onboarded", false) || store.events().isNotEmpty()
        _phase.value = if (onboarded) AppPhase.READY else AppPhase.ONBOARDING
        _selectedBabyIds.value = setOf(service.household.babyId)

        val seenVersion = prefs.getString("seen_whats_new", null)
        if (onboarded && seenVersion != CURRENT_VERSION) {
            _showWhatsNew.value = true
        }

        WearBridge.onExternalActionApplied = {
            viewModelScope.launch {
                service.reloadHousehold()
                bumpRevision()
            }
        }

        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                _nowTick.value = Date()
            }
        }

        if (supabase.isAuthenticated) {
            connectPresence()
            syncNow()
        } else {
            refreshAllSurfaces()
        }
    }

    private fun buildInterpreter(endpoint: String): VoiceInterpreter =
        if (endpoint.isNotBlank()) {
            VoiceInterpreter(model = SystemOneHTTPModel(endpoint = endpoint.trim()))
        } else {
            VoiceInterpreter(model = KeywordDecisionModel())
        }

    fun markOnboardingDone() {
        prefs.edit().putBoolean("onboarded", true).putString("seen_whats_new", CURRENT_VERSION).apply()
        _phase.value = AppPhase.READY
        _selectedBabyIds.value = setOf(service.household.babyId)
        refreshAllSurfaces()
    }

    fun dismissWhatsNew() {
        prefs.edit().putString("seen_whats_new", CURRENT_VERSION).apply()
        _showWhatsNew.value = false
    }

    fun openWhatsNew() {
        _showWhatsNew.value = true
    }

    fun selectTab(tab: MainTab) {
        _currentTab.value = tab
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    private fun showToast(message: String, event: LogEvent? = null) {
        _toastMessage.value = message
        _lastLoggedEvent.value = event
    }

    fun toggleNightHud() {
        val current = _nightHudOverride.value ?: false
        _nightHudOverride.value = !current
    }

    fun setNightHud(enabled: Boolean?) {
        _nightHudOverride.value = enabled
    }

    // ---- Simple mode: a few huge buttons, left only with the parent PIN (this phone only) ----
    private val _simpleMode = MutableStateFlow(prefs.getBoolean("simple_mode", false))
    val simpleMode: StateFlow<Boolean> = _simpleMode.asStateFlow()

    fun startSimpleMode(pin: String) {
        prefs.edit().putString("simple_mode_pin", pin).putBoolean("simple_mode", true).apply()
        if (shownBabies.size > 1) selectOnlyBaby(shownBabies.first().id)
        _simpleMode.value = true
    }

    /** Leaves simple mode when [pin] is the one it was started with. */
    fun leaveSimpleMode(pin: String): Boolean {
        if (pin != prefs.getString("simple_mode_pin", null)) return false
        prefs.edit().putBoolean("simple_mode", false).apply()
        _simpleMode.value = false
        return true
    }

    /**
     * Simple mode's one-tap bottle: a finished feed ending now, started the usual bottle length
     * ago, the usual amount. The finish needs details, so Now asks a parent how much went down
     * (and the times can be fixed on the Timeline). The two entries share a group: one Undo.
     */
    fun logEstimatedBottle(babies: List<UUID> = shownBabies.filter { !it.isExpected }.map { it.id }) {
        if (babies.isEmpty()) return
        val now = Date()
        val group = mapOf("group" to FieldValue.Str(UUID.randomUUID().toString()))
        val events = try {
            service.forEach(babies) { s, baby, _ ->
                val p = Provenance(surface = Surface.PHONE, input = InputKind.TAP)
                s.log(type = "feed.bottle.start", fields = group, occurredAt = Date(now.time - usualBottleLength(baby, now)), provenance = p, baby = baby)
                s.log(type = "feed.bottle.finish", fields = group + mapOf("consumed_fraction" to FieldValue.Num(1.0), LogEvent.NEEDS_DETAILS to FieldValue.Bool(true)),
                      occurredAt = now, provenance = p, baby = baby)
            }
        } catch (e: Exception) {
            showToast(e.localizedMessage ?: "Couldn't log that"); return
        }
        val last = events.lastOrNull() ?: return
        voice.hapticConfirm()
        showToast("Bottle logged", last)
        bumpRevision(last)
    }

    /** How long this child's bottles usually take, in ms: the median of the last 10 finished ones in
     *  two weeks (3–60 min), else 15 min; never reaching back before the last feed ended. */
    fun usualBottleLength(baby: UUID, now: Date = Date()): Long {
        val sessions = service.derived(baby = baby).sessions
        val recent = sessions.filter { it.kind == Session.Kind.BOTTLE && !it.abandoned }.mapNotNull { s ->
            val a = s.start ?: return@mapNotNull null
            val b = s.end ?: return@mapNotNull null
            val d = b.time - a.time
            if (b.time > now.time - 14L * 86_400_000 && d in 180_000L..3_600_000L) d else null
        }.takeLast(10).sorted()
        var d = if (recent.isEmpty()) 900_000L else recent[recent.size / 2]
        sessions.filter { it.kind == Session.Kind.BOTTLE || it.kind == Session.Kind.BREAST }
            .mapNotNull { it.end }.filter { !it.after(now) }.maxOrNull()
            ?.let { last -> d = minOf(d, maxOf(60_000L, now.time - last.time - 60_000L)) }
        return d
    }

    fun setHideSpeak(hidden: Boolean) {
        prefs.edit().putBoolean("hide_speak_button", hidden).apply()
        _hideSpeak.value = hidden
    }

    fun setThumbZone(enabled: Boolean) {
        prefs.edit().putBoolean("thumb_zone", enabled).apply()
        _thumbZone.value = enabled
    }

    fun setUseFluidOz(enabled: Boolean) {
        prefs.edit().putBoolean("use_fl_oz", enabled).apply()
        _useFluidOz.value = enabled
    }

    fun setQuickCapture(enabled: Boolean) {
        prefs.edit().putBoolean("quick_capture", enabled).apply()
        _quickCapture.value = enabled
    }

    fun setSpeechLocale(locale: String) {
        prefs.edit().putString("speech_locale", locale).apply()
        _speechLocale.value = locale
        voice.preferredLocale = locale
    }

    fun setLayaEndpoint(url: String) {
        prefs.edit().putString("laya_endpoint", url.trim()).apply()
        _layaEndpoint.value = url.trim()
        service.setInterpreter(buildInterpreter(url.trim()))
    }

    fun setTimelineDensity(density: TimelineDensity) {
        prefs.edit().putString("timeline_density", density.name).apply()
        _timelineDensity.value = density
    }

    fun updateNowLayout(layout: NowLayout) {
        prefs.edit().putString("now_layout", layout.encode()).apply()
        _nowLayout.value = layout
    }

    fun updateWatchPinned(categories: List<String>) {
        prefs.edit().putString("watch_pinned", categories.joinToString(",")).apply()
        _watchPinnedCategories.value = categories
        refreshAllSurfaces()
    }

    fun updateWatchCompassSlot(direction: TiltCompass.Direction, slot: CompassSlot) {
        val updated = _watchCompassSlots.value.toMutableMap()
        updated[direction.rawValue] = slot
        prefs.edit().putString("watch_compass", CompassSlot.encodeOverrides(updated)).apply()
        _watchCompassSlots.value = updated
        refreshAllSurfaces()
    }

    // ---- Child selection ----
    val household: Household
        get() = service.household

    val activeBabies: List<Baby>
        get() = household.active

    val shownBabies: List<Baby>
        get() {
            val active = activeBabies
            val selected = _selectedBabyIds.value
            val filtered = active.filter { it.id in selected }
            return if (filtered.isEmpty()) active.take(1) else filtered
        }

    val primaryBaby: Baby
        // A born child first when both kinds are shown ("Both" with one on the way): the log
        // sheets (growth, solids, pumping) act on this one, and an unborn child has no feeds.
        get() = shownBabies.firstOrNull { !it.isExpected } ?: shownBabies.firstOrNull() ?: household.firstBaby

    fun selectOnlyBaby(babyId: UUID) {
        _selectedBabyIds.value = setOf(babyId)
        bumpRevision()   // screens key what they show on the revision: redraw for this child
    }

    fun selectAllBabies() {
        _selectedBabyIds.value = activeBabies.map { it.id }.toSet()
        bumpRevision()
    }

    fun toggleBabySelection(babyId: UUID) {
        val current = _selectedBabyIds.value.toMutableSet()
        if (current.contains(babyId) && current.size > 1) {
            current.remove(babyId)
        } else {
            current.add(babyId)
        }
        _selectedBabyIds.value = current
        bumpRevision()
    }

    // ---- Derived state helpers ----
    fun derived(babyId: UUID? = primaryBaby.id): DerivedLog =
        service.derived(baby = babyId)

    fun status(babyId: UUID = primaryBaby.id, now: Date = _nowTick.value): StatusSnapshot =
        service.status(baby = babyId, now = now)

    fun statusLine(babyId: UUID = primaryBaby.id, now: Date = _nowTick.value): String {
        val baby = household.baby(babyId)
        return status(babyId, now).line(now = now, expecting = baby?.isExpected == true)
    }

    fun formatVolume(ml: Double): String {
        return if (_useFluidOz.value) {
            val oz = ml / 29.5735
            String.format(Locale.US, "%.1f oz", oz)
        } else {
            "${ml.roundToInt()} ml"
        }
    }

    private fun bumpRevision(lastEvent: LogEvent? = null) {
        _revision.value += 1L
        refreshAllSurfaces(lastEvent)
        if (lastEvent != null && supabase.isAuthenticated) {
            viewModelScope.launch {
                try {
                    val nowSec = System.currentTimeMillis() / 1000.0
                    presence?.send(
                        event = "activity",
                        payload = kotlinx.serialization.json.buildJsonObject {
                            put("caregiver", kotlinx.serialization.json.JsonPrimitive(service.me.toString()))
                            put("kind", kotlinx.serialization.json.JsonPrimitive(lastEvent.type))
                            put("at", kotlinx.serialization.json.JsonPrimitive(nowSec))
                            put("until", kotlinx.serialization.json.JsonPrimitive(nowSec + 15.0))
                            put(
                                "babies",
                                kotlinx.serialization.json.JsonArray(
                                    listOf(kotlinx.serialization.json.JsonPrimitive(lastEvent.babyId.toString()))
                                )
                            )
                        }
                    )
                } catch (_: Exception) {
                }
                syncNow()
            }
        }
    }

    private fun refreshAllSurfaces(lastEvent: LogEvent? = null) {
        val selectedBabyId = primaryBaby.id
        val pinned = _watchPinnedCategories.value
        val compass = _watchCompassSlots.value
        viewModelScope.launch(Dispatchers.IO) {
            try {
                reminders.syncNotifications(service)
                Widgets.refreshAll(appContext)
                WearBridge.pushContext(
                    context = appContext,
                    service = service,
                    selectedBabyId = selectedBabyId,
                    pinnedCategories = pinned,
                    compassSlots = compass,
                    lastEvent = lastEvent
                )
            } catch (_: Exception) {
            }
        }
    }

    // ---- Quick Logging Actions ----
    fun quickBottle(ml: Double? = null, babyId: UUID = primaryBaby.id) {
        val e = service.quickBottle(ml = ml, baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast("Logged ${service.describe(e)}", e)
        bumpRevision(e)
    }

    fun toggleFeed(babyId: UUID = primaryBaby.id) {
        val e = service.toggleFeed(baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast(service.describe(e), e)
        bumpRevision(e)
    }

    fun finishBottle(fraction: Double? = null, consumedMl: Double? = null, contents: String? = null, babyId: UUID = primaryBaby.id) {
        val e = service.finishBottle(
            consumedFraction = fraction,
            consumedMl = consumedMl,
            contents = contents,
            baby = babyId,
            surface = Surface.PHONE
        )
        voice.hapticConfirm()
        showToast("Finished bottle · ${service.describe(e)}", e)
        bumpRevision(e)
    }

    fun startNursing(side: String, babyId: UUID = primaryBaby.id) {
        val e = service.startNursing(side = side, baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast("Started nursing ($side)", e)
        bumpRevision(e)
    }

    fun switchNursingSide(babyId: UUID = primaryBaby.id) {
        val e = service.switchNursingSide(baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast(service.describe(e), e)
        bumpRevision(e)
    }

    fun finishNursing(babyId: UUID = primaryBaby.id) {
        val e = service.finishNursing(baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast("Finished nursing", e)
        bumpRevision(e)
    }

    fun logSolids(foods: List<String>, reaction: String? = null, amount: String? = null, note: String? = null, babyId: UUID = primaryBaby.id) {
        val e = service.logSolids(
            foods = foods,
            reaction = reaction,
            amount = amount,
            note = note,
            baby = babyId,
            surface = Surface.PHONE
        )
        voice.hapticConfirm()
        showToast("Logged solids: ${foods.joinToString(", ")}", e)
        bumpRevision(e)
    }

    fun logDiaper(
        kind: String,
        stoolColor: String? = null,
        rash: Boolean = false,
        blowout: Boolean = false,
        note: String? = null,
        needsDetails: Boolean = false,
        babyId: UUID = primaryBaby.id
    ) {
        val e = service.logDiaper(
            kind = kind,
            stoolColor = stoolColor,
            rash = rash,
            blowout = blowout,
            note = note,
            baby = babyId,
            surface = Surface.PHONE,
            needsDetails = needsDetails
        )
        voice.hapticConfirm()
        showToast("Logged $kind diaper", e)
        bumpRevision(e)
    }

    /**
     * One entry per child, grouped when there are several (Now's buttons act on every child being
     * logged for, as on iPhone). [at] backdates it ("10 min ago" on a long press).
     */
    fun logEach(type: String, babies: List<UUID>, fields: Map<String, FieldValue> = emptyMap(), at: Date = Date()) {
        if (babies.isEmpty()) return
        val events = try {
            service.forEach(babies) { s, baby, group ->
                s.log(type = type, fields = fields + group, occurredAt = at,
                      provenance = Provenance(surface = Surface.PHONE, input = InputKind.TAP), baby = baby)
            }
        } catch (e: Exception) {
            showToast(e.localizedMessage ?: "Couldn't log that"); return
        }
        val last = events.lastOrNull() ?: return
        voice.hapticConfirm()
        showToast(service.describe(last) + if (babies.size > 1) " · ${Household.names(babies.mapNotNull { household.baby(it) })}" else "", last)
        bumpRevision(last)
    }

    /** Start nursing for each child, each on the side that's next for them. */
    /** `side` null: each child on their own next side. */
    fun startNursingEach(babies: List<UUID>, at: Date = Date(), side: String? = null) {
        if (babies.isEmpty()) return
        val events = service.forEach(babies) { s, baby, group ->
            val side = side ?: s.status(baby = baby, now = at).nextSide ?: "left"
            s.log(type = "feed.breast.start", fields = mapOf("side" to FieldValue.Str(side)) + group, occurredAt = at,
                  provenance = Provenance(surface = Surface.PHONE, input = InputKind.TAP), baby = baby)
        }
        val last = events.lastOrNull() ?: return
        voice.hapticConfirm()
        showToast(service.describe(last), last)
        bumpRevision(last)
    }

    fun switchSideEach(babies: List<UUID>) {
        val events = service.forEach(babies) { s, baby, group -> s.switchSide(baby = baby, surface = Surface.PHONE, fields = group) }
        val last = events.lastOrNull() ?: return
        voice.hapticConfirm()
        showToast(service.describe(last), last)
        bumpRevision(last)
    }

    /** Whoever this phone signed in as: "I've got it" puts them on duty. */
    val me: UUID get() = service.me

    fun toggleSleep(babyId: UUID = primaryBaby.id) {
        val e = service.toggleSleep(baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast(service.describe(e), e)
        bumpRevision(e)
    }

    fun logPump(
        leftMl: Double? = null,
        rightMl: Double? = null,
        totalMl: Double? = null,
        durationMinutes: Double? = null,
        storage: String? = null,
        babyId: UUID = primaryBaby.id
    ) {
        val e = service.logPump(
            leftMl = leftMl,
            rightMl = rightMl,
            totalMl = totalMl,
            durationMinutes = durationMinutes,
            storage = storage,
            baby = babyId,
            surface = Surface.PHONE
        )
        voice.hapticConfirm()
        showToast("Logged pumping · ${service.describe(e)}", e)
        bumpRevision(e)
    }

    fun logGrowth(weightKg: Double? = null, lengthCm: Double? = null, headCm: Double? = null, note: String? = null, babyId: UUID = primaryBaby.id) {
        val e = service.logGrowth(
            weightKg = weightKg,
            lengthCm = lengthCm,
            headCm = headCm,
            note = note,
            baby = babyId,
            surface = Surface.PHONE
        )
        voice.hapticConfirm()
        showToast("Logged growth measurement", e)
        bumpRevision(e)
    }

    fun logCare(
        category: String,
        fields: Map<String, FieldValue> = emptyMap(),
        babyId: UUID = primaryBaby.id,
        at: Date = Date()
    ) {
        val e = service.logCare(
            category = category,
            fields = fields,
            baby = babyId,
            surface = Surface.PHONE,
            at = at
        )
        voice.hapticConfirm()
        showToast("Logged ${service.describe(e)}", e)
        bumpRevision(e)
    }

    fun startTimedActivity(category: String, babyId: UUID = primaryBaby.id) {
        val e = service.startTimedActivity(category = category, baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast("Started ${category.replace('_', ' ')}", e)
        bumpRevision(e)
    }

    fun stopTimedActivity(category: String, note: String? = null, babyId: UUID = primaryBaby.id) {
        val e = service.stopTimedActivity(category = category, note = note, baby = babyId, surface = Surface.PHONE)
        if (e != null) {
            voice.hapticConfirm()
            showToast("Finished ${service.describe(e)}", e)
            bumpRevision(e)
        }
    }

    fun logMovement(strength: String? = null, note: String? = null, babyId: UUID = primaryBaby.id) {
        val e = service.logMovement(strength = strength, note = note, baby = babyId, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast("Logged fetal movement", e)
        bumpRevision(e)
    }

    fun logKickSession(kicks: Int, durationMinutes: Int, startedAt: Date? = null, babyId: UUID = primaryBaby.id) {
        val e = service.logKickSession(
            kicks = kicks,
            durationMinutes = durationMinutes,
            startedAt = startedAt,
            baby = babyId,
            surface = Surface.PHONE
        )
        voice.hapticConfirm()
        showToast("Logged $kicks kicks in ${durationMinutes}m", e)
        bumpRevision(e)
    }

    fun toggleDuty(caregiverId: UUID?) {
        val e = service.setOnDuty(caregiver = caregiverId, surface = Surface.PHONE)
        voice.hapticConfirm()
        val name = household.caregiverName(caregiverId)
        showToast("On duty: $name", e)
        bumpRevision(e)
    }

    fun saveShiftNote(text: String) {
        val e = service.setShiftNote(text = text, surface = Surface.PHONE)
        voice.hapticConfirm()
        showToast(if (text.isBlank()) "Cleared shift note" else "Updated shift note", e)
        bumpRevision(e)
    }

    fun undoEvent(eventId: UUID) {
        store.events().firstOrNull { it.id == eventId }?.let {
            if (!mayChange(it)) { showToast("Only whoever logged this, or someone allowed to change others' entries, can undo it"); return }
        }
        val e = service.undo(id = eventId, surface = Surface.PHONE)
        voice.hapticTick()
        showToast("Undid entry", e)
        bumpRevision(e)
    }

    fun undoGroup(eventId: UUID) {
        val undone = service.undoGroup(id = eventId, surface = Surface.PHONE)
        if (undone.isNotEmpty()) {
            voice.hapticTick()
            showToast("Undid ${undone.size} entries")
            bumpRevision()
        }
    }

    /** Saves a nursing feed's edited sides: its start and switches (LogService.reviseNursing). */
    fun reviseNursing(steps: List<NursingStep>, switches: List<UUID>, baby: UUID, extra: Map<UUID, Map<String, FieldValue>> = emptyMap(), finish: NursingStep? = null) {
        val out = service.reviseNursing(steps, switches, baby, extra, finish, Surface.PHONE)
        if (out.isEmpty()) return
        voice.hapticConfirm()
        showToast("Updated feed")
        bumpRevision(out.last())
    }

    fun editEvent(
        original: LogEvent,
        newType: String = original.type,
        newOccurredAt: Date = original.occurredAt,
        newFields: Map<String, FieldValue> = original.fields,
        newBabyId: UUID = original.babyId
    ) {
        val e = if (newType != original.type) {
            service.log(
                type = newType,
                fields = newFields,
                occurredAt = newOccurredAt,
                provenance = Provenance(surface = Surface.PHONE, input = InputKind.TAP),
                supersedes = original.id,
                sessionId = original.sessionId,
                baby = newBabyId
            )
        } else {
            service.edit(
                id = original.id,
                fields = newFields,
                occurredAt = newOccurredAt,
                baby = newBabyId,
                surface = Surface.PHONE
            )
        }
        voice.hapticConfirm()
        showToast("Saved changes", e)
        bumpRevision(e)
    }

    fun fillEventDetails(original: LogEvent, updatedType: String = original.type, extraFields: Map<String, FieldValue>) {
        val merged = original.fields.toMutableMap()
        merged.remove(LogEvent.NEEDS_DETAILS)
        merged.putAll(extraFields)
        editEvent(
            original = original,
            newType = updatedType,
            newOccurredAt = original.occurredAt,
            newFields = merged,
            newBabyId = original.babyId
        )
    }

    fun resolveDuplicate(flagOriginal: UUID, flagDuplicate: UUID, merge: Boolean) {
        service.resolveDuplicate(
            original = flagOriginal,
            duplicate = flagDuplicate,
            merge = merge,
            surface = Surface.PHONE
        )
        showToast(if (merge) "Merged duplicate" else "Kept both entries")
        bumpRevision()
    }

    fun resolveCaptureCandidate(captureId: UUID, index: Int) {
        val events = service.resolveCapture(id = captureId, candidate = index)
        if (events.isNotEmpty()) {
            voice.hapticConfirm()
            showToast("Confirmed: ${service.describe(events.first())}", events.first())
            bumpRevision(events.first())
        }
    }

    fun dismissCapture(captureId: UUID) {
        service.dismissCapture(captureId)
        bumpRevision()
    }

    fun openReviewSheet() {
        _reviewSheetOpen.value = true
    }

    fun closeReviewSheet() {
        _reviewSheetOpen.value = false
    }

    // ---- Voice Capture ----
    fun startVoiceCapture() {
        _listeningSheetOpen.value = true
        voice.startListening()
    }

    fun closeListeningSheet() {
        voice.cancelListening()
        _listeningSheetOpen.value = false
    }

    private fun handleVoiceTranscript(transcript: String, audioPath: String?, captureId: UUID) {
        _listeningSheetOpen.value = false
        viewModelScope.launch {
            val targetBabies = shownBabies.map { it.id }
            val result = service.processVoice(
                transcript = transcript,
                spoken = transcript,
                surface = Surface.PHONE,
                captureId = captureId,
                babies = targetBabies,
                quickCapture = _quickCapture.value
            )
            if (audioPath != null) {
                val updatedCap = result.capture.copy(audioPath = audioPath)
                store.saveCapture(updatedCap, synced = false)
            }
            if (result.events.isNotEmpty()) {
                val summary = result.events.joinToString(", ") { service.describe(it) }
                showToast("Logged: $summary", result.events.first())
                bumpRevision(result.events.first())
            } else {
                showToast("Voice note saved for review")
                _reviewSheetOpen.value = true
                bumpRevision()
            }
        }
    }

    // ---- Photos ----
    fun attachPhotoFromUri(entryId: UUID, uri: Uri, caption: String? = null) {
        if (!can(Permission.PHOTOS)) { showToast("The household's owner hasn't allowed you to add photos"); return }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val targetEvent = store.events().firstOrNull { it.id == entryId } ?: return@launch
                val photosDir = File(appContext.filesDir, "entry-photos").apply { mkdirs() }
                val photoId = UUID.randomUUID()
                val fileName = "${photoId.uuidString()}.jpg"
                val destFile = File(photosDir, fileName)

                var takenAt = Date()
                var orientation = ExifInterface.ORIENTATION_NORMAL
                appContext.contentResolver.openInputStream(uri)?.use { exifStream ->
                    try {
                        val exif = ExifInterface(exifStream)
                        orientation = exif.getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                        )
                        val dt = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                            ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                        if (!dt.isNullOrBlank()) {
                            val fmt = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
                            fmt.parse(dt)?.let { takenAt = it }
                        }
                    } catch (_: Exception) {
                    }
                }

                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                // A bounds-only decode always returns null: only a missing stream means the picture can't be read.
                appContext.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, boundsOpts)
                    Unit
                } ?: return@launch
                val rawW = boundsOpts.outWidth
                val rawH = boundsOpts.outHeight
                if (rawW <= 0 || rawH <= 0) return@launch

                // halve while the result still stays at least PHOTO_MAX_PX, then scale the rest exactly
                var sampleSize = 1
                while (max(rawW, rawH) / (sampleSize * 2) >= PHOTO_MAX_PX) {
                    sampleSize *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                val decoded = appContext.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, decodeOpts)
                } ?: return@launch

                val matrix = Matrix()
                when (orientation) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
                    ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
                    ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
                    ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
                    ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
                    ExifInterface.ORIENTATION_TRANSPOSE -> {
                        matrix.postRotate(90f)
                        matrix.postScale(-1f, 1f)
                    }
                    ExifInterface.ORIENTATION_TRANSVERSE -> {
                        matrix.postRotate(270f)
                        matrix.postScale(-1f, 1f)
                    }
                }
                val oriented = if (!matrix.isIdentity) {
                    val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                    if (rotated !== decoded) decoded.recycle()
                    rotated
                } else {
                    decoded
                }
                val maxEdge = max(oriented.width, oriented.height)
                val scaled = if (maxEdge > PHOTO_MAX_PX) {
                    val ratio = PHOTO_MAX_PX.toFloat() / maxEdge.toFloat()
                    val resized = Bitmap.createScaledBitmap(
                        oriented,
                        (oriented.width * ratio).roundToInt().coerceAtLeast(1),
                        (oriented.height * ratio).roundToInt().coerceAtLeast(1),
                        true
                    )
                    if (resized !== oriented) oriented.recycle()
                    resized
                } else {
                    oriented
                }

                val finalWidth = scaled.width
                val finalHeight = scaled.height
                val out = ByteArrayOutputStream()
                try {
                    scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
                } finally {
                    scaled.recycle()
                }
                val jpegBytes = out.toByteArray()
                val tmpDest = File(photosDir, "$fileName.tmp")
                try {
                    FileOutputStream(tmpDest).use { it.write(jpegBytes) }
                    if (!tmpDest.renameTo(destFile)) {
                        FileOutputStream(destFile).use { it.write(jpegBytes) }
                        tmpDest.delete()
                    }
                } catch (ioe: Exception) {
                    tmpDest.delete()
                    throw ioe
                }

                val e = service.attachPhoto(
                    id = photoId,
                    to = targetEvent,
                    width = finalWidth,
                    height = finalHeight,
                    takenAt = takenAt,
                    surface = Surface.PHONE
                )

                if (supabase.isAuthenticated) {
                    try {
                        val storageKey = "${household.id.toString().lowercase(Locale.US)}/${EntryPhoto.path(photoId)}"
                        supabase.uploadPhoto(storageKey, jpegBytes)
                    } catch (_: Exception) {
                    }
                }

                withContext(Dispatchers.Main) {
                    showToast("Photo attached", e)
                    bumpRevision(e)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    showToast("Could not attach photo: ${e.localizedMessage ?: "error"}")
                }
            }
        }
    }

    fun localPhotoFile(photo: EntryPhoto): File {
        val photosDir = File(appContext.filesDir, "entry-photos").apply { mkdirs() }
        return File(photosDir, "${photo.id.uuidString()}.jpg")
    }

    fun deletePhoto(photoEventId: UUID) {
        store.events().firstOrNull { it.id == photoEventId }?.let {
            if (!mayChange(it)) { showToast("Only whoever added this photo can remove it"); return }
        }
        val e = service.undo(id = photoEventId, surface = Surface.PHONE)
        showToast("Removed photo", e)
        bumpRevision(e)
    }

    // ---- Household & Children ----
    fun saveHousehold(updated: Household) {
        service.persistHousehold(updated)
        bumpRevision()
        if (supabase.isAuthenticated) {
            prefs.edit().putBoolean("settings_pending", true).apply()
            settingsSaveJob?.cancel()
            settingsSaveJob = viewModelScope.launch {
                delay(300L)
                val latest = household
                try {
                    supabase.saveSettings(latest)
                    if (household == latest) {
                        prefs.edit().putBoolean("settings_pending", false).apply()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun saveBaby(baby: Baby) {
        val current = household
        val existingIdx = current.babies.indexOfFirst { it.id == baby.id }
        val newBabies = if (existingIdx >= 0) {
            current.babies.toMutableList().apply { set(existingIdx, baby) }
        } else {
            current.babies + baby.copy(position = current.babies.size)
        }
        val next = current.copy(babies = newBabies).apply { trackMovementsIfExpecting() }
        saveHousehold(next)
        if (_selectedBabyIds.value.isEmpty()) {
            _selectedBabyIds.value = setOf(baby.id)
        }
    }

    fun deleteBaby(babyId: UUID) {
        val current = household
        if (!current.canDeleteBaby(babyId)) {
            showToast("At least one active child must remain in the household")
            return
        }
        val fallback = current.active.firstOrNull { it.id != babyId }?.id ?: return
        val deletedName = current.baby(babyId)?.name ?: "Child"
        viewModelScope.launch {
            val photoEvents = withContext(Dispatchers.IO) {
                store.events().filter { it.babyId == babyId && it.type == SystemType.PHOTO }
            }
            val householdPrefix = current.id.toString().lowercase(Locale.US)
            val storageKeys = photoEvents.mapNotNull { ev ->
                ev.string("path")?.let { "$householdPrefix/$it" }
            }
            if (supabase.isAuthenticated) {
                try {
                    supabase.deleteBaby(babyId)
                } catch (e: Exception) {
                    showToast("Could not delete $deletedName: ${e.localizedMessage ?: "try again"}")
                    return@launch
                }
                withContext(Dispatchers.IO) {
                    for (key in storageKeys) {
                        runCatching { supabase.deletePhoto(key) }
                    }
                }
            }
            withContext(Dispatchers.IO) {
                purgeLocalBabyData(babyId, fallback, photoEvents.map { it.id })
            }
            val next = household.copy(babies = household.babies.filter { it.id != babyId })
            service.persistHousehold(next)
            val keptSelected = _selectedBabyIds.value.filter { it != babyId }.toSet()
            _selectedBabyIds.value = keptSelected.ifEmpty { setOf(next.babyId) }
            bumpRevision()
            showToast("Deleted $deletedName")
        }
    }

    private fun purgeLocalBabyData(babyId: UUID, fallback: UUID?, photoIds: List<UUID>? = null) {
        val ids = photoIds ?: store.events().filter { it.babyId == babyId && it.type == SystemType.PHOTO }.map { it.id }
        val photosDir = File(appContext.filesDir, "entry-photos")
        for (pid in ids) {
            runCatching { File(photosDir, "${pid.uuidString()}.jpg").delete() }
        }
        store.deleteBaby(babyId, reassignHouseholdEventsTo = fallback)
    }

    // ---- Auth, Sync, Caregiver Pass, Glasses, MCP ----
    private fun loadSavedSession(): AuthSession? {
        val raw = prefs.getString("supabase_session", null) ?: return null
        return try {
            LogCoding.json.decodeFromString(AuthSession.serializer(), raw)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Signed in, this phone logs as the account (as the iPhone and web do), so everyone sees who logged
     * what and the server's per-person rules (roles, "change others' entries") recognise it.
     */
    private fun adoptAccount(userId: UUID) {
        if (service.me == userId) return
        service.me = userId
        store.setValue(userId.uuidString(), "me")
    }

    private fun persistSession(session: AuthSession?) {
        session?.userId?.let { adoptAccount(it) }
        if (session == null) {
            prefs.edit().remove("supabase_session").apply()
        } else {
            val raw = LogCoding.json.encodeToString(AuthSession.serializer(), session)
            prefs.edit().putString("supabase_session", raw).apply()
        }
    }

    fun signInWithEmail(email: String, password: String, isSignUp: Boolean, displayName: String) {
        viewModelScope.launch {
            try {
                if (isSignUp) {
                    supabase.signUp(email.trim(), password)
                } else {
                    supabase.signIn(email.trim(), password)
                }
                persistSession(supabase.session)
                onAuthenticated(displayName.ifBlank { email.substringBefore("@") })
            } catch (e: Exception) {
                showToast("Sign-in failed: ${e.localizedMessage ?: "check credentials"}")
            }
        }
    }

    /**
     * "Sign in with email": only for accounts Wee Hours hands out (the store reviewers' demo
     * account), checked by the Worker's `/api/review-sign-in`. No sign-up, no reset. Returns an
     * error to show, or null when signed in.
     */
    suspend fun signInWithEmailAccount(email: String, password: String): String? = try {
        supabase.reviewSignIn(email.trim(), password)
        persistSession(supabase.session)
        onAuthenticated("Parent")
        null
    } catch (e: BackendError.Http) {
        when (e.code) {
            401 -> "Wrong email or password."
            429 -> "Too many attempts. Wait ten minutes and try again."
            else -> "Couldn't sign in (error ${e.code}). Try again."
        }
    } catch (e: Exception) {
        e.localizedMessage ?: "Couldn't sign in. Check your connection and try again."
    }

    /**
     * Settings → Delete account (as on iPhone): signed in, the household's files and rows, then the
     * user's remaining Wee Hours rows through the Worker (`POST /api/account/delete`), which also
     * revokes connected assistants; the shared HEJI login stays for other HEJI apps. Then (and
     * without an account, alone) this phone's log is erased and the app starts over.
     */
    fun deleteAccount() {
        if (_deletingAccount.value) return
        viewModelScope.launch {
            _deletingAccount.value = true
            try {
                if (supabase.isAuthenticated) {
                    supabase.deleteHouseholdData()
                    supabase.deleteAccount()
                }
                presence?.dispose()
                presence = null
                val signedIn = supabase.isAuthenticated
                supabase.signOut()
                persistSession(null)
                withContext(Dispatchers.IO) {
                    store.deleteAll()
                    store.setValue(service.me.uuidString(), "me")
                }
                service.setHousehold(Household())
                prefs.edit().remove("onboarded").apply()
                _selectedBabyIds.value = setOf(service.household.babyId)
                _currentTab.value = MainTab.NOW
                _phase.value = AppPhase.ONBOARDING
                bumpRevision()
                refreshAllSurfaces()
                showToast(if (signedIn) "Your account and household data were deleted" else "This phone's log was erased")
            } catch (e: Exception) {
                showToast("Couldn't delete your account: ${e.localizedMessage ?: "try again"}")
            } finally {
                _deletingAccount.value = false
            }
        }
    }

    fun beginGoogleOAuth(): Uri {
        val (url, verifier) = supabase.oauthStart(provider = "google", redirect = "weehours://login-callback")  // must be in the shared Supabase project's redirect allow list, or sign-in lands on its site_url (Waypack)
        prefs.edit().putString("pkce_verifier", verifier).apply()
        return Uri.parse(url)
    }

    fun handleDeepLink(uri: Uri) {
        when (uri.host) {
            "listen", "voice" -> {
                _currentTab.value = MainTab.NOW
                startVoiceCapture()
            }
            "now" -> {
                _currentTab.value = MainTab.NOW
            }
            "login-callback", "auth" -> {
                val oauthError = uri.getQueryParameter("error_description")
                    ?: uri.getQueryParameter("error")
                if (!oauthError.isNullOrBlank()) {
                    prefs.edit().remove("pkce_verifier").apply()
                    showToast("OAuth failed: $oauthError")
                    return
                }
                val code = uri.getQueryParameter("code")
                val verifier = prefs.getString("pkce_verifier", null)
                prefs.edit().remove("pkce_verifier").apply()
                if (!code.isNullOrBlank() && !verifier.isNullOrBlank()) {
                    viewModelScope.launch {
                        try {
                            supabase.exchangeCode(code, verifier)
                            persistSession(supabase.session)
                            onAuthenticated("Caregiver")
                        } catch (e: Exception) {
                            showToast("OAuth failed: ${e.localizedMessage}")
                        }
                    }
                }
            }
            "pass" -> {
                val token = uri.getQueryParameter("token") ?: uri.lastPathSegment
                if (!token.isNullOrBlank()) {
                    redeemCaregiverPass(token, "Caregiver")
                }
            }
        }
    }

    private suspend fun onAuthenticated(caregiverName: String) {
        try {
            val existing = supabase.myHousehold()
            if (existing != null) {
                store.rehome(
                    household = existing.id,
                    baby = { existing.babyId },
                    caregiver = service.me to (supabase.currentUserId ?: service.me)
                )
                service.persistHousehold(existing)
            } else {
                supabase.createHousehold(h = service.household, displayName = caregiverName)
            }
            connectPresence()
            syncNow()
            markOnboardingDone()
            showToast("Signed in & synced household")
        } catch (e: Exception) {
            showToast("Signed in locally (${e.localizedMessage ?: "offline"})")
        }
    }

    fun signOut() {
        presence?.dispose()
        presence = null
        supabase.signOut()
        persistSession(null)
        showToast("Signed out")
        bumpRevision()
    }

    fun joinByInviteCode(code: String, caregiverName: String) {
        viewModelScope.launch {
            try {
                supabase.joinHousehold(code = code.trim(), displayName = caregiverName.ifBlank { "Partner" })
                val joined = supabase.myHousehold()
                if (joined != null) {
                    service.persistHousehold(joined)
                    _selectedBabyIds.value = setOf(joined.babyId)
                }
                syncNow()
                markOnboardingDone()
                showToast("Joined household!")
            } catch (e: Exception) {
                showToast("Could not join household: ${e.localizedMessage}")
            }
        }
    }

    // ---- Roles, permissions, avatars (weehours.members: owner / parent / caregiver) ----

    /** What this phone's person may do beyond logging (always true without an account). */
    fun can(p: Permission): Boolean = household.can(p, me)

    val myAccess: String? get() = household.member(me)?.access

    /** Whether this phone's person may undo or `edit` an entry, as the server allows. */
    fun mayChange(e: LogEvent, edit: Boolean = false): Boolean =
        can(Permission.EDIT_OTHERS) || (e.supersedes == null && e.loggedBy == me) || household.mayChange(e, store.events(), me, edit)

    private fun member(done: String? = null, work: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                work()
                supabase.myHousehold()?.let { service.persistHousehold(it) }
                bumpRevision()
                done?.let { showToast(it) }
            } catch (e: Exception) {
                showToast("Couldn't save: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun setMember(user: UUID, access: String, perms: Map<String, Boolean>) = member { supabase.setMember(user, access, perms) }
    fun transferOwnership(user: UUID) = member("Ownership moved") { supabase.transferOwnership(user) }
    fun removeMember(user: UUID) = member("Removed from the household") { supabase.removeMember(user) }
    fun setAvatar(user: UUID, key: String?) = member { supabase.setAvatar(user, key) }

    fun generateInviteCode(role: String = "parent") {
        viewModelScope.launch {
            try {
                val code = supabase.createInvite(role)
                _inviteCode.value = code
            } catch (e: Exception) {
                _inviteCode.value = null
                showToast("Could not create invite code: ${e.localizedMessage ?: "sign in required"}")
            }
        }
    }

    fun generateCaregiverPass() {
        viewModelScope.launch {
            try {
                val code = supabase.createInvite("caregiver")
                _caregiverPass.value = code
            } catch (e: Exception) {
                _caregiverPass.value = null
                showToast("Could not create caregiver pass: ${e.localizedMessage ?: "sign in required"}")
            }
        }
    }

    fun redeemCaregiverPass(token: String, displayName: String) {
        joinByInviteCode(token, displayName)
    }

    fun generateGlassesPairingCode() {
        viewModelScope.launch {
            try {
                val code = supabase.requestGlassesPairingCode()
                if (code != null) {
                    _glassesCode.value = code
                } else {
                    _glassesCode.value = null
                    showToast("Could not generate glasses pairing code")
                }
            } catch (e: Exception) {
                _glassesCode.value = null
                showToast("Could not generate glasses pairing code: ${e.localizedMessage ?: "sign in required"}")
            }
        }
    }

    fun refreshAccessTokens() {
        if (!supabase.isAuthenticated) return
        viewModelScope.launch {
            try {
                _accessTokens.value = supabase.accessTokens()
            } catch (_: Exception) {
            }
        }
    }

    fun refreshGrants() {
        if (!supabase.isAuthenticated) return
        viewModelScope.launch {
            try {
                _grants.value = supabase.grants()
            } catch (_: Exception) {
            }
        }
    }

    fun mintAccessToken(name: String, allowWrite: Boolean = false, onMinted: (String) -> Unit) {
        viewModelScope.launch {
            try {
                val scope = if (allowWrite) "write" else "read"
                val raw = supabase.createAccessToken(name = name.trim().ifBlank { "My assistant" }, scope = scope)
                refreshAccessTokens()
                onMinted(raw)
            } catch (e: Exception) {
                showToast("Could not create access token: ${e.localizedMessage ?: "sign in required"}")
            }
        }
    }

    fun renameAccessToken(id: UUID, name: String) {
        val trimmed = name.trim().take(60)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                supabase.renameAccessToken(id, trimmed)
                refreshAccessTokens()
                showToast("Renamed to $trimmed")
            } catch (e: Exception) {
                showToast("Could not rename token: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun revokeAccessToken(id: UUID) {
        viewModelScope.launch {
            try {
                supabase.revokeAccessToken(id)
                refreshAccessTokens()
            } catch (e: Exception) {
                showToast("Could not revoke token: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun deleteAccessToken(id: UUID) {
        viewModelScope.launch {
            try {
                supabase.deleteAccessToken(id)
                refreshAccessTokens()
            } catch (e: Exception) {
                showToast("Could not delete token: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun renameGrant(id: String, name: String) {
        val trimmed = name.trim().take(60)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            try {
                supabase.renameGrant(id, trimmed)
                refreshGrants()
                showToast("Renamed to $trimmed")
            } catch (e: Exception) {
                showToast("Could not rename agent: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun revokeGrant(id: String) {
        viewModelScope.launch {
            try {
                supabase.revokeGrant(id)
                refreshGrants()
            } catch (e: Exception) {
                showToast("Could not disconnect agent: ${e.localizedMessage ?: "try again"}")
            }
        }
    }

    fun syncNow() {
        if (_syncInProgress.value) return
        viewModelScope.launch {
            _syncInProgress.value = true
            try {
                if (supabase.isAuthenticated) {
                    if (prefs.getBoolean("settings_pending", false)) {
                        val latest = household
                        try {
                            supabase.saveSettings(latest)
                            if (household == latest) {
                                prefs.edit().putBoolean("settings_pending", false).apply()
                            }
                        } catch (_: Exception) {
                        }
                    } else if (settingsSaveJob?.isActive != true) {
                        try {
                            val remote = supabase.myHousehold()
                            if (remote != null && remote != household) {
                                val old = household
                                val remoteIds = remote.babies.map { it.id }.toSet()
                                val fallback = remote.active.firstOrNull()?.id
                                val removed = old.babies.filter { it.id !in remoteIds }
                                if (removed.isNotEmpty()) {
                                    withContext(Dispatchers.IO) {
                                        for (b in removed) purgeLocalBabyData(b.id, fallback)
                                    }
                                    val keptSelected = _selectedBabyIds.value.filter { it in remoteIds }.toSet()
                                    _selectedBabyIds.value = keptSelected.ifEmpty { setOf(remote.babyId) }
                                }
                                service.persistHousehold(remote)
                            }
                        } catch (_: Exception) {
                        }
                    }
                    service.sync()
                    try {
                        _entitlement.value = supabase.fetchEntitlement()
                    } catch (_: Exception) {
                    }
                    val allPhotos = service.derived(baby = null).allPhotos
                    for (p in allPhotos) {
                        val f = localPhotoFile(p)
                        if (!f.exists()) {
                            try {
                                val bytes = supabase.downloadPhoto(p.storageKey)
                                val tmp = File(f.parentFile, "${f.name}.tmp")
                                try {
                                    tmp.writeBytes(bytes)
                                    if (!tmp.renameTo(f)) {
                                        f.writeBytes(bytes)
                                        tmp.delete()
                                    }
                                } catch (e: Exception) {
                                    tmp.delete()
                                    throw e
                                }
                            } catch (_: Exception) {
                            }
                        }
                    }
                }
                bumpRevision()
            } catch (_: Exception) {
            } finally {
                _syncInProgress.value = false
            }
        }
    }

    private fun connectPresence() {
        presence?.dispose()
        val ch = PresenceChannel().apply {
            onActivity = { act ->
                _partnerActivity.value = act
            }
            onChanged = {
                viewModelScope.launch {
                    syncNow()
                }
            }
        }
        ch.connect(
            household = household.id,
            url = supabase.config.url,
            anonKey = supabase.config.anonKey,
            tokenProvider = { supabase.session?.accessToken }
        )
        presence = ch
    }

    // ---- Analytics & Export Helpers ----
    fun shiftSummary(now: Date = _nowTick.value): ShiftSummary? =
        service.derived(baby = primaryBaby.id).shiftSummary(now = now, household = household)

    fun milkStash(now: Date = _nowTick.value): MilkStash =
        service.derived(baby = null).milkStash(household = household, now = now)

    fun solidsSummary(): SolidsSummary =
        service.derived(baby = primaryBaby.id).solidsSummary()

    fun doctorVisitPack(now: Date = _nowTick.value): DoctorVisitPack =
        service.derived(baby = primaryBaby.id).doctorVisitPack(household = household, now = now)

    fun exportCsvFile(): File {
        val log = service.derived(baby = null)
        val csvText = CSVExport.csv(log = log, household = household)
        val outFile = File(appContext.cacheDir, "weehours-export.csv")
        outFile.writeText(csvText)
        return outFile
    }

    override fun onCleared() {
        super.onCleared()
        WearBridge.onExternalActionApplied = null
        timerJob?.cancel()
        presence?.dispose()
        presence = null
        voice.shutdown()
    }
}

/** Longest side of a photo kept and uploaded (iPhone `PhotoFiles.maxPixels`, web `logphotos.ts`); 2048 before 1.2.16. */
private const val PHOTO_MAX_PX = 1280
