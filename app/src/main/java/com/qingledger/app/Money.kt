package com.qingledger.app

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

object Money {
    const val MAX_CENTS = 9_999_999_999L
    fun parse(input: String): Long? {
        if (!Regex("\\d{1,8}(\\.\\d{1,2})?").matches(input.trim())) return null
        return runCatching { BigDecimal(input.trim()).movePointRight(2).longValueExact() }
            .getOrNull()?.takeIf { it in 1..MAX_CENTS }
    }
    fun decimal(cents: Long): String = BigDecimal.valueOf(cents, 2).setScale(2, RoundingMode.UNNECESSARY).toPlainString()
    fun display(cents: Long): String = String.format(Locale.CHINA, "%,.2f", BigDecimal.valueOf(cents, 2))
}
