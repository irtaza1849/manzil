package com.irtaza.manzil.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.File

/**
 * The key QR that Manzil Studio shows on the PC: "MANZILKEY1:<key>|<model>".
 * Reading it needs no password: whoever can see the owner's PC screen already has the key.
 */
object KeyQr {
    const val PREFIX = "MANZILKEY1:"
    private val KEY = Regex("^[A-Za-z0-9_\\-.]{20,200}$")
    private val MODEL = Regex("^[a-z0-9][a-z0-9.\\-]{1,60}$")

    data class Payload(val key: String, val model: String)

    /** The same text Studio puts in its code, so another phone can scan this phone. */
    fun payload(key: String, model: String): String = PREFIX + key + (if (model.isNotBlank()) "|$model" else "")

    fun matrix(text: String, size: Int = 640): BitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size,
        mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 3))

    fun bitmap(text: String, size: Int = 640): Bitmap {
        val m = matrix(text, size)
        val px = IntArray(m.width * m.height) { i -> if (m[i % m.width, i / m.width]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        return Bitmap.createBitmap(px, m.width, m.height, Bitmap.Config.ARGB_8888)
    }

    fun parse(text: String?): Payload? {
        val t = text?.trim() ?: return null
        if (!t.startsWith(PREFIX)) return null
        val body = t.removePrefix(PREFIX)
        val key = body.substringBefore('|').trim()
        val model = body.substringAfter('|', "").trim()
        if (!KEY.matches(key)) return null
        return Payload(key, model.takeIf { MODEL.matches(it) } ?: "")
    }

    /** Decode a QR from a photo file. Phone photos are large, so they are scaled to about 1600 px first. */
    fun read(file: File): String? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        return read(bmp)
    }

    fun read(bmp: Bitmap): String? {
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val hints = mapOf(DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE), DecodeHintType.TRY_HARDER to true)
        val src = RGBLuminanceSource(bmp.width, bmp.height, px)
        return listOf(BinaryBitmap(HybridBinarizer(src)), BinaryBitmap(HybridBinarizer(src.invert()))).firstNotNullOfOrNull { b ->
            runCatching { MultiFormatReader().decode(b, hints).text }.getOrNull()
        }
    }
}
