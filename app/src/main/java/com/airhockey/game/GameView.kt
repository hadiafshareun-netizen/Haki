package com.airhockey.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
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
    private val btMode: Boolean,
    private val onEnd: (Boolean, Int, Int, List<String>) -> Unit,
    private val onExit: () -> Unit
) : SurfaceView(ctx), SurfaceHolder.Callback {

    companion object { const val LOCAL = 0; const val GUEST = 1 }

    private class Particle(var x: Float, var y: Float, val vx: Float, val vy: Float, var life: Float, val color: Int)

    private val flip = role == GUEST
    private val me = if (flip) 1 else 0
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
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = ((now - last) / 1e9f).coerceAtMost(0.05f)
            last = now
            step(dt)
            val c = try { holder.lockCanvas() } catch (ignored: Exception) { null }
            if (c != null) {
                try { drawGame(c) } finally { try { holder.unlockCanvasAndPost(c) } catch (ignored: Exception) {} }
            }
            val spent = (System.nanoTime() - now) / 1_000_000
            if (spent < 16) try { Thread.sleep(16 - spent) } catch (ignored: Exception) {}
        }
    }

    private fun step(dt: Float) {
        val l = link
        if (role == LOCAL) {
            val ev = e.update(dt, tx, ty, l?.inX ?: Float.NaN, l?.inY ?: Float.NaN)
            handle(ev)
            if (l != null) {
                val pend = e.evAccum
                if (l.sendState(e, pend)) e.evAccum = e.evAccum and pend.inv()
                if (l.closed && e.phase != Engine.OVER) { lost(); return }
            }
        } else if (l != null) {
            l.snap?.let { e.apply(it) }
            handle(l.takeEvents())
            l.sendInput(tx, ty)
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
        val gy = if (topGoal) 20f else FH - 20f
        for (i in 0 until 34) {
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

    private fun mallet(c: Canvas, fx: Float, fy: Float, light: Int, base: Int, dark: Int) {
        val x = X(fx); val y = Y(fy); val r = MR * scale
        val rgb = base and 0x00FFFFFF
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(x, y, r * 1.8f, rgb or 0x66000000, rgb, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 1.8f, p)
        p.shader = RadialGradient(x - r * 0.3f, y - r * 0.3f, r * 1.3f, light, base, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r, p)
        p.shader = null
        p.color = dark
        c.drawCircle(x, y, r * 0.52f, p)
        p.shader = RadialGradient(x - r * 0.12f, y - r * 0.12f, r * 0.5f, light, base, Shader.TileMode.CLAMP)
        c.drawCircle(x, y, r * 0.4f, p)
        p.shader = null
    }

    private fun pill(c: Canvas, s: String, cx: Float, y: Float, ts: Float, color: Int, sets: Int) {
        p.textSize = ts
        p.textAlign = Paint.Align.CENTER
        val tw = p.measureText(s)
        val pad = ts * 0.6f
        val tc = cx - ts * 1.1f
        p.style = Paint.Style.FILL
        p.shader = null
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

    private fun drawGame(c: Canvas) {
        val w = c.width.toFloat(); val h = c.height.toFloat()
        scale = min(w / FW, h * 0.88f / FH)
        ox = (w - FW * scale) / 2; oy = (h - FH * scale) / 2
        val s = scale
        val L = ox; val T = oy; val R = ox + FW * s; val B = oy + FH * s
        val cx = (L + R) / 2; val cy = (T + B) / 2

        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF050813.toInt(), 0xFF0D1633.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = LinearGradient(0f, T, 0f, B, 0xFF14305A.toInt(), 0xFF0A1530.toInt(), Shader.TileMode.CLAMP)
        c.drawRoundRect(L, T, R, B, 28f * s, 28f * s, p)
        p.shader = RadialGradient(cx, cy, 260f * s, 0x3022D3EE, 0x0022D3EE, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, 260f * s, p)
        p.shader = null

        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f * s; p.color = 0x6622D3EE
        c.drawLine(L, cy, R, cy, p)
        c.drawCircle(cx, cy, 90f * s, p)
        val cr = 150f * s
        rect.set(cx - cr, T - cr, cx + cr, T + cr); c.drawArc(rect, 0f, 180f, false, p)
        rect.set(cx - cr, B - cr, cx + cr, B + cr); c.drawArc(rect, 180f, 180f, false, p)
        p.strokeWidth = 16f * s; p.color = 0x3322D3EE
        c.drawRoundRect(L, T, R, B, 28f * s, 28f * s, p)
        p.strokeWidth = 5f * s; p.color = 0xFF22D3EE.toInt()
        c.drawRoundRect(L, T, R, B, 28f * s, 28f * s, p)

        val gh = GOAL_W / 2 * s
        p.style = Paint.Style.FILL; p.color = 0xFF050813.toInt()
        c.drawRect(cx - gh, T - 12f * s, cx + gh, T + 12f * s, p)
        c.drawRect(cx - gh, B - 12f * s, cx + gh, B + 12f * s, p)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 18f * s; p.color = 0x44F472B6
        c.drawLine(cx - gh, T - 8f * s, cx + gh, T - 8f * s, p)
        p.strokeWidth = 7f * s; p.color = 0xFFF472B6.toInt()
        c.drawLine(cx - gh, T - 8f * s, cx + gh, T - 8f * s, p)
        p.strokeWidth = 18f * s; p.color = 0x4422D3EE
        c.drawLine(cx - gh, B + 8f * s, cx + gh, B + 8f * s, p)
        p.strokeWidth = 7f * s; p.color = 0xFF22D3EE.toInt()
        c.drawLine(cx - gh, B + 8f * s, cx + gh, B + 8f * s, p)
        p.strokeCap = Paint.Cap.BUTT

        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER
        p.textSize = 190f * s; p.color = 0x22FFFFFF
        c.drawText("${e.pts[1 - me]}", cx, T + FH * s * 0.27f + 66f * s, p)
        c.drawText("${e.pts[me]}", cx, T + FH * s * 0.75f + 66f * s, p)

        for (i in 9 downTo 1) {
            val a = ((1f - i / 10f) * 70f).toInt()
            p.color = (a shl 24) or 0x00FFFFFF
            c.drawCircle(X(trX[i]), Y(trY[i]), PR * s * (1f - i * 0.07f), p)
        }
        val pxs = X(e.px); val pys = Y(e.py)
        p.shader = RadialGradient(pxs, pys, PR * 2.4f * s, 0x55FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
        c.drawCircle(pxs, pys, PR * 2.4f * s, p)
        p.shader = null
        p.color = 0x55000000
        c.drawCircle(pxs + 3f * s, pys + 4f * s, PR * s, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(pxs, pys, PR * s, p)
        p.color = 0xFF94A3B8.toInt(); c.drawCircle(pxs, pys, PR * 0.62f * s, p)
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(pxs, pys, PR * 0.4f * s, p)

        val oppL = 0xFFFBCFE8.toInt(); val oppB = 0xFFF472B6.toInt(); val oppD = 0xFF9D2F68.toInt()
        val meL = 0xFFA5F3FC.toInt(); val meB = 0xFF22D3EE.toInt(); val meD = 0xFF0E7490.toInt()
        if (role == LOCAL) {
            mallet(c, e.m1x, e.m1y, oppL, oppB, oppD)
            mallet(c, e.m0x, e.m0y, meL, meB, meD)
        } else {
            mallet(c, e.m0x, e.m0y, oppL, oppB, oppD)
            mallet(c, tx, ty, meL, meB, meD)
        }

        p.style = Paint.Style.FILL
        for (q in parts) {
            val a = (min(1f, q.life) * 255).toInt()
            p.color = (a shl 24) or (q.color and 0x00FFFFFF)
            c.drawCircle(X(q.x), Y(q.y), 5f * s * min(1f, q.life) + 2f, p)
        }

        val ts = max(28f, w * 0.045f)
        pill(c, oppName, cx, max(ts + 10f, oy * 0.62f), ts, 0xFFF472B6.toInt(), e.sets[1 - me])
        pill(c, myName, cx, h - max(14f, (h - B) * 0.32f), ts, 0xFF22D3EE.toInt(), e.sets[me])
        p.style = Paint.Style.FILL
        p.textSize = ts * 0.75f; p.color = 0xAAFFFFFF.toInt()
        p.textAlign = Paint.Align.LEFT
        c.drawText("ست ${e.setNo} از 3", L + 10f, cy - 10f * s, p)
        p.textAlign = Paint.Align.RIGHT
        val t = e.timeLeft.toInt()
        c.drawText(if (e.timed) "%d:%02d".format(t / 60, t % 60) else "تا $PTS_WIN", R - 10f, cy - 10f * s, p)
        p.textAlign = Paint.Align.CENTER

        val won = (if (e.sets[0] >= SETS_WIN) 0 else 1) == me
        fun nameOf(i: Int) = if (i == me) myName else oppName
        val lines: List<String> = when (e.phase) {
            Engine.WAIT -> listOf(if (e.lastScorer == me) "گل زدی! ⚽" else "گل خوردی!")
            Engine.BREAK -> listOf("پایان ست ${e.setNo}", "برنده: ${nameOf(e.setWinner)}", "${e.pts[me]} - ${e.pts[1 - me]}")
            Engine.OVER -> listOfNotNull(
                "پایان بازی 🏆", "برنده: ${nameOf(if (won) me else 1 - me)}", "ست‌ها: ${e.sets[me]} - ${e.sets[1 - me]}",
                if (btMode) (if (won) "🪙 +5 سکه" else "🪙 +1 سکه") else null,
                "برای بازگشت لمس کنید"
            )
            else -> if (e.timed && e.timeLeft <= 0f) listOf("گل طلایی!") else emptyList()
        }
        if (lines.isNotEmpty()) {
            if (e.phase == Engine.BREAK || e.phase == Engine.OVER) {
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
                p.color = if (i == 0) 0xFFFFFFFF.toInt() else 0xFFE2E8F0.toInt()
                p.isFakeBoldText = i == 0
                c.drawText(line, cx, y, p)
                y += ts * 1.4f
            }
            p.isFakeBoldText = false
        }
    }
}
