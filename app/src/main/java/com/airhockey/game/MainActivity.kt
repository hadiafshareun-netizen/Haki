package com.airhockey.game

import android.Manifest
import android.annotation.SuppressLint
import androidx.activity.ComponentActivity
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
import android.content.pm.Signature
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

@Suppress("DEPRECATION")
@SuppressLint("MissingPermission")
class MainActivity : ComponentActivity() {
    private val C_WHITE = Color.WHITE
    private val C_MUTED = 0xFFB6C2E2.toInt()
    private val C_CYAN = 0xFF22D3EE.toInt()
    private val C_BLUE = 0xFF2563EB.toInt()
    private val C_PINK = 0xFFF472B6.toInt()
    private val C_VIOLET = 0xFF7C3AED.toInt()
    private val C_GREEN = 0xFF10B981.toInt()
    private val C_TEAL = 0xFF0D9488.toInt()
    private val C_AMBER = 0xFFF59E0B.toInt()
    private val C_ORANGE = 0xFFEA580C.toInt()
    private val C_RED = 0xFFEF4444.toInt()
    private val C_ROSE = 0xFFBE123C.toInt()
    private val C_GOLD = 0xFFFBBF24.toInt()
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private class Opt(val icon: String, val title: String, val sub: String, val c1: Int, val c2: Int)

