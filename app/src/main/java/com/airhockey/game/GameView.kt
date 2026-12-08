package com.airhockey.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.widget.Toast
import kotlin.math.max
import kotlin.math.min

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
    }

    private fun handle(ev: Int) {
        if (ev == 0) return
        if (ev and EV_HIT != 0) sfx.hit()
        if (ev and EV_WALL != 0) sfx.wall()
        val mine = if (me == 0) EV_GOAL0 else EV_GOAL1
        val theirs = if (me == 0) EV_GOAL1 else EV_GOAL0
        if (ev and mine != 0) { sfx.goal(); sfx.vibrate(longArrayOf(0, 150)) }
        else if (ev and theirs != 0) { sfx.goal(); sfx.vibrate(longArrayOf(0, 220, 90, 220)) }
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

    private fun mallet(c: Canvas, fx: Float, fy: Float, col: Int, inner: Int) {
        val x = X(fx); val y = Y(fy)
        p.style = Paint.Style.FILL; p.color = col
        c.drawCircle(x, y, MR * scale, p)
        p.color = inner
        c.drawCircle(x, y, MR * 0.55f * scale, p)
        p.color = 0x55FFFFFF
        c.drawCircle(x - MR * 0.2f * scale, y - MR * 0.2f * scale, MR * 0.15f * scale, p)
    }

    private fun drawGame(c: Canvas) {
        val w = c.width.toFloat(); val h = c.height.toFloat()
        scale = min(w / FW, h * 0.88f / FH)
        ox = (w - FW * scale) / 2; oy = (h - FH * scale) / 2
        val L = ox; val T = oy; val R = ox + FW * scale; val B = oy + FH * scale
        val cx = (L + R) / 2; val cy = (T + B) / 2
        val bg = 0xFF060A12.toInt()
        c.drawColor(bg)
        p.style = Paint.Style.FILL; p.color = 0xFF0C1A2E.toInt()
        c.drawRoundRect(L, T, R, B, 24f * scale, 24f * scale, p)

        p.style = Paint.Style.STROKE; p.strokeWidth = 4f * scale; p.color = 0x6622D3EE
        c.drawLine(L, cy, R, cy, p)
        c.drawCircle(cx, cy, 90f * scale, p)
        val cr = 150f * scale
        rect.set(cx - cr, T - cr, cx + cr, T + cr); c.drawArc(rect, 0f, 180f, false, p)
        rect.set(cx - cr, B - cr, cx + cr, B + cr); c.drawArc(rect, 180f, 180f, false, p)

        p.strokeWidth = 8f * scale; p.color = 0xFF22D3EE.toInt()
        c.drawRoundRect(L, T, R, B, 24f * scale, 24f * scale, p)
        val gh = GOAL_W / 2 * scale
        p.style = Paint.Style.FILL; p.color = bg
        c.drawRect(cx - gh, T - 10f * scale, cx + gh, T + 10f * scale, p)
        c.drawRect(cx - gh, B - 10f * scale, cx + gh, B + 10f * scale, p)
        p.strokeWidth = 10f * scale; p.style = Paint.Style.STROKE
        p.color = 0xFFF472B6.toInt(); c.drawLine(cx - gh, T - 8f * scale, cx + gh, T - 8f * scale, p)
        p.color = 0xFF22D3EE.toInt(); c.drawLine(cx - gh, B + 8f * scale, cx + gh, B + 8f * scale, p)

        // big scores
        p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER
        p.textSize = 170f * scale; p.color = 0x2AFFFFFF
        c.drawText("${e.pts[1 - me]}", cx, T + FH * scale * 0.27f + 60f * scale, p)
        c.drawText("${e.pts[me]}", cx, T + FH * scale * 0.75f + 60f * scale, p)

        // puck
        p.color = 0xFFFFFFFF.toInt(); c.drawCircle(X(e.px), Y(e.py), PR * scale, p)
        p.color = 0xFF334155.toInt(); c.drawCircle(X(e.px), Y(e.py), PR * 0.6f * scale, p)

        // mallets
        if (role == LOCAL) {
            mallet(c, e.m1x, e.m1y, 0xFFF472B6.toInt(), 0xFF9D2F68.toInt())
            mallet(c, e.m0x, e.m0y, 0xFF22D3EE.toInt(), 0xFF0E7490.toInt())
        } else {
            mallet(c, e.m0x, e.m0y, 0xFFF472B6.toInt(), 0xFF9D2F68.toInt())
            mallet(c, tx, ty, 0xFF22D3EE.toInt(), 0xFF0E7490.toInt())
        }

        // HUD
        val ts = max(28f, w * 0.045f)
        p.textSize = ts; p.color = 0xFFF472B6.toInt()
        c.drawText("$oppName  |  ست: ${e.sets[1 - me]}", cx, max(ts + 8f, oy * 0.6f), p)
        p.color = 0xFF22D3EE.toInt()
        c.drawText("$myName  |  ست: ${e.sets[me]}", cx, h - max(10f, (h - B) * 0.35f), p)
        p.textSize = ts * 0.75f; p.color = 0xAAFFFFFF.toInt()
        p.textAlign = Paint.Align.LEFT
        c.drawText("ست ${e.setNo} از 3", L + 10f, cy - 10f * scale, p)
        p.textAlign = Paint.Align.RIGHT
        val t = e.timeLeft.toInt()
        c.drawText(if (e.timed) "%d:%02d".format(t / 60, t % 60) else "تا $PTS_WIN", R - 10f, cy - 10f * scale, p)
        p.textAlign = Paint.Align.CENTER

        // overlay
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
                p.color = 0xCC000000.toInt(); c.drawRect(L, cy - 190f * scale, R, cy + 190f * scale, p)
            }
            var y = cy - (lines.size - 1) * ts * 0.7f
            for ((i, s) in lines.withIndex()) {
                p.textSize = if (i == 0) ts * 1.6f else ts
                p.color = if (i == 0) 0xFFFFFFFF.toInt() else 0xFFE2E8F0.toInt()
                c.drawText(s, cx, y, p)
                y += ts * 1.4f
            }
        }
    }
}
