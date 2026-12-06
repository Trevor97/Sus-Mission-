package com.example.ble

import android.graphics.Bitmap
import android.graphics.Color
import com.example.model.QrJoinPayload
import com.example.protocol.ProtocolJson
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

object QrHelper {
    fun encodePayload(payload: QrJoinPayload): String = ProtocolJson.toJson(payload)

    fun decodePayload(raw: String): QrJoinPayload? = ProtocolJson.fromJson<QrJoinPayload>(raw.trim())

    fun generateQrBitmap(content: String, sizePx: Int = 512): Bitmap? {
        return runCatching {
            val hints = mapOf(EncodeHintType.MARGIN to 1)
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            for (x in 0 until sizePx) {
                for (y in 0 until sizePx) {
                    bitmap.setPixel(x, y, if (matrix[x, y]) Color.parseColor("#110E17") else Color.parseColor("#F8F0E4"))
                }
            }
            bitmap
        }.getOrNull()
    }
}
