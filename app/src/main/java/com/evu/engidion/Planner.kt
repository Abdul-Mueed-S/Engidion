package com.evu.engidion

import java.util.Calendar

/** Forward planning: how many of the coming classes can be missed. */
object SkipPlanner {
    /** [canSkip] is null when the target is out of reach even by attending everything. */
    data class Plan(val upcoming: Int, val canSkip: Int?, val bestPercent: Int)

    fun plan(attended: Int, held: Int, upcoming: Int, target: Int): Plan {
        val total = held + upcoming
        val best = if (total == 0) 0 else (attended + upcoming) * 100 / total
        val spare = 100 * (attended + upcoming) - target * total
        val skip = if (spare < 0) null else minOf(spare / 100, upcoming)
        return Plan(upcoming, skip, best)
    }

    /** Classes from tomorrow up to and including the day of [until]. [days] holds one weekday per weekly class. */
    fun classesUntil(days: List<Int>, now: Long, until: Long): Int {
        val day = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DATE, 1)
        }
        val end = Calendar.getInstance().apply {
            timeInMillis = until
            set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59)
        }.timeInMillis
        var count = 0
        while (day.timeInMillis <= end) {
            val weekday = day.get(Calendar.DAY_OF_WEEK)
            count += days.count { it == weekday }
            day.add(Calendar.DATE, 1)
        }
        return count
    }
}