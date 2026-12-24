package com.evu.engidion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Calendar

class EngidionUnitTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int = 10) =
        Calendar.getInstance().apply { clear(); set(year, month, day, hour, 0) }.timeInMillis

    private val dayMs = 24L * 3600 * 1000

    private fun task(due: Long, every: Int) = Task(1, "t", "", "", due, 0, every, false)

    @Test fun skipPlanKeepsTarget() {
        // 30 of 40 now, 20 to come: 45 of 60 is 75%, so 5 can be missed
        assertEquals(5, SkipPlanner.plan(30, 40, 20, 75).canSkip)
    }

    @Test fun skipPlanOutOfReach() {
        val plan = SkipPlanner.plan(0, 10, 5, 75)
        assertNull(plan.canSkip)
        assertEquals(33, plan.bestPercent)
    }

    @Test fun skipPlanNeverExceedsUpcoming() {
        assertEquals(2, SkipPlanner.plan(100, 100, 2, 75).canSkip)
    }

    @Test fun classesAreCountedFromTomorrow() {
        val monday = at(2026, Calendar.DECEMBER, 21)
        val days = listOf(Calendar.MONDAY, Calendar.WEDNESDAY, Calendar.WEDNESDAY)
        // Tue 22 to Mon 28: two on Wednesday and one on the next Monday
        assertEquals(3, SkipPlanner.classesUntil(days, monday, at(2026, Calendar.DECEMBER, 28)))
    }

    @Test fun weeklyTaskFallsOnLaterWeeks() {
        val t = task(at(2026, Calendar.JANUARY, 5), 7)
        val start = at(2026, Calendar.JANUARY, 5, 0)
        assertEquals(true, t.fallsOn(start + 7 * dayMs))
        assertEquals(false, t.fallsOn(start + 8 * dayMs))
        assertEquals(false, t.fallsOn(start - 7 * dayMs))
    }

    @Test fun nextOccurrenceMovesForward() {
        val due = at(2026, Calendar.JANUARY, 5)
        assertEquals(at(2026, Calendar.JANUARY, 12), task(due, 7).occurrence(due))
        assertEquals(due, task(due, 0).occurrence(due + dayMs))
    }

    @Test fun attendancePercent() {
        val s = Subject(1, "s", "", 0, 0, 3, 4, 1)
        assertEquals("75%", Attendance.percent(s))
        assertEquals(60, Attendance.afterPercent(s, 0, 1))
    }

    @Test fun calculatorOrderOfOperations() {
        assertEquals(14.0, CalcEngine().evaluate("2+3×4"), 1e-9)
    }
}