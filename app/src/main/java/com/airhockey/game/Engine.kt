package com.airhockey.game

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

const val FW = 600f
const val FH = 1100f
const val PR = 26f
const val MR = 54f
const val GOAL_W = 220f
const val EV_HIT = 1
const val EV_WALL = 2
const val EV_GOAL0 = 4
const val EV_GOAL1 = 8
const val EV_SET = 16
const val EV_MATCH = 32
const val PTS_WIN = 13
const val SETS_WIN = 2

/** aiLevel: 0..2 robot, -1 remote human (host side), -2 render-only (guest side) */
class Engine(val timed: Boolean, val setSeconds: Int, val aiLevel: Int) {
    companion object {
        const val PLAY = 0
        const val WAIT = 1
        const val BREAK = 2
        const val OVER = 3
        private val AI_SPEED = floatArrayOf(380f, 680f, 1050f)
    }

    var px = FW / 2; var py = FH / 2; var pvx = 0f; var pvy = 0f
    var m0x = FW / 2; var m0y = FH - 120f; var m0vx = 0f; var m0vy = 0f
    var m1x = FW / 2; var m1y = 120f; var m1vx = 0f; var m1vy = 0f
    val pts = IntArray(2)
    val sets = IntArray(2)
    var setNo = 1
    var phase = PLAY
    var timeLeft = if (timed) setSeconds.toFloat() else 0f
    var lastScorer = 0
    var setWinner = 0
    var evAccum = 0
    private var wait = 0f
    private var sudden = false
    private var hitCd = 0f
    private var wallCd = 0f
    private var aiTx = FW / 2
    private var aiTy = 110f
    private var aiTimer = 0f

    fun update(dt0: Float, in0x: Float, in0y: Float, in1x: Float, in1y: Float): Int {
        val dt = min(dt0, 0.033f)
        if (dt <= 0f || phase == OVER) return 0
        var ev = 0
        hitCd -= dt
        wallCd -= dt
        moveMallet(0, in0x, in0y, dt, 3500f)
        if (aiLevel >= 0) {
            aiThink(dt)
            moveMallet(1, aiTx, aiTy, dt, AI_SPEED[aiLevel])
        } else if (in1x.isFinite() && in1y.isFinite()) {
            moveMallet(1, in1x, in1y, dt, 3500f)
        } else {
            m1vx = 0f; m1vy = 0f
        }
        when (phase) {
            PLAY -> {
                if (timed && timeLeft > 0f) timeLeft = max(0f, timeLeft - dt)
                ev = ev or physics(dt)
                if (phase == PLAY && timed && timeLeft <= 0f && !sudden) {
                    if (pts[0] != pts[1]) ev = ev or endSet(if (pts[0] > pts[1]) 0 else 1) else sudden = true
                }
            }
            WAIT -> { wait -= dt; if (wait <= 0f) phase = PLAY }
            BREAK -> { wait -= dt; if (wait <= 0f) nextSet() }
        }
        evAccum = evAccum or ev
        return ev
    }

    private fun moveMallet(i: Int, tx0: Float, ty0: Float, dt: Float, speed: Float) {
        val minY = if (i == 0) FH / 2 + MR else MR
        val maxY = if (i == 0) FH - MR else FH / 2 - MR
        val tx = tx0.coerceIn(MR, FW - MR)
        val ty = ty0.coerceIn(minY, maxY)
        val cx = if (i == 0) m0x else m1x
        val cy = if (i == 0) m0y else m1y
        var dx = tx - cx
        var dy = ty - cy
        val d = sqrt(dx * dx + dy * dy)
        val maxMove = speed * dt
        if (d > maxMove && d > 0f) { dx *= maxMove / d; dy *= maxMove / d }
        var vx = dx / dt
        var vy = dy / dt
        val sp = sqrt(vx * vx + vy * vy)
        if (sp > 2800f) { vx *= 2800f / sp; vy *= 2800f / sp }
        if (i == 0) { m0x = cx + dx; m0y = cy + dy; m0vx = vx; m0vy = vy }
        else { m1x = cx + dx; m1y = cy + dy; m1vx = vx; m1vy = vy }
    }

    private fun wallHit(): Int {
        if (wallCd > 0f) return 0
        wallCd = 0.06f
        return EV_WALL
    }

