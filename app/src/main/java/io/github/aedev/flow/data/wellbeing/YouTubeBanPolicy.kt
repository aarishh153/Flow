package io.github.aedev.flow.data.wellbeing

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

/** Quiet window during which online YouTube videos, Shorts, and Music are blocked. */
@Immutable
data class YouTubeBanSettings(
    val enabled: Boolean = true,
    val startMinuteOfDay: Int = YouTubeBanPolicy.DEFAULT_START_MINUTES,
    val endMinuteOfDay: Int = YouTubeBanPolicy.DEFAULT_END_MINUTES,
)

/** Thrown when online YouTube playback is blocked by the active quiet window. */
class YouTubeBannedException : IOException("YouTube banned")

/** Evaluates whether YouTube playback is blocked at a given local time. */
object YouTubeBanPolicy {
    const val DEFAULT_START_HOUR = 22
    const val DEFAULT_START_MINUTE = 0
    const val DEFAULT_END_HOUR = 6
    const val DEFAULT_END_MINUTE = 0
    const val DEFAULT_START_MINUTES = DEFAULT_START_HOUR * 60 + DEFAULT_START_MINUTE
    const val DEFAULT_END_MINUTES = DEFAULT_END_HOUR * 60 + DEFAULT_END_MINUTE
    const val MINUTES_PER_DAY = 24 * 60

    fun validMinuteOfDay(
        minutes: Int?,
        fallback: Int = DEFAULT_START_MINUTES,
    ): Int = (minutes ?: fallback).coerceIn(0, MINUTES_PER_DAY - 1)

    fun minuteOfDay(time: LocalTime): Int = time.hour * 60 + time.minute

    fun localTimeOf(minutes: Int): LocalTime {
        val valid = validMinuteOfDay(minutes)
        return LocalTime.of(valid / 60, valid % 60)
    }

    fun isBannedAt(
        settings: YouTubeBanSettings,
        time: LocalTime = LocalTime.now(),
    ): Boolean {
        if (!settings.enabled) return false
        val start = validMinuteOfDay(settings.startMinuteOfDay, DEFAULT_START_MINUTES)
        val end = validMinuteOfDay(settings.endMinuteOfDay, DEFAULT_END_MINUTES)
        if (start == end) return false
        val nowMinutes = minuteOfDay(time)
        return if (start < end) {
            nowMinutes in start until end
        } else {
            nowMinutes >= start || nowMinutes < end
        }
    }

    fun millisUntilNextTransition(
        settings: YouTubeBanSettings,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): Long {
        val start = localTimeOf(validMinuteOfDay(settings.startMinuteOfDay, DEFAULT_START_MINUTES))
        val end = localTimeOf(validMinuteOfDay(settings.endMinuteOfDay, DEFAULT_END_MINUTES))
        if (!settings.enabled || start == end) return DAY_MILLIS
        val nextStart = nextOccurrence(now, start)
        val nextEnd = nextOccurrence(now, end)
        val ms = minOf(Duration.between(now, nextStart).toMillis(), Duration.between(now, nextEnd).toMillis())
        return ms.coerceAtLeast(MIN_WAIT_MILLIS)
    }

    private fun nextOccurrence(
        now: ZonedDateTime,
        target: LocalTime,
    ): ZonedDateTime {
        val candidate = now.toLocalDate().atTime(target).atZone(now.zone)
        return if (candidate.isAfter(now)) candidate else candidate.plusDays(1)
    }

    private const val MIN_WAIT_MILLIS = 1_000L
    private const val DAY_MILLIS = 24 * 60 * 60_000L
}

/**
 * Process-wide live state of the quiet window so non-DI media managers and DataSources can
 * check synchronously without waiting for an async store read. Remains inactive in plain JVM
 * unit tests unless attached or overridden by a test.
 */
object YouTubeBanRuntime {
    @Volatile
    private var attached: Boolean = false

    @Volatile
    private var currentSettings: YouTubeBanSettings = YouTubeBanSettings()

    private val _settings = MutableStateFlow(currentSettings)
    val settings: StateFlow<YouTubeBanSettings> = _settings.asStateFlow()

    private val _isBanned = MutableStateFlow(false)
    val isBanned: StateFlow<Boolean> = _isBanned.asStateFlow()

    private val _warnings = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val warnings: SharedFlow<String> = _warnings.asSharedFlow()

    fun attach(initial: YouTubeBanSettings = YouTubeBanSettings()) {
        attached = true
        updateSettings(initial)
    }

    fun updateSettings(next: YouTubeBanSettings) {
        currentSettings = next
        _settings.value = next
        refresh()
    }

    fun refresh(time: LocalTime = LocalTime.now()): Boolean {
        val banned = if (attached) YouTubeBanPolicy.isBannedAt(currentSettings, time) else false
        _isBanned.value = banned
        return banned
    }

    fun isBannedNow(time: LocalTime = LocalTime.now()): Boolean {
        if (!attached) return false
        val banned = YouTubeBanPolicy.isBannedAt(currentSettings, time)
        if (_isBanned.value != banned) {
            _isBanned.value = banned
        }
        return banned
    }

    fun emitWarning(message: String) {
        _warnings.tryEmit(message)
    }

    internal fun resetForTest() {
        attached = false
        currentSettings = YouTubeBanSettings()
        _settings.value = currentSettings
        _isBanned.value = false
    }
}
