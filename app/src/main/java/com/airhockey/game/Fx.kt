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

/** light animated background for the menus (all gradients are cached) */
class FxBackground(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t0 = System.nanoTime()
    private var bg: LinearGradient? = null
    private var orbPink: Bitmap? = null
    private var orbCyan: Bitmap? = null

    private fun orbBitmap(r: Float, color: Int): Bitmap {
        val size = (r * 2).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val rgb = color and 0x00FFFFFF
        q.shader = RadialGradient(size / 2f, size / 2f, size / 2f, rgb or 0x55000000, rgb, Shader.TileMode.CLAMP)
        cv.drawCircle(size / 2f, size / 2f, size / 2f, q)
        q.shader = null
        q.color = rgb or 0xAA000000.toInt()
        cv.drawCircle(size / 2f, size / 2f, size * 0.15f, q)
        return bmp
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        bg = LinearGradient(0f, 0f, 0f, h.toFloat(), 0xFF050813.toInt(), 0xFF101B3F.toInt(), Shader.TileMode.CLAMP)
        orbPink = orbBitmap(w * 0.26f, 0xFFF472B6.toInt())
        orbCyan = orbBitmap(w * 0.26f, 0xFF22D3EE.toInt())
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val t = (System.nanoTime() - t0) / 1e9f
        p.style = Paint.Style.FILL
        p.shader = bg
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0x2222D3EE
        c.drawLine(0f, h * 0.5f, w, h * 0.5f, p)
        c.drawCircle(w / 2, h * 0.5f, w * 0.28f, p)
        val r = w * 0.26f
        orbPink?.let { c.drawBitmap(it, w * 0.5f + w * 0.32f * sin(t * 0.7f) - r, h * 0.28f + h * 0.10f * cos(t * 0.5f) - r, null) }
        orbCyan?.let { c.drawBitmap(it, w * 0.5f + w * 0.32f * cos(t * 0.6f) - r, h * 0.74f + h * 0.09f * sin(t * 0.8f) - r, null) }
        val px = w / 2 + w * 0.28f * sin(t * 1.3f)
        val py = h / 2 + h * 0.22f * sin(t * 1.7f + 1f)
        p.style = Paint.Style.FILL
        p.color = 0x22FFFFFF
        c.drawCircle(px, py, w * 0.05f, p)
        p.color = 0xCCFFFFFF.toInt()
        c.drawCircle(px, py, w * 0.022f, p)
        postInvalidateOnAnimation()
    }
}