    private fun physics(dt: Float): Int {
        var ev = 0
        val n = 4
        val h = dt / n
        for (i in 0 until n) {
            px += pvx * h
            py += pvy * h
            if (px < PR) { if (abs(pvx) > 90f) ev = ev or wallHit(); px = PR; pvx = abs(pvx) * 0.95f }
            else if (px > FW - PR) { if (abs(pvx) > 90f) ev = ev or wallHit(); px = FW - PR; pvx = -abs(pvx) * 0.95f }
            val open = abs(px - FW / 2) < GOAL_W / 2 - 6f
            if (py < PR && !open) { if (abs(pvy) > 90f) ev = ev or wallHit(); py = PR; pvy = abs(pvy) * 0.95f }
            else if (py > FH - PR && !open) { if (abs(pvy) > 90f) ev = ev or wallHit(); py = FH - PR; pvy = -abs(pvy) * 0.95f }
            if (py < -PR) return ev or goal(0)
            if (py > FH + PR) return ev or goal(1)
            ev = ev or collide(m0x, m0y, m0vx, m0vy)
            ev = ev or collide(m1x, m1y, m1vx, m1vy)
        }
        val f = max(0f, 1f - 0.4f * dt)
        pvx *= f; pvy *= f
        val sp = sqrt(pvx * pvx + pvy * pvy)
        if (sp > 1700f) { pvx *= 1700f / sp; pvy *= 1700f / sp }
        return ev
    }

    private fun collide(mx: Float, my: Float, mvx: Float, mvy: Float): Int {
        val dx = px - mx
        val dy = py - my
        val r = MR + PR
        val d2 = dx * dx + dy * dy
        if (d2 >= r * r) return 0
        val d = sqrt(d2)
        val nx: Float
        val ny: Float
        if (d < 0.001f) { nx = 0f; ny = if (my > FH / 2) -1f else 1f } else { nx = dx / d; ny = dy / d }
        px = mx + nx * r
        py = my + ny * r
        val rel = (pvx - mvx) * nx + (pvy - mvy) * ny
        if (rel < 0f) {
            pvx -= 1.9f * rel * nx
            pvy -= 1.9f * rel * ny
            if (-rel > 140f && hitCd <= 0f) { hitCd = 0.07f; return EV_HIT }
        }
        return 0
    }

    private fun goal(scorer: Int): Int {
        var ev = if (scorer == 0) EV_GOAL0 else EV_GOAL1
        pts[scorer]++
        lastScorer = scorer
        pvx = 0f; pvy = 0f
        val win = (!timed && pts[scorer] >= PTS_WIN) || (timed && sudden)
        if (win) {
            ev = ev or endSet(scorer)
        } else {
            px = FW / 2
            py = if (scorer == 0) FH * 0.32f else FH * 0.68f
            phase = WAIT
            wait = 1.3f
        }
        return ev
    }

    private fun endSet(w: Int): Int {
        sets[w]++
        setWinner = w
        px = FW / 2; py = FH / 2; pvx = 0f; pvy = 0f
        return if (sets[w] >= SETS_WIN) { phase = OVER; EV_SET or EV_MATCH }
        else { phase = BREAK; wait = 3.5f; EV_SET }
    }

    private fun nextSet() {
        pts[0] = 0; pts[1] = 0
        setNo++
        timeLeft = if (timed) setSeconds.toFloat() else 0f
        sudden = false
        phase = PLAY
    }

    private fun aiThink(dt: Float) {
        aiTimer -= dt
        if (aiTimer > 0f) return
        aiTimer = when (aiLevel) { 0 -> 0.22f; 1 -> 0.08f; else -> 0f }
        val err = when (aiLevel) { 0 -> 70f; 1 -> 22f; else -> 3f }
        val rnd = (Math.random().toFloat() - 0.5f) * 2f * err
        if (py < FH / 2) {
            if (m1y < py - 4f) {
                aiTx = px + rnd; aiTy = py + 8f
            } else {
                val side = if (m1x < px) -1f else 1f
                aiTx = px + side * (MR + PR + 14f)
                aiTy = max(MR, py - (MR + PR + 24f))
            }
        } else {
            var x = px
            if (aiLevel >= 1 && pvy < -40f) {
                val t = (py - 110f) / -pvy
                x = px + pvx * t
                var k = 0
                while ((x < PR || x > FW - PR) && k < 4) {
                    x = if (x < PR) 2 * PR - x else 2 * (FW - PR) - x
                    k++
                }
            }
            val w = when (aiLevel) { 0 -> 0.5f; 1 -> 0.85f; else -> 1f }
            aiTx = FW / 2 + (x - FW / 2) * w + rnd
            aiTy = 110f
        }
    }

    /** guest side: follow host state with prediction + smoothing (independent of packet rate) */
    fun apply(s: Snap, age: Float, dt: Float) {
        val k = 1f - exp(-dt * 30f)
        fun sm(c: Float, t: Float) = if (abs(t - c) > 160f) t else c + (t - c) * k
        px = sm(px, s.px + s.pvx * age); py = sm(py, s.py + s.pvy * age)
        m0x = sm(m0x, s.m0x + s.m0vx * age); m0y = sm(m0y, s.m0y + s.m0vy * age)
        m1x = s.m1x; m1y = s.m1y
        pts[0] = s.pts0; pts[1] = s.pts1
        sets[0] = s.sets0; sets[1] = s.sets1
        setNo = s.setNo; phase = s.phase
        lastScorer = s.lastScorer; setWinner = s.setWinner
        timeLeft = s.timeLeft
    }
}