    private lateinit var store: Store
    private lateinit var sfx: Sfx
    private lateinit var pay: Pay
    private var lastShop: (() -> Unit)? = null
    private val ui = Handler(Looper.getMainLooper())
    private var game: GameView? = null
    private var link: Link? = null
    private var servers: List<BluetoothServerSocket> = emptyList()
    private var pendingSocket: BluetoothSocket? = null
    private var adapter: BluetoothAdapter? = null
    private var pending: (() -> Unit)? = null
    private var receiver: BroadcastReceiver? = null
    @Volatile private var cancelled = false
    private var scanToken = 0
    private var inMenu = true

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (!integrityOk()) {
            toast("این نسخه رسمی نیست؛ برنامه را از منبع اصلی نصب کن")
            finish()
            return
        }
        store = Store(this)
        sfx = Sfx(this)
        pay = Pay(this, store)
        sfx.soundOn = store.soundOn
        sfx.vibeOn = store.vibeOn
        showMenu()
        if (store.tampered) toast("اطلاعات امتیاز از بیرون دستکاری شده بود و صفر شد")
    }

    /** only the signature check is kept (anti-debug tricks look like malware to some scanners) */
    private fun integrityOk(): Boolean = certOk()

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized && !integrityOk()) finish()
    }

    /** the APK must be signed with our own key (blocks re-packaged / modified copies) */
    private fun certOk(): Boolean {
        try {
            val installer = if (Build.VERSION.SDK_INT >= 30) packageManager.getInstallSourceInfo(packageName).installingPackageName
            else packageManager.getInstallerPackageName(packageName)
            if (installer == "com.farsitel.bazaar") return true
        } catch (ex: Exception) { }
        val expected = BuildConfig.CERT_A + BuildConfig.CERT_B
        if (expected.isEmpty()) return true
        return try {
            val sigs: Array<Signature>? = if (Build.VERSION.SDK_INT >= 28) {
                val si = packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo
                if (si == null) null else if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            } else {
                packageManager.getPackageInfo(packageName, PackageManager.GET_SIGNATURES).signatures
            }
            if (sigs == null || sigs.isEmpty()) false
            else sigs.any { sg ->
                MessageDigest.getInstance("SHA-256").digest(sg.toByteArray()).joinToString("") { b -> "%02x".format(b) } == expected
            }
        } catch (ex: Exception) {
            true
        }
    }

    // ---------- UI building blocks ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun rr(color: Int, r: Int = 16, stroke: Int = 0): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(r).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun gradBg(c1: Int, c2: Int, r: Int = 20): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(c1, c2)).apply { cornerRadius = dp(r).toFloat() }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false, center: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            if (center) gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
        }

    private fun press(v: View, onClick: () -> Unit) {
        v.isClickable = true
        v.setOnTouchListener { view, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> view.animate().scaleX(1f).scaleY(1f).setDuration(120).start()
            }
            false
        }
        v.setOnClickListener { onClick() }
    }

    private fun card(icon: String, title: String, sub: String, c1: Int, c2: Int, onClick: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = gradBg(c1, c2, 22)
            setPadding(dp(18), dp(16), dp(18), dp(16))
            elevation = dp(6).toFloat()
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(14) }
        }
        val ic = TextView(this).apply {
            text = icon
            textSize = 34f
            setPadding(0, 0, dp(14), 0)
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(title, 19f, C_WHITE, bold = true))
        if (sub.isNotEmpty()) col.addView(label(sub, 13f, 0xCCFFFFFF.toInt()))
        box.addView(ic)
        box.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        press(box, onClick)
        return box
    }

    private fun ghostButton(t: String, onClick: () -> Unit): View {
        val v = label(t, 16f, C_CYAN, bold = true, center = true)
        v.background = rr(0x11FFFFFF, 18, C_CYAN)
        v.setPadding(dp(12), dp(13), dp(12), dp(13))
        (v.layoutParams as LinearLayout.LayoutParams).topMargin = dp(20)
        press(v, onClick)
        return v
    }

    private fun chip(icon: String, value: String, c: Int): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = rr(0x22FFFFFF, 16, c)
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), 0, dp(4), 0) }
        }
        box.addView(label(icon, 22f, C_WHITE, center = true))
        box.addView(label(value, 18f, c, bold = true, center = true))
        return box
    }

    private fun row(vararg views: View): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(18) }
        }
        for (v in views) r.addView(v)
        return r
    }

    private fun setScreen(views: List<View>) {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(22), dp(48), dp(22), dp(28))
        }
        for (v in views) col.addView(v)
        val sv = ScrollView(this).apply {
            isFillViewport = true
            addView(col)
        }
        val root = FrameLayout(this)
        root.filterTouchesWhenObscured = true
        root.addView(FxBackground(this), FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(sv, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(root)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun optionScreen(title: String, sub: String, opts: List<Opt>, back: (() -> Unit)?, pick: (Int) -> Unit) {
        inMenu = false
        val v = ArrayList<View>()
        v.add(label(title, 28f, C_WHITE, bold = true, center = true))
        if (sub.isNotEmpty()) v.add(label(sub, 15f, C_MUTED, center = true))
        opts.forEachIndexed { i, o -> v.add(card(o.icon, o.title, o.sub, o.c1, o.c2) { pick(i) }) }
        if (back != null) v.add(ghostButton("بازگشت", back))
        setScreen(v)
    }

    private fun showWaiting(msg: String, extra: View? = null) {
        inMenu = false
        val v = ArrayList<View>()
        v.add(label("📡", 46f, C_WHITE, center = true))
        v.add(label(msg, 17f, C_WHITE, center = true).apply { setLineSpacing(0f, 1.25f) })
        if (extra != null) v.add(extra)
        v.add(ProgressBar(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { topMargin = dp(14) }
        })
        v.add(ghostButton("انصراف") { showMenu() })
        setScreen(v)
    }

    // ---------- screens ----------
    private fun field(hint: String, text: String, pin: Boolean = false, max: Int = 24): EditText = EditText(this).apply {
        setText(text)
        this.hint = hint
        gravity = Gravity.CENTER
        textSize = 18f
        setTextColor(Color.WHITE)
        setHintTextColor(0x88FFFFFF.toInt())
        maxLines = 1
        inputType = if (pin) (InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD) else InputType.TYPE_CLASS_TEXT
        filters = arrayOf(InputFilter.LengthFilter(max))
        background = rr(0x22FFFFFF, 18, 0x44FFFFFF)
        setPadding(dp(16), dp(12), dp(16), dp(12))
        layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) }
    }

    private fun versionName(): String = try { packageManager.getPackageInfo(packageName, 0).versionName ?: "" } catch (ex: Exception) { "" }

    private fun showMenu() {
        stopEverything()
        inMenu = true
        window.decorView.systemUiVisibility = 0
        val name = field("نام شما", store.name, false, 16)
        (name.layoutParams as LinearLayout.LayoutParams).topMargin = dp(18)
        fun nm(): String {
            val n = name.text.toString().trim().ifEmpty { "بازیکن" }
            store.name = n
            return n
        }
        val gear = label("⚙️ تنظیمات", 14f, C_CYAN, bold = true, center = true)
        gear.background = rr(0x22FFFFFF, 14, C_CYAN)
        gear.setPadding(dp(14), dp(8), dp(14), dp(8))
        gear.layoutParams = LinearLayout.LayoutParams(WRAP, WRAP).apply { gravity = Gravity.END }
        press(gear) { nm(); showSettings() }
        val title = label("ایر هاکی بلوتوثی", 34f, C_WHITE, bold = true, center = true)
        title.setShadowLayer(dp(12).toFloat(), 0f, 0f, C_CYAN)
        (title.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        val sub = label("BLUETOOTH AIR HOCKEY", 12f, C_PINK, bold = true, center = true)
        sub.letterSpacing = 0.35f
        setScreen(listOf(
            gear,
            title,
            sub,
            row(chip("🪙", "${store.coins}", C_GOLD), chip("🏆", "${store.wins}", C_GREEN), chip("💔", "${store.losses}", C_RED)),
            name,
            card("🤖", "بازی با ربات", "سه سطح؛ با برد سکه بگیر", C_CYAN, C_BLUE) { robotSetup(nm()) },
            card("📲", "بازی دو نفره با بلوتوث", "بدون اینترنت، با بارکد یا لیست دستگاه", C_PINK, C_VIOLET) { btMenu(nm()) },
            card("🪙", "خرید سکه", "۱,۰۰۰ سکه ۱۰,۰۰۰ تومان؛ ۲,۵۰۰ سکه ۲۰,۰۰۰ تومان", C_GOLD, C_ORANGE) { nm(); showCoinShop() },
            card("🎨", "انتخاب میز", "میزها را با سکه یا کافه‌بازار بگیر", C_GREEN, C_TEAL) { nm(); showTables() },
            card("🥏", "انتخاب دسته", "${Skins.list.size} دسته‌ی شماره‌دار", C_VIOLET, C_BLUE) { nm(); showSkins() },
            card("📊", "امتیازها و تاریخچه", "فقط بازی‌های بلوتوثی ثبت می‌شود", C_AMBER, C_ORANGE) { nm(); showStats() },
            label("نسخه ${versionName()}", 12f, C_MUTED, center = true).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(18) }
        ))
    }

    private fun showStats() {
        inMenu = false
        val v = ArrayList<View>()
        v.add(label("📊 امتیازها", 28f, C_WHITE, bold = true, center = true))
        v.add(label("بازی با ربات در جدول ثبت نمی‌شود", 13f, C_MUTED, center = true))
        v.add(row(chip("🪙", "${store.coins}", C_GOLD), chip("🏆", "${store.wins}", C_GREEN), chip("💔", "${store.losses}", C_RED)))
        v.add(card("🧹", "حذف یک باخت از جدول", "${Billing.REMOVE_LOSS_COST} 🪙", C_AMBER, C_ORANGE) {
            if (store.losses <= 0) toast("باختی برای حذف نیست")
            else confirmBuy("یک باخت با ${Billing.REMOVE_LOSS_COST} سکه حذف شود؟", "حذف") {
                if (store.removeLoss()) toast("یک باخت حذف شد") else toast("سکه‌ی کافی نداری")
                showStats()
            }
        })
        val h = store.history()
        if (h.isEmpty()) v.add(label("هنوز بازی بلوتوثی‌ای ثبت نشده", 15f, C_MUTED, center = true))
        for (line in h) {
            val t = label(line, 13f, C_MUTED)
            t.background = rr(0x22FFFFFF, 14, 0x22FFFFFF)
            t.setPadding(dp(14), dp(10), dp(14), dp(10))
            (t.layoutParams as LinearLayout.LayoutParams).topMargin = dp(8)
            v.add(t)
        }
        v.add(ghostButton("بازگشت") { showMenu() })
        setScreen(v)
    }

    private fun priceText(coins: Int, toman: Int, bonus: Int): String =
        if (coins > 0) "$coins 🪙"
        else "%,d تومان".format(toman) + if (bonus > 0) " + هدیه $bonus 🪙" else ""

    private fun shopCard(asset: String?, w: Int, h: Int, title: String, price: String, owned: Boolean, sel: Boolean, onClick: () -> Unit): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = rr(0x22FFFFFF, 20, if (sel) C_CYAN else 0x33FFFFFF)
            setPadding(dp(12), dp(10), dp(14), dp(10))
            layoutParams = LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) }
        }
        val img = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            layoutParams = LinearLayout.LayoutParams(dp(w), dp(h)).apply { marginEnd = dp(14) }
            if (asset != null) {
                try {
                    this@MainActivity.assets.open(asset).use { setImageBitmap(BitmapFactory.decodeStream(it)) }
                } catch (ex: Exception) { }
            } else {
                background = rr(0xFF14305A.toInt(), 12, C_CYAN)
            }
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label(title, 16f, C_WHITE, bold = true))
        col.addView(label(if (owned) "✔ مال شماست" else price, 13f, if (owned) C_GREEN else C_GOLD))
        box.addView(img)
        box.addView(col, LinearLayout.LayoutParams(0, WRAP, 1f))
        if (sel) box.addView(label("انتخاب‌شده", 12f, C_CYAN, bold = true).apply { layoutParams = LinearLayout.LayoutParams(WRAP, WRAP) })
        press(box, onClick)
        return box
    }

    private fun confirmBuy(msg: String, okText: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setMessage(msg)
            .setPositiveButton(okText) { _, _ -> ok() }
            .setNegativeButton("انصراف", null).show()
    }

    private fun paidInfo(id: String) {
        if (!pay.available()) { toast("پرداخت هنوز راه‌اندازی نشده است"); return }
        toast("در حال اتصال به کافه‌بازار…")
        pay.buy(id) { ok, msg -> runOnUiThread { toast(msg); if (ok) lastShop?.invoke() } }
    }

    private fun tableClick(i: Int) {
        if (i == -1 || store.ownsTable(i)) { store.table = i; showTables(); return }
        val t = Tables.list[i]
        if (t.coins > 0) {
            confirmBuy("«${t.name}» با ${t.coins} سکه خریداری شود؟ (سکه‌ی تو: ${store.coins})", "خرید") {
                if (store.buyTable(i)) { store.table = i; toast("خریداری شد 🎉") } else toast("سکه‌ی کافی نداری")
                showTables()
            }
        } else paidInfo(Billing.tableId(i))
    }

    private fun skinClick(i: Int) {
        if (i == -1 || store.ownsSkin(i)) { store.skin = i; showSkins(); return }
        val t = Skins.list[i]
        if (t.coins > 0) {
            confirmBuy("«${t.name}» با ${t.coins} سکه خریداری شود؟ (سکه‌ی تو: ${store.coins})", "خرید") {
                if (store.buySkin(i)) { store.skin = i; toast("خریداری شد 🎉") } else toast("سکه‌ی کافی نداری")
                showSkins()
            }
        } else paidInfo(Billing.skinId(i))
    }

    private fun showTables() {
        inMenu = false
        lastShop = { showTables() }
        val v = ArrayList<View>()
        v.add(label("🎨 انتخاب میز", 28f, C_WHITE, bold = true, center = true))
        v.add(label("سکه‌ی تو: ${store.coins} 🪙", 15f, C_GOLD, bold = true, center = true))
        v.add(shopCard(null, 64, 104, "میز پیش‌فرض", "رایگان", true, store.table == -1) { tableClick(-1) })
        for (i in Tables.list.indices) {
            val t = Tables.list[i]
            v.add(shopCard("tables/t${i}_s.jpg", 64, 104, t.name, priceText(t.coins, t.toman, t.bonus),
                store.ownsTable(i), store.table == i) { tableClick(i) })
        }
        v.add(ghostButton("بازگشت") { showMenu() })
        setScreen(v)
    }


    private fun showSkins() {
        inMenu = false
        lastShop = { showSkins() }
        val v = ArrayList<View>()
        v.add(label("🥏 انتخاب دسته", 28f, C_WHITE, bold = true, center = true))
        v.add(label("سکه‌ی تو: ${store.coins} 🪙", 15f, C_GOLD, bold = true, center = true))
        v.add(shopCard(null, 72, 72, "دسته‌ی پیش‌فرض", "رایگان", true, store.skin == -1) { skinClick(-1) })
        for (i in Skins.list.indices) {
            val t = Skins.list[i]
            v.add(shopCard("mallets/m$i.png", 72, 72, t.name, priceText(t.coins, t.toman, t.bonus),
                store.ownsSkin(i), store.skin == i) { skinClick(i) })
        }
        v.add(ghostButton("🪙 خرید سکه") { showCoinShop() })
        v.add(ghostButton("بازگشت") { showMenu() })
        setScreen(v)
    }

    private fun showCoinShop() {
        inMenu = false
        lastShop = { showCoinShop() }
        val v = ArrayList<View>()
        v.add(label("🪙 خرید سکه", 28f, C_WHITE, bold = true, center = true))
        v.add(label("سکه‌ی تو: ${store.coins} 🪙", 15f, C_GOLD, bold = true, center = true))
        v.add(label("هر چند بار که بخواهی می‌توانی بخری", 14f, C_MUTED, center = true))
        for (p in CoinPacks.list) {
            v.add(card("🪙", "%,d سکه".format(p.coins), "%,d تومان".format(p.toman), C_GOLD, C_ORANGE) {
                paidInfo(Billing.coinsId(p.coins))
            })
        }
        v.add(ghostButton("🔄 بازیابی خریدها") { pay.restore { m -> runOnUiThread { toast(m); showCoinShop() } } })
        v.add(ghostButton("بازگشت") { showMenu() })
        setScreen(v)
    }

    private fun toggle(icon: String, title: String, on: Boolean, set: (Boolean) -> Unit): View =
        card(icon, title, if (on) "روشن" else "خاموش", if (on) C_GREEN else C_ROSE, if (on) C_TEAL else C_RED) {
            set(!on)
            showSettings()
        }

    private fun showSettings() {
        inMenu = false
        setScreen(listOf(
            label("⚙️ تنظیمات", 28f, C_WHITE, bold = true, center = true),
            toggle("🔊", "صدای بازی", store.soundOn) { store.soundOn = it; sfx.soundOn = it },
            toggle("📳", "ویبره", store.vibeOn) { store.vibeOn = it; sfx.vibeOn = it },
            toggle("✨", "جلوه‌ها (دنباله‌ی توپ و جرقه‌ی گل)", store.fxOn) { store.fxOn = it },
            card("🔄", "بازیابی خریدها", "بعد از نصب دوباره یا عوض کردن گوشی", C_VIOLET, C_BLUE) {
                pay.restore { m -> runOnUiThread { toast(m) } }
            },
            ghostButton("بازگشت") { showMenu() }
        ))
    }

    private fun modeScreen(sub: String, back: () -> Unit, done: (Boolean, Int) -> Unit) {
        optionScreen("نوع بازی", sub, listOf(
            Opt("🏆", "سه ست ۱۳ امتیازی", "هر ست تا ۱۳ امتیاز؛ برنده دو ست", C_CYAN, C_BLUE),
            Opt("⏱️", "سه ست زمانی", "زمان هر ست را انتخاب می‌کنید", C_PINK, C_VIOLET)
        ), back) { i ->
            if (i == 0) done(false, 0)
            else optionScreen("زمان هر ست", "بعد از پایان زمان، امتیاز بیشتر برنده ست است", listOf(
                Opt("⚡", "۱ دقیقه", "بازی سریع", C_GREEN, C_TEAL),
                Opt("⏱️", "۲ دقیقه", "", C_CYAN, C_BLUE),
                Opt("🕒", "۳ دقیقه", "", C_AMBER, C_ORANGE),
                Opt("🐢", "۵ دقیقه", "بازی طولانی", C_PINK, C_VIOLET)
            ), { modeScreen(sub, back, done) }) { j -> done(true, intArrayOf(60, 120, 180, 300)[j]) }
        }
    }

    private fun robotReward(lvl: Int, timed: Boolean, secs: Int): Int {
        val mult = intArrayOf(1, 2, 5)[lvl]
        return if (!timed || secs == 300) 3 * mult else 0
    }

    private fun robotSetup(my: String) {
        optionScreen("سطح ربات", "با برد سکه بگیر: ست ۱۳تایی یا زمانی ۵ دقیقه‌ای", listOf(
            Opt("😊", "آسان", "برای شروع؛ پاداش برد: ۳ 🪙", C_GREEN, C_TEAL),
            Opt("😎", "متوسط", "رقابتی؛ پاداش برد: ۶ 🪙", C_AMBER, C_ORANGE),
            Opt("🔥", "سخت", "حرفه‌ای؛ پاداش برد: ۱۵ 🪙", C_RED, C_ROSE)
        ), { showMenu() }) { lvl ->
            modeScreen("", { robotSetup(my) }) { timed, secs ->
                val os = (0 until Skins.list.size).filter { it != store.skin }.random()
                startGame(Engine(timed, secs, lvl), GameView.LOCAL, null, my, "ربات", os, robotReward(lvl, timed, secs), 0)
            }
        }
    }

    private fun btMenu(my: String) {
        optionScreen("بازی بلوتوثی", "برنده ۵ سکه، بازنده ۲ سکه 🪙", listOf(
            Opt("👑", "میزبان (مدیر بازی)", "بارکد نمایش داده می‌شود؛ بعد از اتصال نوع بازی را انتخاب می‌کنی", C_CYAN, C_BLUE),
            Opt("📷", "پیوستن با اسکن بارکد", "بارکد گوشی میزبان را اسکن کن", C_PINK, C_VIOLET),
            Opt("🔎", "پیوستن از لیست دستگاه‌ها", "اگر اسکن بارکد نشد", C_AMBER, C_ORANGE)
        ), { showMenu() }) { i ->
            when (i) {
                0 -> btHost(my)
                1 -> btScan(my)
                else -> btJoin(my)
            }
        }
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

    private fun devOf(i: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)

    private fun registerFound(r: BroadcastReceiver) {
        receiver = r
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(r, IntentFilter(BluetoothDevice.ACTION_FOUND), Context.RECEIVER_EXPORTED)
        else registerReceiver(r, IntentFilter(BluetoothDevice.ACTION_FOUND))
    }

    // host: shows QR, waits for a guest, then lets the host choose the game mode
    private fun btHost(my: String) {
        withBt {
            val ad = adapter ?: return@withBt
            val session = UUID.randomUUID()
            val code = (100000 + SecureRandom().nextInt(900000)).toString()
            cancelled = false
            val devName = ad.name ?: "Android"
            val qr = makeQr("AHK2|$session|$code|$devName")
            val img = ImageView(this).apply {
                if (qr != null) setImageBitmap(qr)
                background = rr(0xFFFFFFFF.toInt(), 18)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                layoutParams = LinearLayout.LayoutParams(dp(250), dp(250)).apply { topMargin = dp(16); bottomMargin = dp(8) }
            }
            val extra = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(MATCH, WRAP)
            }
            extra.addView(img)
            extra.addView(label("کد اتصال: $code", 28f, C_GOLD, bold = true, center = true))
            showWaiting("در انتظار بازیکن دوم…\nگوشی دوم «پیوستن با اسکن بارکد» را بزند، یا از لیست دستگاه‌ها وصل شود و این کد را وارد کند.\n\nنام بلوتوث: $devName", extra)
            try {
                startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                    .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 60))
            } catch (ex: Exception) { }
            startAccept(ad, my, listOf(APP_UUID, session), code)
        }
    }

    private fun startAccept(ad: BluetoothAdapter, my: String, uuids: List<UUID>, code: String) {
        val list = ArrayList<BluetoothServerSocket>()
        for (u in uuids) {
            try { list.add(ad.listenUsingRfcommWithServiceRecord("AirHockey", u)) } catch (ex: Exception) { }
        }
        servers = list
        if (list.isEmpty()) { toast("بلوتوث آماده نشد"); showMenu(); return }
        val mySkin = store.skin
        val done = AtomicBoolean(false)
        val bad = AtomicInteger(0)
        val ended = AtomicInteger(0)
        for (ss in list) {
            Thread {
                var l: Link? = null
                var opp = ""
                var oppSkin = 0
                try {
                    while (!done.get() && bad.get() < 5) {
                        val s = ss.accept()
                        val nl = Link(s)
                        nl.watchdog(8000)
                        try {
                            val info = nl.hostHandshake(my, mySkin, code)
                            if (done.compareAndSet(false, true)) {
                                nl.markReady()
                                for (o in list) { try { o.close() } catch (ex: Exception) { } }
                                l = nl
                                opp = info.first
                                oppSkin = info.second
                            } else {
                                nl.close()
                            }
                        } catch (ex: Exception) {
                            nl.close()
                            bad.incrementAndGet()
                        }
                        if (l != null) break
                    }
                } catch (ex: Exception) { }
                if (l == null && bad.get() >= 5) {
                    for (o in list) { try { o.close() } catch (ex: Exception) { } }
                }
                val fl = l
                val fo = opp
                val fs = oppSkin
                if (fl != null) {
                    ui.post { if (cancelled) fl.close() else showHostConfig(fl, my, fo, fs) }
                } else if (!done.get() && ended.incrementAndGet() >= list.size) {
                    ui.post { if (!cancelled) { toast("اتصال برقرار نشد یا کد اشتباه بود"); showMenu() } }
                }
            }.start()
        }
    }

    private fun showHostConfig(l: Link, my: String, opp: String, oppSkin: Int) {
        link = l
        modeScreen("✅ $opp وصل شد. نوع بازی را انتخاب کن", { showMenu() }) { timed, secs ->
            showWaiting("در حال شروع بازی…")
            Thread {
                var ok = true
                try { l.sendConfig(timed, secs) } catch (ex: Exception) { ok = false }
                val fok = ok
                ui.post {
                    if (fok) startGame(Engine(timed, secs, -1), GameView.LOCAL, l, my, opp, oppSkin, 5, 2)
                    else { toast("ارتباط قطع شد"); showMenu() }
                }
            }.start()
        }
    }

    private fun btScan(my: String) {
        withBt {
            try {
                val opts = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                GmsBarcodeScanning.getClient(this, opts).startScan()
                    .addOnSuccessListener { b -> handleQr(b.rawValue ?: "", my) }
                    .addOnFailureListener { toast("اسکن انجام نشد. از «لیست دستگاه‌ها» استفاده کنید.") }
            } catch (ex: Exception) {
                toast("اسکنر در این گوشی در دسترس نیست. از «لیست دستگاه‌ها» استفاده کنید.")
            }
        }
    }

    private fun parseUuid(s: String): UUID? = try { UUID.fromString(s) } catch (ex: Exception) { null }

    private fun handleQr(raw: String, my: String) {
        val parts = raw.split("|", limit = 4)
        val uuid = if (parts.size == 4 && parts[0] == "AHK2") parseUuid(parts[1]) else null
        val code = if (parts.size == 4) parts[2] else ""
        if (uuid == null || code.length != 6 || !code.all { it.isDigit() }) { toast("این بارکد مربوط به بازی نیست"); return }
        findAndConnect(parts[3], uuid, code, my)
    }

    private fun findAndConnect(hostName: String, uuid: UUID, code: String, my: String) {
        val ad = adapter ?: return
        stopDiscovery()
        showWaiting("در حال جستجوی «$hostName» …\nمیزبان باید صفحه‌ی بارکد را باز نگه دارد.")
        cancelled = false
        val token = scanToken
        val tried = AtomicBoolean(false)
        fun tryDevice(d: BluetoothDevice) {
            if (tried.compareAndSet(false, true)) {
                stopDiscovery()
                connectTo(d, my, uuid, code)
            }
        }
        val known = ad.bondedDevices?.firstOrNull { it.name == hostName }
        if (known != null) { tryDevice(known); return }
        registerFound(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action == BluetoothDevice.ACTION_FOUND) {
                    val d = devOf(i) ?: return
                    val n = i.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: d.name
                    if (n == hostName) tryDevice(d)
                }
            }
        })
        try { ad.startDiscovery() } catch (ex: Exception) { }
        ui.postDelayed({
            if (token == scanToken && !tried.get() && !cancelled) {
                toast("میزبان پیدا نشد. مطمئن شو او بارکد را نمایش می‌دهد و بلوتوثش روشن است.")
                showMenu()
            }
        }, 30000)
    }

    // guest: choose from the device list
    private fun btJoin(my: String) {
        withBt {
            val ad = adapter ?: return@withBt
            inMenu = false
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val seen = LinkedHashMap<String, BluetoothDevice>()
            fun refresh() {
                box.removeAllViews()
                for ((addr, d) in seen) {
                    box.addView(card("📱", d.name ?: "ناشناس", addr, C_CYAN, C_BLUE) { askCode(d, my) })
                }
            }
            ad.bondedDevices?.forEach { seen[it.address] = it }
            refresh()
            registerFound(object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    if (i.action == BluetoothDevice.ACTION_FOUND) {
                        val d = devOf(i)
                        if (d != null) { seen[d.address] = d; refresh() }
                    }
                }
            })
            try { ad.startDiscovery() } catch (ex: Exception) { }
            setScreen(listOf(
                label("🔎 دستگاه میزبان را انتخاب کنید", 22f, C_WHITE, bold = true, center = true),
                label("اگر دستگاه در لیست نیست، چند ثانیه صبر کنید تا جستجو پیدایش کند.", 14f, C_MUTED, center = true),
                box,
                ghostButton("بازگشت") { showMenu() }
            ))
        }
    }

    private fun askCode(d: BluetoothDevice, my: String) {
        stopDiscovery()
        inMenu = false
        val code = field("کد ۶ رقمی روی گوشی میزبان", "", true, 6)
        setScreen(listOf(
            label("🔐 کد اتصال", 26f, C_WHITE, bold = true, center = true),
            label("کدی را که روی صفحه‌ی گوشی میزبان است وارد کن.", 14f, C_MUTED, center = true),
            code,
            card("🔗", "اتصال", "", C_CYAN, C_BLUE) {
                val c = code.text.toString()
                if (c.length != 6) toast("کد باید ۶ رقم باشد") else connectTo(d, my, APP_UUID, c)
            },
            ghostButton("بازگشت") { btJoin(my) }
        ))
    }

    private fun connectTo(d: BluetoothDevice, my: String, uuid: UUID, code: String) {
        stopDiscovery()
        showWaiting("در حال اتصال به ${d.name ?: d.address} …\nاگر درخواست جفت‌شدن (Pairing) آمد، تأیید کنید.")
        cancelled = false
        val mySkin = store.skin
        Thread {
            var l: Link? = null
            var hostName = ""
            var hostSkin = 0
            var attempt = 0
            while (!cancelled && attempt < 3 && l == null) {
                attempt++
                try {
                    adapter?.cancelDiscovery()
                    val sk = d.createRfcommSocketToServiceRecord(uuid)
                    pendingSocket = sk
                    sk.connect()
                    val nl = Link(sk)
                    nl.watchdog(8000)
                    val info = nl.guestHandshake(my, mySkin, code)
                    nl.markReady()
                    hostName = info.first
                    hostSkin = info.second
                    l = nl
                } catch (ex: Exception) {
                    try { pendingSocket?.close() } catch (e2: Exception) { }
                    try { Thread.sleep(700) } catch (e2: Exception) { }
                }
            }
            val fl = l
            val fh = hostName
            val fs = hostSkin
            if (fl == null) {
                ui.post {
                    if (!cancelled) {
                        toast("اتصال برقرار نشد. مطمئن شوید گوشی مقابل «میزبان» شده و بلوتوث روشن است.")
                        showMenu()
                    }
                }
                return@Thread
            }
            ui.post { if (!cancelled) showWaiting("✅ به $fh وصل شدی\nمنتظر انتخاب نوع بازی توسط میزبان…") }
            var cfg: Pair<Boolean, Int>? = null
            try { cfg = fl.readConfig() } catch (ex: Exception) { }
            val fc = cfg
            ui.post {
                if (cancelled) fl.close()
                else if (fc == null) { fl.close(); toast("ارتباط با میزبان قطع شد (کد اشتباه است؟)"); showMenu() }
                else startGame(Engine(fc.first, fc.second, -2), GameView.GUEST, fl, my, fh, fs, 5, 2)
            }
        }.start()
    }

    private fun stopDiscovery() {
        try { adapter?.cancelDiscovery() } catch (ex: Exception) { }
        receiver?.let { try { unregisterReceiver(it) } catch (ex: Exception) { } }
        receiver = null
    }

    private fun stopEverything() {
        cancelled = true
        scanToken++
        stopDiscovery()
        for (s in servers) { try { s.close() } catch (ex: Exception) { } }
        servers = emptyList()
        try { pendingSocket?.close() } catch (ex: Exception) { }
        pendingSocket = null
        if (game == null) { link?.close(); link = null }
    }

    // ---------- game ----------
    private fun startGame(e: Engine, role: Int, l: Link?, my: String, opp: String, oppSkin: Int, coinsWin: Int, coinsLose: Int) {
        if (!integrityOk()) { toast("این نسخه رسمی نیست"); finish(); return }
        stopDiscovery()
        inMenu = false
        link = l
        l?.startReader(role == GameView.LOCAL)
        sfx.soundOn = store.soundOn
        sfx.vibeOn = store.vibeOn
        val gv = GameView(this, e, role, l, sfx, my, opp, coinsWin, coinsLose, store.fxOn, store.table, store.skin, oppSkin,
            store.winText, store.loseText,
            { won, ms, os, log ->
                if (l != null) store.addMatch(opp, won, ms, os, log, if (won) coinsWin else coinsLose)
                else if (won && coinsWin > 0) store.addCoins(coinsWin)
            },
            { endGame() })
        gv.filterTouchesWhenObscured = true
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
        if (::sfx.isInitialized) sfx.release()
        if (::pay.isInitialized) pay.close()
    }
}
