package com.airhockey.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.math.cos
import kotlin.math.sin

fun makeQr(text: String): Bitmap? {
    return try {
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 512, 512)
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (x in 0 until 512) for (y in 0 until 512) bmp.setPixel(x, y, if (m.get(x, y)) Color.BLACK else Color.WHITE)
        bmp
    } catch (ex: Exception) {
        null
    }
}

/** animated neon air-hockey table used behind the menus */
class FxBackground(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()

    private fun orb(c: Canvas, x: Float, y: Float, r: Float, color: Int) {
        val rgb = color and 0x00FFFFFF
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(x, y, r, rgb or 0x55000000, rgb, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, p)
        p.shader = null
        p.color = rgb or 0xAA000000.toInt()
        c.drawCircle(x, y, r * 0.3f, p)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = (System.nanoTime() - t0) / 1e9f
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF050813.toInt(), 0xFF101B3F.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0x2222D3EE
        c.drawLine(0f, h * 0.5f, w, h * 0.5f, p)
        c.drawCircle(w / 2, h * 0.5f, w * 0.28f, p)
        orb(c, w * 0.5f + w * 0.32f * sin(t * 0.7f), h * 0.28f + h * 0.10f * cos(t * 0.5f), w * 0.26f, 0xFFF472B6.toInt())
        orb(c, w * 0.5f + w * 0.32f * cos(t * 0.6f), h * 0.74f + h * 0.09f * sin(t * 0.8f), w * 0.26f, 0xFF22D3EE.toInt())
        val px = w / 2 + w * 0.28f * sin(t * 1.3f)
        val py = h / 2 + h * 0.22f * sin(t * 1.7f + 1f)
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(px, py, w * 0.09f, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(px, py, w * 0.09f, p)
        p.shader = null
        p.color = 0xCCFFFFFF.toInt()
        c.drawCircle(px, py, w * 0.022f, p)
        postInvalidateOnAnimation()
    }
}
