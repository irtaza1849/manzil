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

    @Test fun phoneCodeIsReadLikeTheStudioCode() {
        val text = KeyQr.payload(fake, "gemini-helium")
        val m = KeyQr.matrix(text, 400)
        val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0 else 0xFFFFFF }
        val src = com.google.zxing.RGBLuminanceSource(m.width, m.height, px)
        val read = com.google.zxing.MultiFormatReader().decode(
            com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(src))).text
        val p = KeyQr.parse(read)!!
        assertEquals(fake, p.key); assertEquals("gemini-helium", p.model)
        assertEquals(fake, KeyQr.parse(KeyQr.payload(fake, ""))!!.key)
    }
}
