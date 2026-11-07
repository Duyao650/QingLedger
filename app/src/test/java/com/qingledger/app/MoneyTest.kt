package com.qingledger.app

import org.junit.Assert.*
import org.junit.Test

class MoneyTest {
    @Test fun exactCents() {
        assertEquals(2850L, Money.parse("28.50"))
        assertEquals(1L, Money.parse("0.01"))
        assertEquals(100L, Money.parse("1"))
        assertEquals(9999999999L, Money.parse("99999999.99"))
        assertEquals("28.50", Money.decimal(2850))
    }
    @Test fun invalidAmounts() {
        listOf("0", "0.00", "-1", "1.001", "1e3", "NaN", "", ".", "100000000", "1.").forEach { assertNull(it, Money.parse(it)) }
    }
}
