package io.github.aedev.flow.data.wellbeing

import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class YouTubeBanPolicyTest {
    @After
    fun tearDown() {
        YouTubeBanRuntime.resetForTest()
    }

    @Test
    fun `default window blocks from 22 00 until 06 00 across midnight`() {
        val settings = YouTubeBanSettings()

        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(21, 59))).isFalse()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(22, 0))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(23, 45))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(0, 0))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(5, 59))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(6, 0))).isFalse()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(14, 0))).isFalse()
    }

    @Test
    fun `same day window blocks only between start and end`() {
        val settings =
            YouTubeBanSettings(
                enabled = true,
                startMinuteOfDay = 9 * 60,
                endMinuteOfDay = 17 * 60 + 30,
            )

        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(8, 59))).isFalse()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(9, 0))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(17, 29))).isTrue()
        assertThat(YouTubeBanPolicy.isBannedAt(settings, LocalTime.of(17, 30))).isFalse()
    }

    @Test
    fun `disabled or equal endpoints never block`() {
        val disabled = YouTubeBanSettings(enabled = false)
        assertThat(YouTubeBanPolicy.isBannedAt(disabled, LocalTime.of(23, 0))).isFalse()

        val emptyWindow =
            YouTubeBanSettings(
                enabled = true,
                startMinuteOfDay = 22 * 60,
                endMinuteOfDay = 22 * 60,
            )
        assertThat(YouTubeBanPolicy.isBannedAt(emptyWindow, LocalTime.of(22, 0))).isFalse()
    }

    @Test
    fun `next transition points to the upcoming start or end boundary`() {
        val zone = ZoneId.of("UTC")
        val settings = YouTubeBanSettings()

        val beforeStart = ZonedDateTime.of(LocalDate.of(2026, 11, 30), LocalTime.of(21, 50), zone)
        assertThat(YouTubeBanPolicy.millisUntilNextTransition(settings, beforeStart)).isEqualTo(10 * 60_000L)

        val beforeEnd = ZonedDateTime.of(LocalDate.of(2026, 11, 30), LocalTime.of(23, 30), zone)
        assertThat(YouTubeBanPolicy.millisUntilNextTransition(settings, beforeEnd)).isEqualTo((6 * 60 + 30) * 60_000L)
    }

    @Test
    fun `runtime stays inactive until attached and tracks updates once attached`() {
        assertThat(YouTubeBanRuntime.isBannedNow(LocalTime.of(23, 0))).isFalse()

        YouTubeBanRuntime.attach(YouTubeBanSettings())
        assertThat(YouTubeBanRuntime.isBannedNow(LocalTime.of(23, 0))).isTrue()
        assertThat(YouTubeBanRuntime.isBannedNow(LocalTime.of(12, 0))).isFalse()
    }
}
