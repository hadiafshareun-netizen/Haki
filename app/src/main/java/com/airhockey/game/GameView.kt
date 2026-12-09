package com.airhockey.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class GameView(
    ctx: Context,
    private val e: Engine,
    private val role: Int,
    private val link: Link?,
    private val sfx: Sfx,
    private val myName: String,
    private val oppName: String,
    private val coinsWin: Int,
    private val coinsLose: Int,
    private val fx: Boolean,
    private val tableIdx: Int,
    private val mySkin: Int,
    private val oppSkin: Int,
    private val winText: String,
    private val loseText: String,
    private val onEnd: (Boolean, Int, Int, List<String>) -> Unit,
    private val onExit: () -> Unit
) : SurfaceView(ctx), SurfaceHolder.Callback {

    companion object { const val LOCAL = 0; const val GUEST = 1 }

    private class Particle(var x: Float, var y: Float, val vx: Float, val vy: Float, var life: Float, val color: Int)

    private val flip = role == GUEST
    private val me = if (flip) 1 else 0
    private val light = if (tableIdx >= 0) Tables.list[tableIdx.coerceIn(0, Tables.list.size - 1)].light else false
    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var scale = 1f
    @Volatile private var ox = 0f
    @Volatile private var oy = 0f
    @Volatile private var tx = FW / 2
    @Volatile private var ty = if (flip) 120f else FH - 120f
    private var reported = false
    private var overAt = 0L
    private var lastPhase = Engine.PLAY
    private val log = ArrayList<String>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private val parts = ArrayList<Particle>()
    private val trX = FloatArray(10)
    private val trY = FloatArray(10)
    private val rnd = java.util.Random()

    // cached drawing resources (built once per screen size)
    private var lastS = 0f
    private var lastSnap: Snap? = null
    private var snapAt = 0L
    private var lastSend = 0L
    private var lastSec = -1
    private var secText = ""
    private var tableSrc: Bitmap? = null
    private var tableBmp: Bitmap? = null
    private var puckBmp: Bitmap? = null
    private var meBmp: Bitmap? = null
    private var oppBmp: Bitmap? = null

    init {
        holder.addCallback(this)
        keepScreenOn = true
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        if (!running) {
            running = true
            thread = Thread { loop() }.also { it.start() }
        }
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}

    override fun surfaceDestroyed(h: SurfaceHolder) {
        running = false
        try { thread?.join(800) } catch (ignored: Exception) {}
    }

    fun stop() { running = false }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_UP && e.phase == Engine.OVER && overAt > 0 &&
            System.currentTimeMillis() - overAt > 1500
        ) { onExit(); return true }
        if (ev.pointerCount > 0 && ev.actionMasked != MotionEvent.ACTION_UP) {
            val vx = (ev.getX(0) - ox) / scale
            val vy = (ev.getY(0) - oy) / scale
            val fx = if (flip) FW - vx else vx
            val fy = if (flip) FH - vy else vy
            tx = fx.coerceIn(MR, FW - MR)
            ty = if (flip) fy.coerceIn(MR, FH / 2 - MR) else fy.coerceIn(FH / 2 + MR, FH - MR)
        }
        return true
    }

    private fun loop() {
        try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) } catch (ex: Exception) { }
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            step(dt)
            val c = try {
                if (Build.VERSION.SDK_INT >= 26) holder.lockHardwareCanvas() else holder.lockCanvas()
            } catch (ignored: Exception) { null }
            if (c != null) {
                try { drawGame(c) } finally { try { holder.unlockCanvasAndPost(c) } catch (ignored: Exception) {} }
            }
            val spent = (System.nanoTime() - now) / 1_000_000
            if (Build.VERSION.SDK_INT < 26 && spent < 14) try { Thread.sleep(14 - spent) } catch (ignored: Exception) {}
        }
    }

    private fun step(dt: Float) {
        val l = link
        if (role == LOCAL) {
            val ev = e.update(dt, tx, ty, l?.inX ?: Float.NaN, l?.inY ?: Float.NaN)
            handle(ev)
            if (l != null) {
                val nowN = System.nanoTime()
                if (nowN - lastSend >= 14_000_000L) {
                    val pend = e.evAccum
                    if (l.sendState(e, pend)) { e.evAccum = e.evAccum and pend.inv(); lastSend = nowN }
                }
                if (l.closed && e.phase != Engine.OVER) { lost(); return }
            }
        } else if (l != null) {
            val sn = l.snap
            if (sn != null) {
                if (sn !== lastSnap) { lastSnap = sn; snapAt = System.nanoTime() }
                val age = min(0.12f, (System.nanoTime() - snapAt) / 1e9f)
                e.apply(sn, age, dt)
            }
            handle(l.takeEvents())
            val nowN = System.nanoTime()
            if (nowN - lastSend >= 14_000_000L) { lastSend = nowN; l.sendInput(tx, ty) }
            if (l.closed && e.phase != Engine.OVER) { lost(); return }
        }
        val ph = e.phase
        if ((ph == Engine.BREAK || ph == Engine.OVER) && lastPhase != Engine.BREAK && lastPhase != Engine.OVER) {
            log.add("${e.pts[me]}-${e.pts[1 - me]}")
        }
        lastPhase = ph
        if (ph == Engine.OVER && !reported) {
            reported = true
            overAt = System.currentTimeMillis()
            val won = (if (e.sets[0] >= SETS_WIN) 0 else 1) == me
            val ms = e.sets[me]; val os = e.sets[1 - me]
            val copy = ArrayList(log)
            post { onEnd(won, ms, os, copy) }
        }
        if (e.phase == Engine.PLAY) {
            for (i in 9 downTo 1) { trX[i] = trX[i - 1]; trY[i] = trY[i - 1] }
            trX[0] = e.px; trY[0] = e.py
        } else {
            for (i in 0 until 10) { trX[i] = e.px; trY[i] = e.py }
        }
        for (q in parts) { q.x += q.vx * dt; q.y += q.vy * dt; q.life -= dt * 1.3f }
        parts.removeAll { it.life <= 0f }
    }

    private fun burst(topGoal: Boolean, color: Int) {
        if (!fx) return
        val gy = if (topGoal) 20f else FH - 20f
        for (i in 0 until 30) {
            val ang = rnd.nextFloat() * 3.14159f
            val sp = 150f + rnd.nextFloat() * 520f
            val vx = cos(ang) * sp
            var vy = sin(ang) * sp
            if (!topGoal) vy = -vy
            parts.add(Particle(FW / 2 + (rnd.nextFloat() - 0.5f) * 120f, gy, vx, vy, 0.8f + rnd.nextFloat() * 0.5f, color))
        }
    }

    private fun handle(ev: Int) {
        if (ev == 0) return
        if (ev and EV_HIT != 0) sfx.hit()
        if (ev and EV_WALL != 0) sfx.wall()
        val mine = if (me == 0) EV_GOAL0 else EV_GOAL1
        val theirs = if (me == 0) EV_GOAL1 else EV_GOAL0
        val topGoal = ev and EV_GOAL0 != 0
        if (ev and mine != 0) {
            sfx.goal(); sfx.vibrate(longArrayOf(0, 150)); burst(topGoal, 0xFF22D3EE.toInt())
        } else if (ev and theirs != 0) {
            sfx.goal(); sfx.vibrate(longArrayOf(0, 220, 90, 220)); burst(topGoal, 0xFFF472B6.toInt())
        }
    }

    private fun lost() {
        running = false
        post {
            Toast.makeText(context, "ارتباط با بازیکن مقابل قطع شد", Toast.LENGTH_LONG).show()
            onExit()
        }
    }

    private fun X(x: Float) = ox + (if (flip) FW - x else x) * scale
    private fun Y(y: Float) = oy + (if (flip) FH - y else y) * scale

    // ---------- cached sprites ----------
    private fun skinSprite(idx: Int, s: Float, ring: Int): Bitmap {
        val r = MR * s
        val size = (r * 3.7f).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val x = size / 2f; val y = size / 2f
        val rgb = ring and 0x00FFFFFF
        q.shader = RadialGradient(x, y, r * 1.8f, rgb or 0x66000000, rgb, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r * 1.8f, q)
        q.shader = null
        q.color = 0x66000000
        cv.drawCircle(x + 3f * s, y + 5f * s, r, q)
        val src = try {
            context.assets.open("mallets/m$idx.png").use { BitmapFactory.decodeStream(it) }
        } catch (ex: Exception) { null }
        if (src != null) {
            val pp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            cv.drawBitmap(src, null, RectF(x - r, y - r, x + r, y + r), pp)
        } else {
            q.color = ring
            cv.drawCircle(x, y, r, q)
        }
        q.style = Paint.Style.STROKE
        q.strokeWidth = 3f * s
        q.color = ring
        cv.drawCircle(x, y, r, q)
        return bmp
    }

    private fun puckSprite(s: Float): Bitmap {
        val r = PR * s
        val size = (r * 4.9f).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val x = size / 2f; val y = size / 2f
        val glow = if (light) 0x00FBBF24 else 0x00FFFFFF
        q.shader = RadialGradient(x, y, r * 2.4f, glow or 0x66000000, glow, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r * 2.4f, q)
        q.shader = null
        q.color = 0x55000000
        cv.drawCircle(x + 3f * s, y + 4f * s, r, q)
        q.color = if (light) 0xFFFBBF24.toInt() else 0xFFFFFFFF.toInt()
        cv.drawCircle(x, y, r, q)
        q.color = if (light) 0xFF1E293B.toInt() else 0xFF94A3B8.toInt()
        cv.drawCircle(x, y, r * 0.62f, q)
        q.color = if (light) 0xFFFBBF24.toInt() else 0xFFFFFFFF.toInt()
        cv.drawCircle(x, y, r * 0.4f, q)
        return bmp
    }

    private fun defaultTable(s: Float): Bitmap {
        val w = (TW * s).toInt().coerceAtLeast(2)
        val h = (TH * s).toInt().coerceAtLeast(2)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.scale(s, s)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val m = TABLE_M
        val cx = TW / 2; val cy = TH / 2
        q.style = Paint.Style.FILL
        q.shader = LinearGradient(0f, 0f, 0f, TH, 0xFF14305A.toInt(), 0xFF0A1530.toInt(), Shader.TileMode.CLAMP)
        cv.drawRect(0f, 0f, TW, TH, q)
        q.shader = RadialGradient(cx, cy, 260f, 0x3022D3EE, 0x0022D3EE, Shader.TileMode.CLAMP)
        cv.drawCircle(cx, cy, 260f, q)
        q.shader = null
        q.style = Paint.Style.STROKE
        q.strokeWidth = 3f; q.color = 0x6622D3EE
        cv.drawLine(m, cy, TW - m, cy, q)
        cv.drawCircle(cx, cy, 90f, q)
        val cr = 150f
        val rc = RectF()
        rc.set(cx - cr, m - cr, cx + cr, m + cr); cv.drawArc(rc, 0f, 180f, false, q)
        rc.set(cx - cr, TH - m - cr, cx + cr, TH - m + cr); cv.drawArc(rc, 180f, 180f, false, q)
        q.strokeWidth = 16f; q.color = 0x3322D3EE
        cv.drawRoundRect(m, m, TW - m, TH - m, 28f, 28f, q)
        q.strokeWidth = 5f; q.color = 0xFF22D3EE.toInt()
        cv.drawRoundRect(m, m, TW - m, TH - m, 28f, 28f, q)
        val gh = GOAL_W / 2
        q.style = Paint.Style.FILL; q.color = 0xFF0A1530.toInt()
        cv.drawRect(cx - gh, m - 12f, cx + gh, m + 12f, q)
        cv.drawRect(cx - gh, TH - m - 12f, cx + gh, TH - m + 12f, q)
        q.style = Paint.Style.STROKE; q.strokeCap = Paint.Cap.ROUND
        q.strokeWidth = 18f; q.color = 0x44F472B6
        cv.drawLine(cx - gh, m - 8f, cx + gh, m - 8f, q)
        q.strokeWidth = 7f; q.color = 0xFFF472B6.toInt()
        cv.drawLine(cx - gh, m - 8f, cx + gh, m - 8f, q)
        q.strokeWidth = 18f; q.color = 0x4422D3EE
        cv.drawLine(cx - gh, TH - m + 8f, cx + gh, TH - m + 8f, q)
        q.strokeWidth = 7f; q.color = 0xFF22D3EE.toInt()
        cv.drawLine(cx - gh, TH - m + 8f, cx + gh, TH - m + 8f, q)
        return bmp
    }

    private fun plainMallet(s: Float, lightC: Int, base: Int, dark: Int): Bitmap {
        val r = MR * s
        val size = (r * 3.7f).toInt().coerceAtLeast(4)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        val q = Paint(Paint.ANTI_ALIAS_FLAG)
        val x = size / 2f; val y = size / 2f
        val rgb = base and 0x00FFFFFF
        q.shader = RadialGradient(x, y, r * 1.8f, rgb or 0x66000000, rgb, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r * 1.8f, q)
        q.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, lightC, base, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r, q)
        q.shader = null
        q.color = dark
        cv.drawCircle(x, y, r * 0.52f, q)
        q.shader = RadialGradient(x - r * 0.12f, y - r * 0.12f, r * 0.5f, lightC, base, Shader.TileMode.CLAMP)
        cv.drawCircle(x, y, r * 0.4f, q)
        return bmp
    }

    private fun rebuild(s: Float) {
        if (tableIdx >= 0) {
            if (tableSrc == null) {
                tableSrc = try {
                    context.assets.open("tables/t$tableIdx.jpg").use { BitmapFactory.decodeStream(it) }
                } catch (ex: Exception) { null }
            }
            val src = tableSrc
            tableBmp = if (src != null)
                Bitmap.createScaledBitmap(src, (TW * s).toInt().coerceAtLeast(2), (TH * s).toInt().coerceAtLeast(2), true)
            else null
        } else {
            tableBmp = defaultTable(s)
        }
        puckBmp = puckSprite(s)
        meBmp = if (mySkin >= 0) skinSprite(mySkin, s, 0xFF22D3EE.toInt())
        else plainMallet(s, 0xFFA5F3FC.toInt(), 0xFF22D3EE.toInt(), 0xFF0E7490.toInt())
        oppBmp = if (oppSkin >= 0) skinSprite(oppSkin, s, 0xFFF472B6.toInt())
        else plainMallet(s, 0xFFFBCFE8.toInt(), 0xFFF472B6.toInt(), 0xFF9D2F68.toInt())
    }

    private fun sprite(c: Canvas, b: Bitmap?, fx: Float, fy: Float) {
        if (b == null) return
        c.drawBitmap(b, X(fx) - b.width / 2f, Y(fy) - b.height / 2f, null)
    }

    private fun pill(c: Canvas, s: String, cx: Float, y: Float, ts: Float, color: Int, sets: Int) {
        p.textSize = ts
        p.textAlign = Paint.Align.CENTER
        val tw = p.measureText(s)
        val pad = ts * 0.6f
        val tc = cx - ts * 1.1f
        p.style = Paint.Style.FILL
        p.color = 0x33FFFFFF
        c.drawRoundRect(tc - tw / 2 - pad, y - ts * 1.05f, tc + tw / 2 + pad + ts * 2.4f, y + ts * 0.45f, ts, ts, p)
        p.color = color
        c.drawText(s, tc, y, p)
        for (i in 0 until 2) {
            val px = tc + tw / 2 + pad + ts * 0.6f + i * ts * 0.9f
            p.color = if (i < sets) 0xFFFBBF24.toInt() else 0x55FFFFFF
            c.drawCircle(px, y - ts * 0.3f, ts * 0.3f, p)
        }
    }

    private fun badge(c: Canvas, t: String, x: Float, y: Float, ts: Float, align: Paint.Align) {
        p.textSize = ts
        p.textAlign = align
        val tw = p.measureText(t)
        val pad = ts * 0.5f
        val left = when (align) {
            Paint.Align.LEFT -> x - pad
            Paint.Align.RIGHT -> x - tw - pad
            else -> x - tw / 2 - pad
        }
        p.style = Paint.Style.FILL
        p.color = 0x99000000.toInt()
        c.drawRoundRect(left, y - ts, left + tw + 2 * pad, y + ts * 0.4f, ts * 0.5f, ts * 0.5f, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawText(t, x, y, p)
    }

    private fun drawGame(c: Canvas) {
        val w = c.width.toFloat(); val h = c.height.toFloat()
        val s = min(w / TW, h * 0.9f / TH)
        if (s != lastS) { lastS = s; rebuild(s) }
        scale = s
        ox = (w - TW * s) / 2 + TABLE_M * s
        oy = (h - TH * s) / 2 + TABLE_M * s
        val L = ox; val T = oy; val R = ox + FW * s; val B = oy + FH * s
        val cx = (L + R) / 2; val cy = (T + B) / 2
        val tl = ox - TABLE_M * s; val tt = oy - TABLE_M * s
        val tb = tl + TW * s; val tbot = tt + TH * s

        c.drawColor(0xFF050813.toInt())
        p.style = Paint.Style.FILL
        val tbmp = tableBmp
        if (tbmp != null) c.drawBitmap(tbmp, tl, tt, null)
        else { p.color = 0xFF0C1A2E.toInt(); c.drawRect(tl, tt, tb, tbot, p) }

        p.textAlign = Paint.Align.CENTER
        p.textSize = 190f * s
        p.color = if (light) 0x22000000 else 0x22FFFFFF
        c.drawText("${e.pts[1 - me]}", cx, T + FH * s * 0.27f + 66f * s, p)
        c.drawText("${e.pts[me]}", cx, T + FH * s * 0.75f + 66f * s, p)

        val trc = if (light) 0x00334155 else 0x00FFFFFF
        if (fx) for (i in 9 downTo 1) {
            val a = ((1f - i / 10f) * 70f).toInt()
            p.color = (a shl 24) or trc
            c.drawCircle(X(trX[i]), Y(trY[i]), PR * s * (1f - i * 0.07f), p)
        }
        sprite(c, puckBmp, e.px, e.py)
        if (role == LOCAL) {
            sprite(c, oppBmp, e.m1x, e.m1y)
            sprite(c, meBmp, e.m0x, e.m0y)
        } else {
            sprite(c, oppBmp, e.m0x, e.m0y)
            sprite(c, meBmp, tx, ty)
        }

        for (q in parts) {
            val a = (min(1f, q.life) * 255).toInt()
            p.color = (a shl 24) or (q.color and 0x00FFFFFF)
            c.drawCircle(X(q.x), Y(q.y), 5f * s * min(1f, q.life) + 2f, p)
        }

        val ts = max(28f, w * 0.045f)
        pill(c, oppName, cx, max(ts + 10f, tt * 0.62f), ts, 0xFFF472B6.toInt(), e.sets[1 - me])
        pill(c, myName, cx, h - max(14f, (h - tbot) * 0.32f), ts, 0xFF22D3EE.toInt(), e.sets[me])
        badge(c, "ست ${e.setNo} از 3", L + 14f * s, cy - 18f * s, ts * 0.7f, Paint.Align.LEFT)
        val t = e.timeLeft.toInt()
        if (t != lastSec) { lastSec = t; secText = "%d:%02d".format(t / 60, t % 60) }
        badge(c, if (e.timed) secText else "تا $PTS_WIN", R - 14f * s, cy - 18f * s, ts * 0.7f, Paint.Align.RIGHT)
        p.textAlign = Paint.Align.CENTER

        val won = (if (e.sets[0] >= SETS_WIN) 0 else 1) == me
        fun nameOf(i: Int) = if (i == me) myName else oppName
        val lines: List<String> = when (e.phase) {
            Engine.WAIT -> listOf(if (e.lastScorer == me) "گل زدی! ⚽" else "گل خوردی!")
            Engine.BREAK -> listOf("پایان ست ${e.setNo}", "برنده: ${nameOf(e.setWinner)}", "${e.pts[me]} - ${e.pts[1 - me]}")
            Engine.OVER -> listOfNotNull(
                if (won) winText else loseText,
                "برنده: ${nameOf(if (won) me else 1 - me)}", "ست‌ها: ${e.sets[me]} - ${e.sets[1 - me]}",
                (if (won) coinsWin else coinsLose).let { g -> if (g > 0) "🪙 +$g سکه" else null },
                "برای بازگشت لمس کنید"
            )
            else -> if (e.timed && e.timeLeft <= 0f) listOf("گل طلایی!") else emptyList()
        }
        if (lines.isNotEmpty()) {
            val dim = e.phase == Engine.BREAK || e.phase == Engine.OVER
            if (dim) {
                rect.set(L + 24f * s, cy - 200f * s, R - 24f * s, cy + 200f * s)
                p.style = Paint.Style.FILL; p.color = 0xE60A1226.toInt()
                c.drawRoundRect(rect, 28f * s, 28f * s, p)
                p.style = Paint.Style.STROKE; p.strokeWidth = 3f * s; p.color = 0xFF22D3EE.toInt()
                c.drawRoundRect(rect, 28f * s, 28f * s, p)
                p.style = Paint.Style.FILL
            }
            var y = cy - (lines.size - 1) * ts * 0.7f
            for ((i, line) in lines.withIndex()) {
                p.textSize = if (i == 0) ts * 1.6f else ts
                // text on a light table needs a dark backing when there is no panel
                p.color = if (i == 0) 0xFFFFFFFF.toInt() else 0xFFE2E8F0.toInt()
                if (!dim) {
                    val tw = p.measureText(line)
                    val pad = ts * 0.6f
                    val old = p.color
                    p.color = 0xAA000000.toInt()
                    c.drawRoundRect(cx - tw / 2 - pad, y - ts * 1.5f, cx + tw / 2 + pad, y + ts * 0.5f, ts, ts, p)
                    p.color = old
                }
                p.isFakeBoldText = i == 0
                c.drawText(line, cx, y, p)
                y += ts * 1.4f
            }
            p.isFakeBoldText = false
        }
    }
}
