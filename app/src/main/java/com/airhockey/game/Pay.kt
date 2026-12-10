package com.airhockey.game

import android.os.Handler
import android.os.Looper
import androidx.activity.ComponentActivity
import ir.cafebazaar.poolakey.Connection
import ir.cafebazaar.poolakey.Payment
import ir.cafebazaar.poolakey.config.PaymentConfiguration
import ir.cafebazaar.poolakey.config.SecurityCheck
import ir.cafebazaar.poolakey.request.PurchaseRequest

/** Cafe Bazaar in-app purchases (Poolakey). Purchases are verified with the RSA key before anything is granted. */
class Pay(private val act: ComponentActivity, private val store: Store) {
    private var payment: Payment? = null
    private var conn: Connection? = null
    private var ready = false
    private val main = Handler(Looper.getMainLooper())

    fun available(): Boolean = Billing.RSA_KEY.isNotEmpty()

    private fun connect(onOk: () -> Unit, onFail: (String) -> Unit) {
        if (ready && payment != null) { onOk(); return }
        try { conn?.disconnect() } catch (ex: Exception) { }
        val p = Payment(
            context = act,
            config = PaymentConfiguration(localSecurityCheck = SecurityCheck.Enable(rsaPublicKey = Billing.RSA_KEY))
        )
        payment = p
        conn = p.connect {
            connectionSucceed {
                ready = true
                main.post { onOk() }
            }
            connectionFailed {
                main.post { onFail("اتصال به کافه‌بازار ممکن نشد. برنامه‌ی کافه‌بازار باید نصب و به‌روز باشد.") }
            }
            disconnected { ready = false }
        }
    }

    fun buy(productId: String, done: (Boolean, String) -> Unit) {
        connect({
            val p = payment
            if (p == null) {
                done(false, "خطا در اتصال")
            } else {
                p.purchaseProduct(
                    registry = act.activityResultRegistry,
                    request = PurchaseRequest(productId = productId, payload = "ah")
                ) {
                    failedToBeginFlow { done(false, "شروع پرداخت ممکن نشد") }
                    purchaseCanceled { done(false, "پرداخت لغو شد") }
                    purchaseFailed { done(false, "پرداخت ناموفق بود") }
                    purchaseSucceed { entity -> grant(entity.productId, entity.purchaseToken, false, done) }
                }
            }
        }, { msg -> done(false, msg) })
    }

    /** gives the purchased item; coins are credited only after the purchase is consumed (so it can never be granted twice) */
    private fun grant(productId: String, token: String, restoring: Boolean, done: (Boolean, String) -> Unit) {
        val p = payment
        if (p == null) { done(false, "خطا"); return }
        if (productId.startsWith("coins_")) {
            val n = productId.removePrefix("coins_").toIntOrNull()
            val pack = CoinPacks.list.firstOrNull { it.coins == n }
            if (pack == null) { done(false, "محصول ناشناخته"); return }
            p.consumeProduct(purchaseToken = token) {
                consumeSucceed {
                    store.addCoins(pack.coins)
                    done(true, "${pack.coins} سکه اضافه شد 🎉")
                }
                consumeFailed { done(false, "ثبت خرید کامل نشد؛ از «بازیابی خریدها» استفاده کن") }
            }
        } else if (productId.startsWith("table_")) {
            val i = productId.removePrefix("table_").toIntOrNull() ?: -1
            if (i in 0 until Tables.list.size) {
                if (!store.ownsTable(i)) { if (restoring) store.restoreTable(i) else store.grantTable(i) }
                done(true, "میز باز شد 🎉")
            } else done(false, "محصول ناشناخته")
        } else if (productId.startsWith("skin_")) {
            val i = productId.removePrefix("skin_").toIntOrNull() ?: -1
            if (i in 0 until Skins.list.size) {
                if (!store.ownsSkin(i)) { if (restoring) store.restoreSkin(i) else store.grantSkin(i) }
                done(true, "دسته باز شد 🎉")
            } else done(false, "محصول ناشناخته")
        } else {
            done(false, "محصول ناشناخته")
        }
    }

    fun restore(done: (String) -> Unit) {
        if (!available()) { done("پرداخت هنوز راه‌اندازی نشده است"); return }
        connect({
            val p = payment
            if (p == null) {
                done("خطا در اتصال")
            } else {
                p.getPurchasedProducts {
                    querySucceed { list ->
                        for (item in list) grant(item.productId, item.purchaseToken, true) { _, _ -> }
                        main.post { done("خریدها بازیابی شد") }
                    }
                    queryFailed { main.post { done("بازیابی ناموفق بود") } }
                }
            }
        }, { msg -> done(msg) })
    }

    fun close() {
        try { conn?.disconnect() } catch (ex: Exception) { }
    }
}
