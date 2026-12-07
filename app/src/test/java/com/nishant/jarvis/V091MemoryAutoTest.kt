package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.9.1: the on-phone fact picker (pure). Sensitive lines must never come out. */
class V091MemoryAutoTest {
    @Test fun keeps_name_number_likes_and_dates() {
        assertEquals(listOf("Rahul ka number: 9876543210"), MemoryAuto.extract("Rahul ka number 98765 43210"))
        assertEquals(listOf("Naam: Nishant Pandit"), MemoryAuto.extract("mera naam nishant pandit hai"))
        assertEquals(listOf("Pasand: pizza"), MemoryAuto.extract("mujhe pizza pasand hai"))
        assertEquals(listOf("Pasand nahi: bhindi"), MemoryAuto.extract("mujhe bhindi pasand nahi hai"))
        assertEquals(listOf("Mera birthday: 12 March"), MemoryAuto.extract("mera birthday 12 March hai"))
    }
    @Test fun never_keeps_sensitive_lines() {
        assertTrue(MemoryAuto.extract("mera otp 482913 hai").isEmpty())
        assertTrue(MemoryAuto.extract("Rahul ka number 98765 43210 mera password abc123 hai").isEmpty())
        assertTrue(MemoryAuto.extract("mera card number 4111 1111 1111 1111 hai").isEmpty())
        assertTrue(MemoryAuto.extract("mera bank account 1234567890123 hai").isEmpty())
        assertTrue(MemoryAuto.extract("kal ka mausam batao").isEmpty())
    }
}
