package com.irtaza.manzil.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyQrTest {
    private val fake = "TEST" + "x".repeat(30)   // not a real key

    @Test fun readsKeyAndModel() {
        val p = KeyQr.parse("MANZILKEY1:$fake|gemini-helium")!!
        assertEquals(fake, p.key); assertEquals("gemini-helium", p.model)
    }

    @Test fun modelIsOptional() = assertEquals("", KeyQr.parse("MANZILKEY1:$fake")!!.model)

    @Test fun rejectsOtherCodes() {
        assertNull(KeyQr.parse("https://example.com"))
        assertNull(KeyQr.parse("MANZILKEY1:short|m"))
        assertNull(KeyQr.parse("MANZILKEY1:has space in it and is long enough|m"))
        assertNull(KeyQr.parse(null))
    }

    @Test fun badModelIsIgnoredNotUsed() = assertEquals("", KeyQr.parse("MANZILKEY1:$fake|<script>")!!.model)
}
