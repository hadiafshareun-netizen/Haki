package com.airhockey.game

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class MainActivity : Activity() {
    private val BG = 0xFF0B1220.toInt()
    private val ACC = 0xFF22D3EE.toInt()
    private lateinit var store: Store
    private lateinit var sfx: Sfx
    private val ui = Handler(Looper.getMainLooper())
    private var game: GameView? = null
    private var link: Link? = null
    private var server: BluetoothServerSocket? = null
    private var pendingSocket: BluetoothSocket? = null
    private var adapter: BluetoothAdapter? = null
    private var pending: (() -> Unit)? = null
    private var receiver: BroadcastReceiver? = null
    @Volatile private var cancelled = false
    private var inMenu = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        store = Store(this)
        sfx = Sfx(this)
        showMenu()
    }

    // ---------- small UI helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun tv(text: String, size: Float, color: Int) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10); bottomMargin = dp(6) }
    }

    private fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 18f; setTextColor(Color.WHITE); isAllCaps = false
        background = GradientDrawable().apply { setColor(0xFF1E3A5F.toInt()); cornerRadius = dp(14).toFloat() }
        setPadding(dp(12), dp(14), dp(12), dp(14))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(12) }
        setOnClickListener { onClick() }
    }

    private fun setScreen(views: List<View>) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(24), dp(32), dp(24), dp(24)); layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        views.forEach { col.addView(it) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); isFillViewport = true; addView(col) })
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun choose(title: String, items: Array<String>, cb: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setItems(items) { _, i -> cb(i) }.show()
    }

    // ---------- screens ----------
    private fun showMenu() {
        stopEverything()
        inMenu = true
        window.decorView.systemUiVisibility = 0
        val name = EditText(this).apply {
            setText(store.name); hint = "نام شما"; gravity = Gravity.CENTER; textSize = 20f
            setTextColor(Color.WHITE); setHintTextColor(0x88FFFFFF.toInt()); maxLines = 1
            inputType = InputType.TYPE_CLASS_TEXT
            filters = arrayOf(InputFilter.LengthFilter(16))
        }
        fun nm(): String { val n = name.text.toString().trim().ifEmpty { "بازیکن" }; store.name = n; return n }
        setScreen(listOf(
            tv("🏒 هاکی روی میز", 34f, ACC),
            tv("🪙 ${store.coins} سکه   |   برد ${store.wins}   |   باخت ${store.losses}", 16f, Color.WHITE),
            name,
            btn("🤖 بازی با ربات") { robotSetup(nm()) },
            btn("📲 بازی دو نفره با بلوتوث") { btMenu(nm()) },
            btn("📊 امتیازها و تاریخچه") { nm(); showStats() }
        ))
    }

    private fun showStats() {
        inMenu = false
        val h = store.history()
        setScreen(listOf(
            tv("📊 امتیازها", 28f, ACC),
            tv("🪙 ${store.coins} سکه\nبرد ${store.wins}   |   باخت ${store.losses}", 18f, Color.WHITE),
            tv(if (h.isEmpty()) "هنوز بازی‌ای ثبت نشده" else h.joinToString("\n\n"), 14f, 0xFFCBD5E1.toInt()),
            btn("بازگشت") { showMenu() }
        ))
    }

    private fun chooseMode(done: (Boolean, Int) -> Unit) {
        choose("نوع بازی", arrayOf("سه ست ۱۳ امتیازی", "سه ست زمانی")) { i ->
            if (i == 0) done(false, 0)
            else choose("زمان هر ست", arrayOf("۱ دقیقه", "۲ دقیقه", "۳ دقیقه", "۵ دقیقه")) { j ->
                done(true, intArrayOf(60, 120, 180, 300)[j])
            }
        }
    }

    private fun robotSetup(my: String) {
        choose("سطح ربات", arrayOf("آسان", "متوسط", "سخت")) { lvl ->
            chooseMode { timed, secs -> startGame(Engine(timed, secs, lvl), GameView.LOCAL, null, my, "ربات") }
        }
    }

    private fun btMenu(my: String) {
        inMenu = false
        setScreen(listOf(
            tv("📲 بازی بلوتوثی", 28f, ACC),
            tv("یک نفر «میزبان» می‌شود و نوع بازی و زمان را تعیین می‌کند؛ نفر دوم «پیوستن» را می‌زند.\nبرنده 5 سکه و بازنده 1 سکه می‌گیرد.", 15f, Color.WHITE),
            btn("👑 میزبان (مدیر بازی)") { btHost(my) },
            btn("🔗 پیوستن به بازی") { btJoin(my) },
            btn("بازگشت") { showMenu() }
        ))
    }

    private fun showWaiting(msg: String) {
        inMenu = false
        setScreen(listOf(tv(msg, 18f, Color.WHITE), ProgressBar(this), btn("انصراف") { showMenu() }))
    }

    // ---------- bluetooth ----------
    private fun withBt(action: () -> Unit) {
        val ad = getSystemService(BluetoothManager::class.java)?.adapter
        adapter = ad
        if (ad == null) { toast("این دستگاه بلوتوث ندارد"); return }
        val perms = if (Build.VERSION.SDK_INT >= 31)
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            pending = { withBt(action) }
            requestPermissions(perms, 7)
            return
        }
        if (!ad.isEnabled) {
            pending = action
            startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 8)
            return
        }
        action()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<out String>, res: IntArray) {
        super.onRequestPermissionsResult(code, perms, res)
        val a = pending; pending = null
        if (res.isNotEmpty() && res.all { it == PackageManager.PERMISSION_GRANTED }) a?.invoke()
        else toast("برای بازی بلوتوثی باید مجوز بلوتوث را بدهید")
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == 8) {
            val a = pending; pending = null
            if (adapter?.isEnabled == true) a?.invoke() else toast("بلوتوث روشن نشد")
        }
    }

    private fun btHost(my: String) {
        chooseMode { timed, secs ->
            withBt {
                val ad = adapter ?: return@withBt
                showWaiting("در انتظار اتصال بازیکن دوم…\n\nنام بلوتوث شما: ${ad.name}\nدر گوشی دوم «پیوستن به بازی» را بزنید.")
                cancelled = false
                try {
                    startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                        .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
                } catch (ignored: Exception) {}
                Thread {
                    var l: Link? = null
                    var opp = ""
                    try {
                        val ss = ad.listenUsingRfcommWithServiceRecord("AirHockey", APP_UUID)
                        server = ss
                        val s = ss.accept()
                        try { ss.close() } catch (ignored: Exception) {}
                        l = Link(s)
                        opp = l.hostHandshake(my, timed, secs)
                    } catch (ignored: Exception) {
                        l?.close(); l = null
                    }
                    val fl = l; val fo = opp
                    ui.post {
                        if (cancelled) { fl?.close() }
                        else if (fl == null) { toast("اتصال برقرار نشد"); showMenu() }
                        else startGame(Engine(timed, secs, -1), GameView.LOCAL, fl, my, fo)
                    }
                }.start()
            }
        }
    }

    private fun btJoin(my: String) {
        withBt {
            val ad = adapter ?: return@withBt
            inMenu = false
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val seen = LinkedHashMap<String, BluetoothDevice>()
            fun refresh() {
                box.removeAllViews()
                for ((addr, d) in seen) box.addView(btn("${d.name ?: "ناشناس"}\n$addr") { connectTo(d, my) })
            }
            ad.bondedDevices?.forEach { seen[it.address] = it }
            refresh()
            val r = object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.action == BluetoothDevice.ACTION_FOUND) {
                        val d: BluetoothDevice? = if (Build.VERSION.SDK_INT >= 33)
                            i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        if (d != null) { seen[d.address] = d; refresh() }
                    }
                }
            }
            receiver = r
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, IntentFilter(BluetoothDevice.ACTION_FOUND), Context.RECEIVER_EXPORTED)
            else registerReceiver(r, IntentFilter(BluetoothDevice.ACTION_FOUND))
            try { ad.startDiscovery() } catch (ignored: Exception) {}
            setScreen(listOf(
                tv("🔗 دستگاه میزبان را انتخاب کنید", 22f, ACC),
                tv("اگر دستگاه در لیست نیست، چند ثانیه صبر کنید تا جستجو پیدایش کند.", 14f, Color.WHITE),
                box,
                btn("بازگشت") { showMenu() }
            ))
        }
    }

    private fun connectTo(d: BluetoothDevice, my: String) {
        stopDiscovery()
        showWaiting("در حال اتصال به ${d.name ?: d.address} …\nاگر درخواست جفت‌شدن (Pairing) آمد، تأیید کنید.")
        cancelled = false
        Thread {
            var l: Link? = null
            var info: Triple<String, Boolean, Int>? = null
            var attempt = 0
            while (!cancelled && attempt < 3 && info == null) {
                attempt++
                try {
                    adapter?.cancelDiscovery()
                    val s = d.createRfcommSocketToServiceRecord(APP_UUID)
                    pendingSocket = s
                    s.connect()
                    l = Link(s)
                    info = l.guestHandshake(my)
                } catch (ignored: Exception) {
                    try { pendingSocket?.close() } catch (ignored: Exception) {}
                    l = null
                    try { Thread.sleep(700) } catch (ignored: Exception) {}
                }
            }
            val fl = l; val fi = info
            ui.post {
                if (cancelled) { fl?.close() }
                else if (fl == null || fi == null) {
                    toast("اتصال برقرار نشد. مطمئن شوید گوشی مقابل «میزبان» شده و بلوتوث روشن است.")
                    showMenu()
                } else startGame(Engine(fi.second, fi.third, -2), GameView.GUEST, fl, my, fi.first)
            }
        }.start()
    }

    private fun stopDiscovery() {
        try { adapter?.cancelDiscovery() } catch (ignored: Exception) {}
        receiver?.let { try { unregisterReceiver(it) } catch (ignored: Exception) {} }
        receiver = null
    }

    private fun stopEverything() {
        cancelled = true
        stopDiscovery()
        try { server?.close() } catch (ignored: Exception) {}
        server = null
        try { pendingSocket?.close() } catch (ignored: Exception) {}
        pendingSocket = null
    }

    // ---------- game ----------
    private fun startGame(e: Engine, role: Int, l: Link?, my: String, opp: String) {
        stopDiscovery()
        inMenu = false
        link = l
        l?.startReader()
        val gv = GameView(this, e, role, l, sfx, my, opp, l != null,
            { won, ms, os, log -> store.addMatch(opp, won, ms, os, log, l != null, if (l == null) 0 else if (won) 5 else 1) },
            { endGame() })
        game = gv
        setContentView(gv)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }

    private fun endGame() {
        game?.stop(); game = null
        val l = link; link = null
        l?.close()
        showMenu()
    }

    override fun onBackPressed() {
        when {
            game != null -> AlertDialog.Builder(this).setMessage("از بازی خارج می‌شوید؟ (امتیازی ثبت نمی‌شود)")
                .setPositiveButton("بله") { _, _ -> endGame() }.setNegativeButton("خیر", null).show()
            inMenu -> super.onBackPressed()
            else -> showMenu()
        }
    }

    override fun onPause() {
        super.onPause()
        if (game != null && link != null) endGame()
    }

    override fun onDestroy() {
        super.onDestroy()
        stopEverything()
        game?.stop()
        link?.close()
        sfx.release()
    }
}
