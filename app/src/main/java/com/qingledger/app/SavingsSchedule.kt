package com.qingledger.app

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

object SavingsSchedule {
    val frequencies = listOf("每天", "每周", "每月")
    fun onOrAfter(today: LocalDate, first: LocalDate, frequency: String): LocalDate {
        if (!today.isAfter(first)) return first
        return when (frequency) {
            "每天" -> today
            "每周" -> first.plusWeeks((ChronoUnit.DAYS.between(first, today) + 6) / 7)
            "每月" -> YearMonth.from(today).let { month ->
                val due = month.atDay(first.dayOfMonth.coerceAtMost(month.lengthOfMonth()))
                if (due.isBefore(today)) next(due.toString(), first.toString(), frequency) else due
            }
            else -> error("未知投存周期")
        }
    }
    fun next(due: String, first: String, frequency: String): LocalDate {
        val date = LocalDate.parse(due)
        return when (frequency) {
            "每天" -> date.plusDays(1)
            "每周" -> date.plusWeeks(1)
            "每月" -> YearMonth.from(date).plusMonths(1).let { it.atDay(LocalDate.parse(first).dayOfMonth.coerceAtMost(it.lengthOfMonth())) }
            else -> error("未知投存周期")
        }
    }
    fun isScheduled(date: LocalDate, first: LocalDate, frequency: String): Boolean = when (frequency) {
        "每天" -> !date.isBefore(first)
        "每周" -> !date.isBefore(first) && ChronoUnit.DAYS.between(first, date) % 7 == 0L
        "每月" -> !date.isBefore(first) && date.dayOfMonth == first.dayOfMonth.coerceAtMost(YearMonth.from(date).lengthOfMonth())
        else -> false
    }
}
