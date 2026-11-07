package com.qingledger.app

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class SavingsScheduleTest {
    @Test fun monthlyPlanReturnsToOriginalDayAfterShortMonth() {
        val feb = SavingsSchedule.next("2027-01-31", "2027-01-31", "每月")
        assertEquals(LocalDate.parse("2027-02-28"), feb)
        assertEquals(LocalDate.parse("2027-03-31"), SavingsSchedule.next(feb.toString(), "2027-01-31", "每月"))
        assertEquals(LocalDate.parse("2028-02-29"), SavingsSchedule.next("2028-01-31", "2028-01-31", "每月"))
    }
    @Test fun resumingSkipsPausedPeriodsAndKeepsSchedule() {
        assertEquals(LocalDate.parse("2026-10-13"), SavingsSchedule.onOrAfter(LocalDate.parse("2026-10-10"), LocalDate.parse("2026-10-06"), "每周"))
        assertEquals(LocalDate.parse("2027-03-31"), SavingsSchedule.onOrAfter(LocalDate.parse("2027-03-01"), LocalDate.parse("2027-01-31"), "每月"))
        assertEquals(LocalDate.parse("2027-02-28"), SavingsSchedule.onOrAfter(LocalDate.parse("2027-02-28"), LocalDate.parse("2027-01-31"), "每月"))
    }
}
