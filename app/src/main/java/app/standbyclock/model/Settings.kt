package app.standbyclock.model

import androidx.annotation.StringRes
import app.standbyclock.R
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalTime

enum class StandByMode(@StringRes val title: Int, @StringRes val summary: Int) {
    AutoLandscape(R.string.mode_auto_landscape, R.string.mode_auto_landscape_summary),
    AutoCharging(R.string.mode_auto_charging, R.string.mode_auto_charging_summary),
    OnDemand(R.string.mode_on_demand, R.string.mode_on_demand_summary),
}

enum class StartTrigger(@StringRes val title: Int, @StringRes val summary: Int) {
    ScreenOn(R.string.trigger_screen_on, R.string.trigger_screen_on_summary),
    WakeScreen(R.string.trigger_wake_screen, R.string.trigger_wake_screen_summary),
}

enum class PauseDuration(@StringRes val label: Int) {
    OneHour(R.string.pause_one_hour),
    UntilTomorrow(R.string.pause_until_tomorrow),
    UntilResumed(R.string.pause_until_resumed),
}

enum class PageType(@StringRes val label: Int) {
    Widgets(R.string.page_widgets),
    Photos(R.string.page_photos),
    BigClock(R.string.page_big_clock),
}

enum class WidgetType(@StringRes val label: Int) {
    DigitalClock(R.string.widget_digital_clock),
    AnalogClock(R.string.widget_analog_clock),
    CalendarToday(R.string.widget_calendar_today),
    CalendarMonth(R.string.widget_calendar_month),
    NextEvent(R.string.widget_next_event),
    WeatherNow(R.string.widget_weather_now),
    WeatherForecast(R.string.widget_weather_forecast),
    Battery(R.string.widget_battery),
    Alarms(R.string.widget_next_alarm),
    NowPlaying(R.string.widget_now_playing),
    WorldClock(R.string.widget_world_clock),
    Date(R.string.widget_date),
}

enum class ClockStyle(@StringRes val label: Int) {
    Bold(R.string.style_bold),
    Stacked(R.string.style_stacked),
    Outline(R.string.style_outline),
    Analog(R.string.style_analog),
}

enum class AccentChoice(@StringRes val label: Int, val argb: Long?) {
    System(R.string.accent_system, null),
    Amber(R.string.accent_amber, 0xFFFFB547),
    White(R.string.accent_white, 0xFFF5F5F5),
    Blue(R.string.accent_blue, 0xFF5AA9FF),
    Green(R.string.accent_green, 0xFF7BE0A6),
    Coral(R.string.accent_coral, 0xFFFF7A6B),
}

enum class NightMode(@StringRes val title: Int, @StringRes val summary: Int?) {
    Off(R.string.night_off, null),
    Automatic(R.string.night_automatic, R.string.night_automatic_summary),
    Schedule(R.string.night_schedule, null),
}

/**
 * Font for the big clock digits. These are fonts already on the phone (Pixel ships Google Sans);
 * a missing one quietly falls back to the default.
 */
enum class ClockFont(@StringRes val label: Int, val deviceFamily: String?) {
    Default(R.string.font_default, null),
    GoogleSans(R.string.font_google_sans, "google-sans"),
    Condensed(R.string.font_condensed, "sans-serif-condensed"),
    Light(R.string.font_light, "sans-serif-light"),
    Serif(R.string.font_serif, "serif"),
    Mono(R.string.font_mono, "monospace"),
}

/** What a double-tap on the StandBy screen does. */
enum class DoubleTapAction(@StringRes val label: Int) {
    None(R.string.double_tap_none),
    ToggleNight(R.string.double_tap_toggle_night),
    BlankScreen(R.string.double_tap_blank),
}

/** Unit symbols are the same in every language. */
enum class TempUnit(val label: String) { Celsius("°C"), Fahrenheit("°F") }

@Serializable
data class PageSetting(val type: PageType, val enabled: Boolean = true)

@Serializable
data class WidgetStack(val widgets: List<WidgetType>, val smartRotate: Boolean)

enum class StackSide(@StringRes val title: Int) { Left(R.string.stack_left), Right(R.string.stack_right) }

object LocalTimeSerializer : KSerializer<LocalTime> {
    override val descriptor = PrimitiveSerialDescriptor("LocalTime", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalTime) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalTime = LocalTime.parse(decoder.decodeString())
}

/** Where the Photos page gets its pictures. */
enum class PhotoSourceType(@StringRes val label: Int) {
    Device(R.string.photos_source_device),
    Immich(R.string.photos_source_immich),
}

/** Photo album choices that aren't folder names. The values are saved keys, not display text. */
object Albums {
    const val FAVOURITES = "Favourites"
    const val ALL = "All photos"

    /** Display name for the built-in choices; null for a real folder name (shown as is). */
    @StringRes
    fun label(album: String): Int? = when (album) {
        FAVOURITES -> R.string.album_favourites
        ALL -> R.string.album_all
        else -> null
    }
}

