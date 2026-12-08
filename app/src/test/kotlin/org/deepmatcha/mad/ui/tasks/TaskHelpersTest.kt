package org.deepmatcha.mad.ui.tasks

import org.deepmatcha.mad.contract.KstMoment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

class TaskHelpersTest {

    private val now = LocalDateTime.of(2026, 12, 8, 12, 0)

    @Test
    fun formatAssignmentAvailabilityReturnsNullWhenUnset() {
        assertNull(formatAssignmentAvailability(null, now))
    }

    @Test
    fun formatAssignmentAvailabilityFormatsFutureAndPastWithTime() {
        val future = KstMoment(LocalDate.of(2026, 12, 11), LocalTime.of(9, 0))
        val past = KstMoment(LocalDate.of(2026, 12, 3), LocalTime.of(9, 0))
        val sameDayLater = KstMoment(LocalDate.of(2026, 12, 8), LocalTime.of(15, 30))
        val sameDayEarlier = KstMoment(LocalDate.of(2026, 12, 8), LocalTime.of(9, 0))

        assertEquals("Opens Dec 11 · 09:00", formatAssignmentAvailability(future, now))
        assertEquals("Opened Dec 3 · 09:00", formatAssignmentAvailability(past, now))
        assertEquals("Opens Dec 8 · 15:30", formatAssignmentAvailability(sameDayLater, now))
        assertEquals("Opened Dec 8 · 09:00", formatAssignmentAvailability(sameDayEarlier, now))
    }

    @Test
    fun formatAssignmentAvailabilityFormatsDateOnlyWhenTimeIsNull() {
        val futureDate = KstMoment(LocalDate.of(2026, 12, 11), null)
        val todayDate = KstMoment(LocalDate.of(2026, 12, 8), null)
        val pastDate = KstMoment(LocalDate.of(2026, 12, 3), null)

        assertEquals("Opens Dec 11", formatAssignmentAvailability(futureDate, now))
        assertEquals("Opened Dec 8", formatAssignmentAvailability(todayDate, now))
        assertEquals("Opened Dec 3", formatAssignmentAvailability(pastDate, now))
    }
}
