package cn.dmtx.fuckpgsh

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.net.URI

object Codes {
    fun serial(raw: String): String? = runCatching {
        val url = URI(raw.trim())
        if (url.scheme != "https" || url.rawAuthority != "h5.qiekj.com" ||
            url.rawPath != "/skip" || url.rawFragment != null) return null
        Regex("SN=([0-9]{15})").matchEntire(url.rawQuery ?: "")?.groupValues?.get(1)
    }.getOrNull()

    // Average blocks before thresholding to suppress the dot grid on LCD panels.
    fun read(y: ByteArray, width: Int, height: Int, stride: Int): String? {
        for (step in intArrayOf(2, 1, 3, 4)) {
            val w = width / step
            val h = height / step
            if (minOf(w, h) < 52) break
            val data = if (step == 1 && width == stride) y else ByteArray(w * h).also { buf ->
                for (row in 0 until h) for (col in 0 until w) {
                    var total = 0
                    for (r in 0 until step) {
                        val p = (row * step + r) * stride + col * step
                        for (c in 0 until step) total += y[p + c].toInt() and 255
                    }
                    buf[row * w + col] = (total / (step * step)).toByte()
                }
            }
            
            for (cut in if (step == 1) intArrayOf(0) else intArrayOf(0, 180, 155, 205, 130)) {
                val samples = if (cut == 0) data else ByteArray(data.size) { if ((data[it].toInt() and 255) < cut) 0 else -1 }
                val source = PlanarYUVLuminanceSource(samples,w,h,0,0,w,h,false)
                try {
                    return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)),
                        mapOf(DecodeHintType.TRY_HARDER to true)).text
                } catch (_: ReaderException) { }
            }
        }
        return null
    }
}

