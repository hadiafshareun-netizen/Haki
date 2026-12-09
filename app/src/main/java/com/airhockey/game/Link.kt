package com.airhockey.game

import android.bluetooth.BluetoothSocket
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

val APP_UUID: UUID = UUID.fromString("7c1e2f4a-5b8d-4e3a-9a61-2f0d8c4b1e77")
private const val MAGIC = 0x41484B59
private const val VER = 4

class Snap(
    val px: Float, val py: Float, val m0x: Float, val m0y: Float, val m1x: Float, val m1y: Float,
    val pts0: Int, val pts1: Int, val sets0: Int, val sets1: Int, val setNo: Int,
    val phase: Int, val lastScorer: Int, val setWinner: Int, val timeLeft: Float,
    val pvx: Float, val pvy: Float, val m0vx: Float, val m0vy: Float
)

/** Bluetooth link. Every incoming value is validated/clamped before use. */
class Link(private val socket: BluetoothSocket) {
    private val inp = DataInputStream(BufferedInputStream(socket.inputStream, 512))
    private val outS = socket.outputStream
    private val exec = Executors.newSingleThreadExecutor()
    private val pending = AtomicInteger(0)
    private val lock = Any()
    private var evs = 0

    @Volatile var closed = false
    @Volatile var snap: Snap? = null
    @Volatile var inX = Float.NaN
    @Volatile var inY = Float.NaN

    private fun clean(s: String) = s.filter { !it.isISOControl() }.trim().take(16).ifEmpty { "بازیکن" }

    @Volatile private var ready = false

    /** closes the connection if the hello phase does not finish in time (blocks silent/rogue peers) */
    fun watchdog(ms: Long) {
        Thread {
            try { Thread.sleep(ms) } catch (ex: Exception) { }
            if (!ready) {
                closed = true
                try { socket.close() } catch (ex: Exception) { }
            }
        }.start()
    }

    fun markReady() { ready = true }

    private fun decodeSkin(v: Int): Int = if (v == 0) -1 else (v - 1).coerceIn(0, Skins.list.size - 1)

    private fun sameCode(a: String, b: String): Boolean = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** host: returns (guest name, guest skin); throws if the join code is wrong */
    fun hostHandshake(my: String, skin: Int, code: String): Pair<String, Int> {
        val o = DataOutputStream(outS)
        o.writeByte(1); o.writeInt(MAGIC); o.writeByte(VER); o.writeUTF(my); o.writeByte(skin + 1); o.flush()
        if (inp.readUnsignedByte() != 2 || inp.readInt() != MAGIC) throw IOException("bad hello")
        val name = clean(inp.readUTF())
        val sk = decodeSkin(inp.readUnsignedByte())
        val c = inp.readUTF()
        if (c.length > 12 || !sameCode(c, code)) throw IOException("bad code")
        return Pair(name, sk)
    }

    fun guestHandshake(my: String, skin: Int, code: String): Pair<String, Int> {
        if (inp.readUnsignedByte() != 1 || inp.readInt() != MAGIC || inp.readUnsignedByte() != VER) throw IOException("bad hello")
        val name = clean(inp.readUTF())
        val sk = decodeSkin(inp.readUnsignedByte())
        val o = DataOutputStream(outS)
        o.writeByte(2); o.writeInt(MAGIC); o.writeUTF(my); o.writeByte(skin + 1); o.writeUTF(code); o.flush()
        return Pair(name, sk)
    }

    fun sendConfig(timed: Boolean, secs: Int) {
        val o = DataOutputStream(outS)
        o.writeByte(6); o.writeBoolean(timed); o.writeInt(secs); o.flush()
    }

    fun readConfig(): Pair<Boolean, Int> {
        if (inp.readUnsignedByte() != 6) throw IOException("bad cfg")
        val timed = inp.readBoolean()
        val secs = inp.readInt()
        if (timed && secs !in 30..600) throw IOException("bad cfg")
        return Pair(timed, if (timed) secs else 0)
    }