/** Everything the user can adjust. Saved to disk as JSON by [app.standbyclock.data.SettingsStore]. */
@Serializable
data class AppSettings(
    // Behaviour
    val mode: StandByMode = StandByMode.AutoLandscape,
    val trigger: StartTrigger = StartTrigger.ScreenOn,
    val holdSeconds: Int = 2,
    val pauseDuration: PauseDuration = PauseDuration.UntilResumed,
    /** null = never sleep on battery */
    val batterySleepMinutes: Int? = 30,
    val showNotification: Boolean = true,
    /** Packages that stop auto-start while they're on screen (e.g. video apps used sideways). */
    val excludedApps: Set<String> = emptySet(),
    /** Epoch millis until which auto-start is paused; 0 = not paused, Long.MAX_VALUE = until resumed. */
    val pausedUntil: Long = 0L,

    // Pages and stacks
    val pages: List<PageSetting> = PageType.entries.map { PageSetting(it) },
    val leftStack: WidgetStack = WidgetStack(
        listOf(WidgetType.DigitalClock, WidgetType.AnalogClock, WidgetType.Battery),
        smartRotate = true,
    ),
    val rightStack: WidgetStack = WidgetStack(
        listOf(WidgetType.CalendarToday, WidgetType.WeatherNow),
        smartRotate = false,
    ),

    // Appearance
    val clockStyle: ClockStyle = ClockStyle.Bold,
    val accent: AccentChoice = AccentChoice.System,
    val nightMode: NightMode = NightMode.Automatic,
    @Serializable(with = LocalTimeSerializer::class) val nightStart: LocalTime = LocalTime.of(22, 0),
    @Serializable(with = LocalTimeSerializer::class) val nightEnd: LocalTime = LocalTime.of(7, 0),
    val brightness: Float = 0.4f,
    val nightBrightness: Float = 0.05f,
    val burnInProtection: Boolean = true,
    /** Off = widgets sit straight on black, no rounded card behind them. */
    val widgetBackgrounds: Boolean = false,
    val clockFont: ClockFont = ClockFont.Default,
    /** Night mode also turns on while Do Not Disturb / Bedtime mode is on. */
    val nightFollowsDnd: Boolean = true,
    /** At night, go fully black after [blackoutMinutes] without a touch or movement. */
    val nightBlackout: Boolean = false,
    val blackoutMinutes: Int = 5,
    /** Brighten the screen with warm light this many minutes before the next alarm; null = off. */
    val sunriseMinutes: Int? = null,
    val doubleTap: DoubleTapAction = DoubleTapAction.ToggleNight,
    /** Ask the display to refresh as slowly as possible (down to 1 Hz) when nothing moves. */
    val lowRefreshRate: Boolean = true,
    /** Turn the screen off with the proximity sensor while the phone lies face down. */
    val faceDownScreenOff: Boolean = true,

    // Privacy and notifications
    /** While the phone is locked, hide event titles, track names and notification text. */
    val hideDetailsWhenLocked: Boolean = true,
    /** Briefly show new notifications at the top of StandBy. */
    val notificationBanners: Boolean = false,

    // Data and units
    val tempUnit: TempUnit = TempUnit.Celsius,
    val use24h: Boolean = true,
    val weekStartsMonday: Boolean = true,
    val useDeviceLocation: Boolean = false,
    val city: String = "",
    val cityLat: Double? = null,
    val cityLon: Double? = null,
    val hiddenCalendarIds: Set<Long> = emptySet(),
    val showAllDayEvents: Boolean = true,
    val photoSource: PhotoSourceType = PhotoSourceType.Device,
    val photoAlbum: String = Albums.FAVOURITES,
    /** Immich shared link (https://server/share/KEY or /s/SLUG) and its password, if it has one. */
    val immichLink: String = "",
    val immichPassword: String = "",
    val photoIntervalSeconds: Int = 60,
    /** Time zone ids for the world clock widget. */
    val worldClocks: List<String> = listOf("Europe/London", "America/New_York", "Asia/Tokyo"),

    // First-run
    val setupDone: Boolean = false,
) {
    val isAuto: Boolean get() = mode != StandByMode.OnDemand

    fun isPaused(nowMillis: Long = System.currentTimeMillis()) = isAuto && pausedUntil > nowMillis

    fun stack(side: StackSide) = if (side == StackSide.Left) leftStack else rightStack

    fun withStack(side: StackSide, stack: WidgetStack) =
        if (side == StackSide.Left) copy(leftStack = stack) else copy(rightStack = stack)
}

enum class AppPermission(@StringRes val title: Int, @StringRes val why: Int, @StringRes val requiredFor: Int?) {
    Overlay(R.string.perm_overlay, R.string.perm_overlay_why, R.string.perm_overlay_needed),
    Notifications(R.string.perm_notifications, R.string.perm_notifications_why, null),
    Calendar(R.string.perm_calendar, R.string.perm_calendar_why, null),
    Location(R.string.perm_location, R.string.perm_location_why, null),
    Photos(R.string.perm_photos, R.string.perm_photos_why, null),
    NotificationAccess(R.string.perm_notification_access, R.string.perm_notification_access_why, null),
    Battery(R.string.perm_battery, R.string.perm_battery_why, null),
    UsageAccess(R.string.perm_usage_access, R.string.perm_usage_access_why, null),
    ;

    /** Whether the current settings use this permission (unused ones don't count as missing). */
    fun isUsed(s: AppSettings): Boolean = when (this) {
        Photos -> s.photoSource == PhotoSourceType.Device
        UsageAccess -> s.isAuto && s.excludedApps.isNotEmpty()
        else -> true
    }
}