    fun startReader(isHost: Boolean) {
        Thread {
            try { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_DISPLAY) } catch (ex: Exception) { }
            try {
                while (!closed) {
                    when (inp.readUnsignedByte()) {
                        3 -> {
                            if (isHost) throw IOException("bad packet")
                            val f = FloatArray(10) { inp.readFloat() }
                            val g = IntArray(8) { inp.readUnsignedByte() }
                            val tl = inp.readFloat()
                            val ev = inp.readUnsignedByte()
                            if (f.any { !it.isFinite() } || !tl.isFinite()) throw IOException("bad state")
                            fun cx(v: Float) = v.coerceIn(-100f, FW + 100f)
                            fun cy(v: Float) = v.coerceIn(-100f, FH + 100f)
                            snap = Snap(
                                cx(f[0]), cy(f[1]), cx(f[2]), cy(f[3]), cx(f[4]), cy(f[5]),
                                g[0].coerceAtMost(99), g[1].coerceAtMost(99), g[2].coerceAtMost(2), g[3].coerceAtMost(2),
                                g[4].coerceIn(1, 3), g[5].coerceIn(0, 3), g[6].coerceIn(0, 1), g[7].coerceIn(0, 1),
                                tl.coerceIn(0f, 3600f),
                                f[6].coerceIn(-3000f, 3000f), f[7].coerceIn(-3000f, 3000f), f[8].coerceIn(-5000f, 5000f), f[9].coerceIn(-5000f, 5000f)
                            )
                            synchronized(lock) { evs = evs or ev }
                        }
                        4 -> {
                            if (!isHost) throw IOException("bad packet")
                            val x = inp.readFloat()
                            val y = inp.readFloat()
                            if (x.isFinite() && y.isFinite()) { inX = x.coerceIn(0f, FW); inY = y.coerceIn(0f, FH) }
                        }
                        5 -> break
                        else -> throw IOException("bad packet")
                    }
                }
            } catch (ignored: Exception) {
            } finally {
                closed = true
            }
        }.start()
    }

    fun takeEvents(): Int = synchronized(lock) { val v = evs; evs = 0; v }

    private fun submit(buf: ByteArray): Boolean {
        if (closed || pending.get() >= 2) return false
        pending.incrementAndGet()
        try {
            exec.execute {
                try {
                    synchronized(outS) { outS.write(buf); outS.flush() }
                } catch (ignored: Exception) {
                    closed = true
                } finally {
                    pending.decrementAndGet()
                }
            }
        } catch (ignored: Exception) {
            pending.decrementAndGet(); return false
        }
        return true
    }

    fun sendState(e: Engine, ev: Int): Boolean {
        val b = ByteBuffer.allocate(54)
        b.put(3)
        b.putFloat(e.px).putFloat(e.py).putFloat(e.m0x).putFloat(e.m0y).putFloat(e.m1x).putFloat(e.m1y)
        b.putFloat(e.pvx).putFloat(e.pvy).putFloat(e.m0vx).putFloat(e.m0vy)
        b.put(e.pts[0].toByte()); b.put(e.pts[1].toByte())
        b.put(e.sets[0].toByte()); b.put(e.sets[1].toByte())
        b.put(e.setNo.toByte()); b.put(e.phase.toByte())
        b.put(e.lastScorer.toByte()); b.put(e.setWinner.toByte())
        b.putFloat(e.timeLeft)
        b.put(ev.toByte())
        return submit(b.array())
    }

    fun sendInput(x: Float, y: Float) {
        val b = ByteBuffer.allocate(9)
        b.put(4); b.putFloat(x); b.putFloat(y)
        submit(b.array())
    }

    fun close() {
        val wasClosed = closed
        closed = true
        Thread {
            try { if (!wasClosed) synchronized(outS) { outS.write(5); outS.flush() } } catch (ignored: Exception) {}
            try { socket.close() } catch (ignored: Exception) {}
            try { exec.shutdownNow() } catch (ignored: Exception) {}
        }.start()
    }
}
