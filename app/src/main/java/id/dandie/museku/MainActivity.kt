package id.dandie.museku

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import android.widget.ImageView
import androidx.webkit.ProfileStore
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private var ink = Color.parseColor("#17130B")
    private var paper = Color.parseColor("#F3EFE6")
    private var cardBg = Color.parseColor("#FFFDF8")
    private var accent = Color.parseColor("#FF4D00")
    private var moss = Color.parseColor("#3F6212")
    private var muted = Color.parseColor("#6B6252")
    private var lineCol = Color.parseColor("#DDD3BE")

    private lateinit var root: FrameLayout
    private lateinit var content: FrameLayout
    private lateinit var navBar: LinearLayout
    private var tab = "akun"
    private val handler = Handler(Looper.getMainLooper())
    private val webViews = mutableMapOf<String, WebView>()
    private var openSlotId: String? = null
    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private val selectedBroadcast = mutableSetOf<String>()
    private var talkRoomId: String? = null
    private var stokMode = "konten"
    private var akunMode = "akun"
    private var stokQuery = ""

    // ---------- storage ----------
    private val prefs by lazy { getSharedPreferences("museku", MODE_PRIVATE) }
    private fun loadArr(key: String): JSONArray =
        try { JSONArray(prefs.getString(key, "[]")) } catch (e: Exception) { JSONArray() }
    private fun saveArr(key: String, arr: JSONArray) = prefs.edit().putString(key, arr.toString()).apply()
    private fun slots(): JSONArray = loadArr("slots")
    private fun rooms(): JSONArray = loadArr("rooms")
    private fun messages(): JSONArray = loadArr("messages")
    private fun contents(): JSONArray = loadArr("contents")
    private fun skills(): JSONArray = loadArr("skills")
    private fun setting(key: String, def: String = ""): String = prefs.getString(key, def) ?: def
    private fun setSetting(key: String, v: String) = prefs.edit().putString(key, v).apply()
    private fun lang(): String = setting("lang", "id")
    private fun t(id: String, en: String): String = if (lang() == "en") en else id
    private fun now(): Long = System.currentTimeMillis()
    private fun newId(): String = now().toString(36) + (0..9999).random().toString()
    private fun fmtTime(ts: Long): String =
        SimpleDateFormat("dd MMM HH.mm", Locale("id", "ID")).format(Date(ts))

    private fun bumpStat(key: String) {
        val o = try { JSONObject(prefs.getString("stats", "{}")) } catch (e: Exception) { JSONObject() }
        o.put(key, o.optInt(key, 0) + 1)
        prefs.edit().putString("stats", o.toString()).apply()
    }
    private fun stats(): JSONObject =
        try { JSONObject(prefs.getString("stats", "{}")) } catch (e: Exception) { JSONObject() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyThemeColors()
        if (slots().length() == 0) {
            val a = JSONArray()
            a.put(JSONObject().put("id", newId()).put("name", "Akun 1").put("color", "#FF4D00")
                .put("proxy", "").put("status", t("Belum dibuka", "Not opened")).put("created", now()))
            saveArr("slots", a)
        }
        if (rooms().length() == 0) {
            val r = JSONArray()
            r.put(JSONObject().put("id", newId()).put("name", t("Ruangan Utama", "Main Room")).put("division", t("Semua divisi", "All divisions")))
            saveArr("rooms", r)
        }
        root = FrameLayout(this)
        root.setBackgroundColor(paper)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content = FrameLayout(this)
        col.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(cardBg)
            setPadding(dp(6), dp(6), dp(6), dp(10))
        }
        col.addView(navBar, LinearLayout.LayoutParams(-1, -2))
        root.addView(col, FrameLayout.LayoutParams(-1, -1))
        // Perbaikan nembus status bar: konten mulai di bawah status bar dan di atas navigation bar
        WindowCompat.setDecorFitsSystemWindows(window, false)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        ViewCompat.requestApplyInsets(root)
        buildNav()
        showTab("akun")
        startKeepAlive()
        askPinIfSet()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun applyThemeColors() {
        when (setting("theme", "kertas")) {
            "gelap" -> { ink = Color.parseColor("#F3EFE6"); paper = Color.parseColor("#17130B")
                cardBg = Color.parseColor("#241E14"); muted = Color.parseColor("#B8AE99")
                lineCol = Color.parseColor("#3A3222") }
            "moss" -> { paper = Color.parseColor("#EDF2E2"); cardBg = Color.parseColor("#FBFDF6")
                accent = Color.parseColor("#3F6212") }
        }
    }

    private fun askPinIfSet() {
        val pin = setting("pin")
        if (pin.isBlank()) return
        val e = input("PIN MuseKu").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        val wrap = LinearLayout(this).apply { setPadding(dp(20), dp(10), dp(20), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) }
        val dlg = AlertDialog.Builder(this).setTitle(t("Kunci PIN MuseKu", "MuseKu PIN lock")).setView(wrap)
            .setCancelable(false)
            .setPositiveButton(t("Buka", "Unlock"), null).create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (e.text.toString() == pin) dlg.dismiss()
                else toast(t("PIN salah", "Wrong PIN"))
            }
        }
        dlg.show()
    }

    private fun logoView(size: Int = 44): ImageView = ImageView(this).apply {
        setImageResource(R.mipmap.ic_launcher)
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { rightMargin = dp(12) }
    }

    private fun buildNav() {
        navBar.removeAllViews()
        val items = listOf(
            "akun" to t("Akun", "Accounts"),
            "monitor" to "Monitor",
            "talk" to "Talk",
            "broadcast" to "Broadcast",
            "stok" to t("Stok", "Library"),
            "setelan" to t("Setelan", "Settings")
        )
        for ((key, label) in items) {
            val b = Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                typeface = Typeface.create("sans", if (tab == key) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (tab == key) accent else muted)
                background = roundBg(if (tab == key) Color.parseColor("#FFE9DE") else Color.TRANSPARENT, 14)
                setOnClickListener { showTab(key) }
            }
            navBar.addView(b, LinearLayout.LayoutParams(0, dp(46), 1f))
        }
    }

    private fun showTab(key: String) {
        tab = key
        openSlotId = null
        buildNav()
        content.removeAllViews()
        val scroll = ScrollView(this)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(18), dp(16), dp(24))
        }
        scroll.addView(col)
        content.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        when (key) {
            "akun" -> screenAkun(col)
            "monitor" -> screenMonitor(col)
            "talk" -> screenTalk(col)
            "broadcast" -> screenBroadcast(col)
            "stok" -> screenStok(col)
            else -> screenSetelan(col)
        }
    }

    // ---------- ui helpers ----------
    private fun roundBg(color: Int, radius: Int): GradientDrawable =
        GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun tv(text: String, size: Float = 15f, color: Int = ink, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text; textSize = size; setTextColor(color)
            typeface = Typeface.create("sans", if (bold) Typeface.BOLD else Typeface.NORMAL)
            setLineSpacing(0f, 1.15f)
        }

    private fun header(col: LinearLayout, title: String, sub: String) {
        col.addView(tv(title, 26f, ink, true))
        col.addView(tv(sub, 14f, muted).apply { setPadding(0, dp(4), 0, dp(14)) })
    }

    private fun card(col: LinearLayout): LinearLayout {
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundBg(cardBg, 18)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
        col.addView(c, lp)
        return c
    }

    private fun row(parent: LinearLayout): LinearLayout {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        parent.addView(r, LinearLayout.LayoutParams(-1, -2))
        return r
    }

    private fun btn(text: String, primary: Boolean = false, onClick: () -> Unit = {}): Button =
        Button(this).apply {
            this.text = text; textSize = 14f; isAllCaps = false
            typeface = Typeface.create("sans", Typeface.NORMAL)
            setTextColor(if (primary) Color.WHITE else ink)
            background = roundBg(if (primary) accent else Color.parseColor("#EFE7D3"), 14)
            minHeight = dp(44)
            setPadding(dp(14), dp(6), dp(14), dp(6))
            setOnClickListener { onClick() }
        }

    private fun input(hint: String, multi: Boolean = false, value: String = ""): EditText =
        EditText(this).apply {
            this.hint = hint; setText(value); textSize = 15f; setTextColor(ink)
            setHintTextColor(muted)
            background = roundBg(Color.parseColor("#F7F1E2"), 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            if (multi) { minLines = 3; gravity = Gravity.TOP }
            inputType = InputType.TYPE_CLASS_TEXT or
                if (multi) InputType.TYPE_TEXT_FLAG_MULTI_LINE else 0
        }

    private fun avatar(name: String, colorHex: String, size: Int = 48): TextView {
        val c = try { Color.parseColor(colorHex) } catch (e: Exception) { accent }
        return TextView(this).apply {
            text = name.trim().take(1).uppercase().ifBlank { "M" }
            textSize = 19f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            typeface = Typeface.create("sans", Typeface.BOLD)
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) }
            layoutParams = LinearLayout.LayoutParams(dp(size), dp(size)).apply { rightMargin = dp(12) }
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun confirm(title: String, msg: String, ok: () -> Unit) {
        AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton(t("Ya", "Yes")) { _, _ -> ok() }
            .setNegativeButton(t("Batal", "Cancel"), null).show()
    }

    private fun promptText(title: String, hint: String, value: String = "", multi: Boolean = false, ok: (String) -> Unit) {
        val e = input(hint, multi, value)
        val wrap = LinearLayout(this).apply { setPadding(dp(20), dp(10), dp(20), 0); addView(e, LinearLayout.LayoutParams(-1, -2)) }
        AlertDialog.Builder(this).setTitle(title).setView(wrap)
            .setPositiveButton(t("Simpan", "Save")) { _, _ -> ok(e.text.toString().trim()) }
            .setNegativeButton(t("Batal", "Cancel"), null).show()
    }

    // ---------- Akun ----------
    private fun screenAkun(col: LinearLayout) {
        val head = row(col)
        head.addView(logoView(48))
        val ht = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ht.addView(tv("MuseKu", 26f, ink, true))
        ht.addView(tv(t("Semua akun Muse kamu dalam satu aplikasi. Login dilakukan sendiri di tiap slot, sesi tiap slot terpisah.",
            "All your Muse accounts in one app. You log in yourself in each slot, sessions stay separate."), 13f, muted))
        head.addView(ht, LinearLayout.LayoutParams(0, -2, 1f))
        val seg = row(col).apply { setPadding(0, dp(14), 0, dp(12)) }
        seg.addView(btn(t("Slot Akun", "Account Slots"), akunMode == "akun") { akunMode = "akun"; showTab("akun") },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        seg.addView(btn(t("Sesi", "Sessions"), akunMode == "sesi") { akunMode = "sesi"; showTab("akun") },
            LinearLayout.LayoutParams(0, -2, 1f))
        if (akunMode == "sesi") { screenSesi(col); return }
        val multi = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
        if (!multi) {
            val c = card(col)
            c.addView(tv(t("Perhatian", "Notice"), 15f, accent, true))
            c.addView(tv(t(
                "WebView di perangkat ini belum mendukung multi profile, jadi sesi antar slot bisa tercampur. Perbarui Android System WebView dari Play Store supaya tiap slot benar-benar terpisah.",
                "This device WebView does not support multi profile yet, sessions may mix. Update Android System WebView so slots stay separate."), 14f, muted))
        }
        val arr = slots()
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            val c = card(col)
            val r = row(c)
            r.addView(avatar(s.optString("name"), s.optString("color", "#FF4D00")))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(tv(s.optString("name"), 17f, ink, true))
            texts.addView(tv(s.optString("status", "-"), 13f, muted))
            if (s.optString("proxy").isNotBlank())
                texts.addView(tv("Proxy: " + s.optString("proxy"), 12f, moss))
            r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            val actions = row(c).apply { setPadding(0, dp(10), 0, 0) }
            actions.addView(btn(t("Buka", "Open"), true) { openSlot(s) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            actions.addView(btn(t("Monitor", "Monitor")) { monitorSlot(s, true) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            actions.addView(btn(t("Atur", "Edit")) { editSlot(s) },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
        col.addView(btn(t("Tambah slot akun", "Add account slot"), true) {
            promptText(t("Nama slot", "Slot name"), t("Contoh: Akun Utama", "Example: Main Account")) { name ->
                if (name.isBlank()) return@promptText
                val colors = listOf("#FF4D00", "#3F6212", "#1D4ED8", "#9333EA", "#B45309", "#0F766E", "#BE123C")
                val a = slots()
                a.put(JSONObject().put("id", newId()).put("name", name)
                    .put("color", colors[a.length() % colors.size]).put("proxy", "")
                    .put("status", t("Belum dibuka", "Not opened")).put("created", now()))
                saveArr("slots", a); bumpStat("slot_dibuat"); showTab("akun")
            }
        }, LinearLayout.LayoutParams(-1, -2))
        val info = card(col).apply { (layoutParams as LinearLayout.LayoutParams).topMargin = dp(12) }
        info.addView(tv(t("Cara pakai", "How to use"), 15f, ink, true))
        info.addView(tv(t(
            "1. Buka slot, login akun Muse kamu di halaman muse.ai.\n2. Kembali, tambah slot berikutnya, login akun lain.\n3. Broadcast, Talk, stok konten, dan skill ada di tab bawah.",
            "1. Open a slot and log in to your Muse account on muse.ai.\n2. Go back, add the next slot, log in with another account.\n3. Broadcast, Talk, content and skills are in the bottom tabs."), 14f, muted))
    }

    private fun screenMonitor(col: LinearLayout) {
        header(col, "Monitor", t(
            "Pantau pemakaian dan tanda akun sedang bekerja. Angka hanya ditampilkan bila benar terbaca dari halaman akun.",
            "Monitor usage and working signs. Numbers are shown only when actually read from the account page."))
        col.addView(btn(t("Segarkan semua slot yang terbuka", "Refresh all open slots"), true) {
            val a = slots(); var n = 0
            for (i in 0 until a.length()) {
                val sl = a.getJSONObject(i)
                if (webViews[sl.optString("id")]?.url != null) { monitorSlot(sl, false); n++ }
            }
            toast(if (n == 0) t("Belum ada slot terbuka, buka slot dulu", "No open slots yet, open a slot first")
                else t("Memantau ", "Monitoring ") + n + t(" slot, tunggu sebentar lalu buka Monitor lagi", " slots, wait a moment then reopen Monitor"))
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val arr = slots()
        for (i in 0 until arr.length()) {
            val sl = arr.getJSONObject(i)
            val c = card(col)
            val r = row(c)
            r.addView(avatar(sl.optString("name"), sl.optString("color", "#FF4D00")))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(tv(sl.optString("name"), 16f, ink, true))
            texts.addView(tv(sl.optString("status", "-"), 13f, muted))
            texts.addView(tv(if (webViews[sl.optString("id")]?.url != null)
                t("Tab hangat, siap dibuka", "Warm tab, ready to open")
                else t("Belum dibuka di sesi aplikasi ini", "Not opened in this app session"), 12f, moss))
            r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            val act = row(c).apply { setPadding(0, dp(10), 0, 0) }
            act.addView(btn(t("Buka", "Open"), true) { openSlot(sl) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            act.addView(btn(t("Cek pemakaian", "Check usage")) { monitorSlot(sl, true) },
                LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun screenSesi(col: LinearLayout) {
        val info = card(col)
        info.addView(tv(t("Tab hangat dan cookie login", "Warm tabs and login cookies"), 15f, ink, true))
        info.addView(tv(t(
            "Slot yang sudah dibuka tetap hangat di memori selama aplikasi berjalan. Reset sesi menghapus login dan data situs slot itu saja, slot lain tidak ikut.",
            "Opened slots stay warm in memory while the app runs. Resetting a session removes only that slot login and site data."), 13f, muted))
        val keep = Switch(this).apply {
            text = t("Jaga slot tetap hidup saat aplikasi terbuka", "Keep slots alive while the app is open")
            textSize = 14f; setTextColor(ink)
            isChecked = setting("keepalive", "1") == "1"
            setOnCheckedChangeListener { _, v -> setSetting("keepalive", if (v) "1" else "0") }
        }
        info.addView(keep.apply { setPadding(0, dp(10), 0, 0) })
        val arr = slots()
        for (i in 0 until arr.length()) {
            val sl = arr.getJSONObject(i)
            val c = card(col)
            val r = row(c)
            r.addView(avatar(sl.optString("name"), sl.optString("color", "#FF4D00")))
            val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            texts.addView(tv(sl.optString("name"), 16f, ink, true))
            texts.addView(tv(sl.optString("status", "-"), 13f, muted))
            if (sl.optString("lastUrl").isNotBlank()) texts.addView(tv(sl.optString("lastUrl"), 11f, muted))
            r.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
            val act = row(c).apply { setPadding(0, dp(10), 0, 0) }
            act.addView(btn(t("Buka", "Open"), true) { openSlot(sl) },
                LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            act.addView(btn(t("Tutup tab", "Close tab")) {
                webViews.remove(sl.optString("id"))?.destroy()
                updateSlot(sl.optString("id")) { it.put("status", t("Tab ditutup, login tetap tersimpan", "Tab closed, login kept")) }
                showTab("akun")
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
            act.addView(btn(t("Reset sesi", "Reset session")) {
                confirm(t("Reset sesi slot ini?", "Reset this slot session?"),
                    t("Login dan data situs slot ini dihapus dari perangkat. Kamu harus login ulang di slot ini.",
                        "This slot login and site data will be removed. You will need to log in again in this slot.")) {
                    webViews.remove(sl.optString("id"))?.destroy()
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        try { ProfileStore.getInstance().deleteProfile("slot_" + sl.optString("id")) } catch (e: Exception) { }
                    }
                    updateSlot(sl.optString("id")) {
                        it.put("status", t("Sesi direset, belum login", "Session reset, not logged in"))
                        it.put("lastUrl", "")
                    }
                    showTab("akun")
                }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
    }

    private fun editSlot(s: JSONObject) {
        val nameE = input(t("Nama slot", "Slot name"), false, s.optString("name"))
        val proxyE = input(t("Proxy slot ini, contoh http://host:port atau socks5://host:port, kosongkan bila tidak pakai",
            "Proxy for this slot, e.g. http://host:port or socks5://host:port, leave empty for none"), false, s.optString("proxy"))
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0)
            addView(nameE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            addView(proxyE, LinearLayout.LayoutParams(-1, -2))
            addView(tv(t("Proxy Android WebView berlaku untuk seluruh aplikasi, jadi MuseKu memasang proxy slot yang sedang dibuka dan melepasnya saat slot lain dibuka. Slot lain tidak berjalan bersamaan lewat proxy berbeda.",
                "Android WebView proxy is app wide, so MuseKu applies the open slot proxy and switches it when another slot opens. Slots cannot run on different proxies at the same time."), 12f, muted)
                .apply { setPadding(0, dp(10), 0, 0) })
        }
        AlertDialog.Builder(this).setTitle(t("Atur slot", "Edit slot")).setView(wrap)
            .setPositiveButton(t("Simpan", "Save")) { _, _ ->
                updateSlot(s.optString("id")) {
                    it.put("name", nameE.text.toString().trim().ifBlank { it.optString("name") })
                    it.put("proxy", proxyE.text.toString().trim())
                }
                showTab("akun")
            }
            .setNeutralButton(t("Hapus slot", "Delete slot")) { _, _ ->
                confirm(t("Hapus slot?", "Delete slot?"),
                    t("Sesi login slot ini ikut terhapus dari perangkat.", "This slot login session will be removed from the device.")) {
                    val a = slots(); val out = JSONArray()
                    for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != s.optString("id")) out.put(a.getJSONObject(i))
                    saveArr("slots", out)
                    webViews.remove(s.optString("id"))?.destroy()
                    if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                        try { ProfileStore.getInstance().deleteProfile("slot_" + s.optString("id")) } catch (e: Exception) { }
                    }
                    showTab("akun")
                }
            }
            .setNegativeButton(t("Batal", "Cancel"), null).show()
    }

    private fun updateSlot(id: String, change: (JSONObject) -> Unit) {
        val a = slots()
        for (i in 0 until a.length()) {
            val s = a.getJSONObject(i)
            if (s.optString("id") == id) change(s)
        }
        saveArr("slots", a)
    }

    private fun slotById(id: String): JSONObject? {
        val a = slots()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") == id) return a.getJSONObject(i)
        return null
    }

    // ---------- WebView per slot ----------
    private fun webViewFor(s: JSONObject): WebView {
        val id = s.optString("id")
        webViews[id]?.let { return it }
        val wv = WebView(this)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getOrCreateProfile("slot_$id")
                WebViewCompat.setProfile(wv, "slot_$id")
            } catch (e: Exception) { }
        }
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = true
            allowContentAccess = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = userAgentString.replace("; wv", "")
        }
        wv.setDownloadListener { url, _, _, mime, _ ->
            val log = loadArr("download_log")
            log.put(JSONObject().put("url", url).put("mime", mime ?: "").put("slot", s.optString("name")).put("time", now()))
            saveArr("download_log", log); bumpStat("unduhan")
            try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
            toast(t("Unduhan dicatat di Log Unduhan Setelan", "Download recorded in Settings download log"))
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url.toString()
                if (u.startsWith("http://") || u.startsWith("https://")) return false
                return try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))); true }
                catch (e: Exception) { true }
            }
            override fun onPageFinished(view: WebView, url: String) {
                updateSlot(id) {
                    it.put("status", t("Terakhir dibuka ", "Last opened ") + fmtTime(now()))
                    it.put("lastUrl", url)
                }
                CookieManager.getInstance().flush()
            }
        }
        wv.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(req: PermissionRequest) {
                runOnUiThread { req.grant(req.resources) }
            }
            override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>,
                                           params: FileChooserParams): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = cb
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE); type = "*/*"
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try { startActivityForResult(intent, 41); true }
                catch (e: Exception) { fileCallback = null; false }
            }
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean,
                                        resultMsg: android.os.Message): Boolean {
                val popup = WebView(this@MainActivity)
                popup.settings.javaScriptEnabled = true
                popup.settings.domStorageEnabled = true
                popup.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                        view.loadUrl(req.url.toString()); return true
                    }
                }
                val transport = resultMsg.obj as WebView.WebViewTransport
                transport.webView = popup
                resultMsg.sendToTarget()
                return true
            }
        }
        webViews[id] = wv
        return wv
    }

    private fun applyProxy(proxy: String, then: () -> Unit) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) { then(); return }
        try {
            val exec = Executors.newSingleThreadExecutor()
            if (proxy.isBlank()) {
                ProxyController.getInstance().clearProxyOverride(exec) { handler.post { then() } }
            } else {
                val cfg = ProxyConfig.Builder().addProxyRule(proxy).build()
                ProxyController.getInstance().setProxyOverride(cfg, exec) { handler.post { then() } }
            }
        } catch (e: Exception) { then() }
    }

    private fun openSlot(s: JSONObject) {
        openSlotId = s.optString("id")
        val proxy = s.optString("proxy").ifBlank { setting("proxy_global") }
        applyProxy(proxy) {
            val wv = webViewFor(s)
            (wv.parent as? ViewGroup)?.removeView(wv)
            content.removeAllViews()
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(cardBg); setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            bar.addView(btn(t("Kembali", "Back")) { showTab("akun") })
            bar.addView(tv(s.optString("name"), 16f, ink, true).apply { setPadding(dp(12), 0, 0, 0) },
                LinearLayout.LayoutParams(0, -2, 1f))
            bar.addView(btn(t("Muat ulang", "Reload")) { wv.reload() })
            col.addView(bar, LinearLayout.LayoutParams(-1, -2))
            val dockScroll = HorizontalScrollView(this).apply {
                isHorizontalScrollBarEnabled = false; setBackgroundColor(cardBg)
            }
            val dock = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; setPadding(dp(10), dp(4), dp(10), dp(8))
            }
            val all = slots()
            for (i in 0 until all.length()) {
                val sl = all.getJSONObject(i)
                dock.addView(btn(sl.optString("name"), sl.optString("id") == s.optString("id")) {
                    if (sl.optString("id") != s.optString("id")) openSlot(sl)
                }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
            }
            dockScroll.addView(dock)
            col.addView(dockScroll, LinearLayout.LayoutParams(-1, -2))
            col.addView(wv, LinearLayout.LayoutParams(-1, 0, 1f))
            content.addView(col, FrameLayout.LayoutParams(-1, -1))
            if (wv.url == null) wv.loadUrl(s.optString("lastUrl").ifBlank { "https://muse.ai" })
            bumpStat("slot_dibuka")
        }
    }

    private fun monitorSlot(s: JSONObject, showDialog: Boolean) {
        val wv = webViews[s.optString("id")]
        if (wv == null || wv.url == null) {
            val msg = t("Slot belum dibuka di sesi aplikasi ini, jadi belum ada yang bisa dibaca. Buka slot dulu, login, lalu monitor lagi.",
                "This slot has not been opened in this app session yet. Open it, log in, then monitor again.")
            if (showDialog) AlertDialog.Builder(this).setTitle("Monitor " + s.optString("name"))
                .setMessage(msg).setPositiveButton("OK", null).show()
            return
        }
        val js = """(function(){var txt=(document.body?document.body.innerText:'')||'';
            var lines=txt.split('\n').filter(function(l){return /%|usage|quota|token|kuota|pemakaian|limit/i.test(l)&&l.length<160;}).slice(0,6);
            var busy=/stop|berhenti|generating|sedang bekerja|thinking/i.test(txt.slice(0,4000));
            return JSON.stringify({title:document.title,url:location.href,busy:busy,lines:lines});})()"""
        wv.evaluateJavascript(js) { raw ->
            var pretty = raw ?: ""
            try {
                val inner = org.json.JSONTokener(raw).nextValue() as String
                val o = JSONObject(inner)
                val lines = o.optJSONArray("lines")
                val sb = StringBuilder()
                sb.append(t("Halaman: ", "Page: ")).append(o.optString("title")).append("\n")
                sb.append(o.optString("url")).append("\n")
                sb.append(t("Sedang bekerja: ", "Working: "))
                    .append(if (o.optBoolean("busy")) t("terdeteksi", "detected") else t("tidak terdeteksi", "not detected")).append("\n\n")
                if (lines != null && lines.length() > 0) {
                    sb.append(t("Baris pemakaian yang terbaca di halaman:\n", "Usage lines read from the page:\n"))
                    for (i in 0 until lines.length()) sb.append("- ").append(lines.optString(i)).append("\n")
                } else {
                    sb.append(t("Tidak ada angka pemakaian yang terbaca di halaman ini. MuseKu tidak mengarang angka kuota.",
                        "No usage numbers are readable on this page. MuseKu does not invent quota numbers."))
                }
                pretty = sb.toString()
                updateSlot(s.optString("id")) {
                    it.put("status", (if (o.optBoolean("busy")) t("Sedang bekerja, ", "Working, ") else t("Siaga, ", "Idle, ")) + fmtTime(now()))
                }
            } catch (e: Exception) { }
            if (showDialog) AlertDialog.Builder(this).setTitle("Monitor " + s.optString("name"))
                .setMessage(pretty).setPositiveButton("OK", null).show()
        }
    }

    private fun startKeepAlive() {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (setting("keepalive", "1") == "1") {
                    for ((_, wv) in webViews) {
                        try { wv.evaluateJavascript("1", null) } catch (e: Exception) { }
                    }
                }
                handler.postDelayed(this, 60000)
            }
        }, 60000)
    }

    // ---------- Broadcast ----------
    private fun screenBroadcast(col: LinearLayout) {
        header(col, "Broadcast", t(
            "Kirim satu pesan ke akun terpilih. Slot yang belum dibuka atau belum login akan dilaporkan gagal, bukan dianggap terkirim.",
            "Send one message to selected accounts. Slots not opened or not logged in are reported as failed, never as sent."))
        val arr = slots()
        val checks = mutableMapOf<String, CheckBox>()
        val c = card(col)
        c.addView(tv(t("Pilih akun", "Select accounts"), 15f, ink, true))
        for (i in 0 until arr.length()) {
            val s = arr.getJSONObject(i)
            val cb = CheckBox(this).apply {
                text = s.optString("name") + "  (" + s.optString("status", "-") + ")"
                textSize = 15f; setTextColor(ink)
                isChecked = selectedBroadcast.contains(s.optString("id")) || selectedBroadcast.isEmpty()
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedBroadcast.add(s.optString("id"))
                    else selectedBroadcast.remove(s.optString("id"))
                }
            }
            checks[s.optString("id")] = cb
            c.addView(cb)
        }
        val msgE = input(t("Tulis pesan broadcast", "Write the broadcast message"), true)
        val tpl = loadArr("bc_templates")
        if (tpl.length() > 0) {
            val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until tpl.length()) {
                val tp = tpl.getJSONObject(i)
                chips.addView(btn(tp.optString("title")) { msgE.setText(tp.optString("body")) },
                    LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
            }
            chipScroll.addView(chips)
            col.addView(chipScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        }
        col.addView(msgE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        col.addView(btn(t("Simpan pesan ini sebagai template", "Save this message as template")) {
            val body = msgE.text.toString().trim()
            if (body.isBlank()) { toast(t("Pesan masih kosong", "Message is empty")); return@btn }
            promptText(t("Nama template", "Template name"), t("Contoh: Laporan pagi", "Example: Morning report")) { title ->
                if (title.isBlank()) return@promptText
                val a = loadArr("bc_templates")
                a.put(JSONObject().put("id", newId()).put("title", title).put("body", body))
                saveArr("bc_templates", a); showTab("broadcast")
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        val delayE = input(t("Jeda antar akun dalam detik, contoh 5", "Delay between accounts in seconds, e.g. 5"), false, setting("bc_delay", "5"))
        delayE.inputType = InputType.TYPE_CLASS_NUMBER
        col.addView(delayE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        val status = tv("", 14f, muted)
        col.addView(btn(t("Kirim broadcast", "Send broadcast"), true) {
            val msg = msgE.text.toString().trim()
            if (msg.isBlank()) { toast(t("Pesan masih kosong", "Message is empty")); return@btn }
            val targets = checks.filter { it.value.isChecked }.keys.toList()
            if (targets.isEmpty()) { toast(t("Pilih minimal satu akun", "Select at least one account")); return@btn }
            val delaySec = delayE.text.toString().toLongOrNull()?.coerceIn(0, 120) ?: 5
            setSetting("bc_delay", delaySec.toString())
            status.text = t("Mengirim...", "Sending...")
            sendBroadcast(targets, 0, msg, delaySec * 1000, status, StringBuilder())
        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        col.addView(status)
    }

    private fun sendBroadcast(targets: List<String>, idx: Int, msg: String, delayMs: Long,
                              status: TextView, log: StringBuilder) {
        if (idx >= targets.size) {
            status.text = log.toString() + t("\nSelesai.", "\nDone.")
            bumpStat("broadcast")
            return
        }
        val s = slotById(targets[idx])
        val name = s?.optString("name") ?: targets[idx]
        val wv = webViews[targets[idx]]
        fun next(line: String) {
            log.append(line).append("\n")
            status.text = log.toString()
            handler.postDelayed({ sendBroadcast(targets, idx + 1, msg, delayMs, status, log) }, delayMs)
        }
        if (s == null || wv == null || wv.url == null) {
            updateSlot(targets[idx]) { it.put("bcFail", it.optInt("bcFail", 0) + 1) }
            next(name + ": " + t("GAGAL, slot belum dibuka atau belum login", "FAILED, slot not opened or not logged in"))
            return
        }
        val proxy = s.optString("proxy").ifBlank { setting("proxy_global") }
        applyProxy(proxy) {
            val esc = JSONObject.quote(msg)
            val fillJs = """(function(){var els=[].slice.call(document.querySelectorAll('textarea,[contenteditable="true"]')).filter(function(e){return e.offsetParent!==null;});
                if(!els.length)return 'NO_INPUT';var e=els[els.length-1];e.focus();
                if(e.tagName==='TEXTAREA'){var set=Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype,'value').set;set.call(e,$esc);}
                else{document.execCommand('selectAll',false,null);document.execCommand('insertText',false,$esc);}
                e.dispatchEvent(new InputEvent('input',{bubbles:true}));return 'FILLED';})()"""
            wv.evaluateJavascript(fillJs) { raw ->
                if (raw == null || !raw.contains("FILLED")) {
                    updateSlot(targets[idx]) { it.put("bcFail", it.optInt("bcFail", 0) + 1) }
                    next(name + ": " + t("GAGAL, kotak pesan tidak ditemukan, mungkin belum login", "FAILED, message box not found, maybe not logged in"))
                    return@evaluateJavascript
                }
                handler.postDelayed({
                    val clickJs = """(function(){var btns=[].slice.call(document.querySelectorAll('button')).filter(function(b){return b.offsetParent!==null&&!b.disabled;});
                        var hit=btns.filter(function(b){var s=((b.getAttribute('aria-label')||'')+' '+(b.title||'')+' '+(b.innerText||'')).toLowerCase();return /send|kirim|submit/.test(s);});
                        if(hit.length){hit[hit.length-1].click();return 'CLICKED';}
                        return 'NO_SEND_BUTTON';})()"""
                    wv.evaluateJavascript(clickJs) { raw2 ->
                        if (raw2 != null && raw2.contains("CLICKED")) {
                            updateSlot(targets[idx]) {
                                it.put("bcOk", it.optInt("bcOk", 0) + 1)
                                it.put("status", t("Broadcast terkirim ", "Broadcast sent ") + fmtTime(now()))
                            }
                            next(name + ": " + t("TERKIRIM", "SENT"))
                        } else {
                            updateSlot(targets[idx]) { it.put("bcFail", it.optInt("bcFail", 0) + 1) }
                            next(name + ": " + t("GAGAL, tombol kirim tidak ditemukan, pesan sudah terisi di slot", "FAILED, send button not found, message is filled in the slot"))
                        }
                    }
                }, 700)
            }
        }
    }

    // ---------- Muse Talk lokal ----------
    private fun screenTalk(col: LinearLayout) {
        header(col, "Muse Talk", t(
            "Lapisan tim lokal di perangkat ini: ruangan, divisi, mention, polling, dan approval izin antar slot yang kamu kelola.",
            "Local team layer on this device: rooms, divisions, mentions, polls and permission approvals across your slots."))
        val roomArr = rooms()
        if (talkRoomId == null && roomArr.length() > 0) talkRoomId = roomArr.getJSONObject(0).optString("id")
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        chipScroll.addView(chipRow)
        col.addView(chipScroll, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        for (i in 0 until roomArr.length()) {
            val r = roomArr.getJSONObject(i)
            val active = r.optString("id") == talkRoomId
            chipRow.addView(btn(r.optString("name") + " - " + r.optString("division"), active) {
                talkRoomId = r.optString("id"); showTab("talk")
            }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        chipRow.addView(btn(t("+ Ruangan", "+ Room")) {
            val nameE = input(t("Nama ruangan", "Room name"))
            val divE = input(t("Divisi, contoh Konten, Riset, Operasional", "Division, e.g. Content, Research, Ops"))
            val wrap = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0)
                addView(nameE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
                addView(divE, LinearLayout.LayoutParams(-1, -2))
            }
            AlertDialog.Builder(this).setTitle(t("Ruangan baru", "New room")).setView(wrap)
                .setPositiveButton(t("Buat", "Create")) { _, _ ->
                    if (nameE.text.toString().isBlank()) return@setPositiveButton
                    val a = rooms()
                    val id = newId()
                    a.put(JSONObject().put("id", id).put("name", nameE.text.toString().trim())
                        .put("division", divE.text.toString().trim().ifBlank { "-" }))
                    saveArr("rooms", a); talkRoomId = id; showTab("talk")
                }
                .setNegativeButton(t("Batal", "Cancel"), null).show()
        })

        val msgs = messages()
        var shown = 0
        for (i in 0 until msgs.length()) {
            val m = msgs.getJSONObject(i)
            if (m.optString("room") != talkRoomId) continue
            shown++
            val c = card(col)
            val head = row(c)
            head.addView(tv(m.optString("author", "Saya"), 14f, ink, true),
                LinearLayout.LayoutParams(0, -2, 1f))
            head.addView(tv(fmtTime(m.optLong("time")), 12f, muted))
            when (m.optString("type", "chat")) {
                "poll" -> {
                    c.addView(tv(t("Polling: ", "Poll: ") + m.optString("text"), 15f, ink, true)
                        .apply { setPadding(0, dp(6), 0, dp(8)) })
                    val opts = m.optJSONArray("options") ?: JSONArray()
                    val votes = m.optJSONArray("votes") ?: JSONArray()
                    for (j in 0 until opts.length()) {
                        val label = opts.optString(j)
                        val count = if (j < votes.length()) votes.optInt(j) else 0
                        c.addView(btn("$label  ($count)") {
                            votePoll(m.optString("id"), j)
                        }, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(6) })
                    }
                }
                "approval" -> {
                    c.addView(tv(t("Approval izin: ", "Permission approval: ") + m.optString("text"), 15f, ink)
                        .apply { setPadding(0, dp(6), 0, dp(8)) })
                    val st = m.optString("approval", "menunggu")
                    c.addView(tv(t("Status: ", "Status: ") + st, 13f,
                        if (st == "disetujui") moss else if (st == "ditolak") accent else muted))
                    if (st == "menunggu") {
                        val r2 = row(c).apply { setPadding(0, dp(8), 0, 0) }
                        r2.addView(btn(t("Setujui", "Approve"), true) { setApproval(m.optString("id"), "disetujui") },
                            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                        r2.addView(btn(t("Tolak", "Reject")) { setApproval(m.optString("id"), "ditolak") },
                            LinearLayout.LayoutParams(0, -2, 1f))
                    }
                }
                else -> {
                    val txt = m.optString("text")
                    c.addView(tv(txt, 15f, ink).apply { setPadding(0, dp(6), 0, 0) })
                    val mentions = Regex("@[A-Za-z0-9_]+").findAll(txt).map { it.value }.toList()
                    if (mentions.isNotEmpty())
                        c.addView(tv(t("Mention: ", "Mentions: ") + mentions.joinToString(", "), 12f, moss))
                }
            }
        }
        if (shown == 0) {
            val c = card(col)
            c.addView(tv(t("Belum ada pesan di ruangan ini. Tulis pesan, buat polling, atau minta approval izin di bawah.",
                "No messages in this room yet. Write a message, create a poll, or request a permission approval below."), 14f, muted))
        }

        val authorNames = mutableListOf("Saya")
        val sa = slots()
        for (i in 0 until sa.length()) authorNames.add(sa.getJSONObject(i).optString("name"))
        var author = "Saya"
        val authorBtn = btn(t("Sebagai: Saya", "As: Me"))
        authorBtn.setOnClickListener {
            AlertDialog.Builder(this).setTitle(t("Kirim sebagai", "Send as"))
                .setItems(authorNames.toTypedArray()) { _, which ->
                    author = authorNames[which]
                    authorBtn.text = t("Sebagai: ", "As: ") + author
                }.show()
        }
        col.addView(authorBtn, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val msgE = input(t("Tulis pesan, pakai @nama untuk mention", "Write a message, use @name to mention"), true)
        col.addView(msgE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        val actions = row(col)
        actions.addView(btn(t("Kirim", "Send"), true) {
            val txt = msgE.text.toString().trim()
            if (txt.isBlank() || talkRoomId == null) return@btn
            addMessage(author, txt, "chat"); bumpStat("talk_pesan"); showTab("talk")
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        actions.addView(btn("Polling") {
            promptText(t("Pertanyaan polling", "Poll question"), t("Contoh: Konten hari ini tema apa?", "Example: Today's content theme?")) { q ->
                if (q.isBlank()) return@promptText
                promptText(t("Pilihan, pisahkan koma", "Options, comma separated"), "A, B, C") { opts ->
                    val list = opts.split(",").map { it.trim() }.filter { it.isNotBlank() }
                    if (list.size < 2) { toast(t("Minimal 2 pilihan", "At least 2 options")); return@promptText }
                    val a = messages()
                    val votes = JSONArray(); list.forEach { votes.put(0) }
                    a.put(JSONObject().put("id", newId()).put("room", talkRoomId).put("author", author)
                        .put("text", q).put("type", "poll").put("time", now())
                        .put("options", JSONArray(list)).put("votes", votes))
                    saveArr("messages", a); bumpStat("polling"); showTab("talk")
                }
            }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        actions.addView(btn("Approval") {
            promptText(t("Minta approval izin", "Request permission approval"),
                t("Contoh: Izinkan Akun 2 posting konten hari ini?", "Example: Allow Account 2 to post content today?")) { q ->
                if (q.isBlank() || talkRoomId == null) return@promptText
                val a = messages()
                a.put(JSONObject().put("id", newId()).put("room", talkRoomId).put("author", author)
                    .put("text", q).put("type", "approval").put("approval", "menunggu").put("time", now()))
                saveArr("messages", a); bumpStat("approval"); showTab("talk")
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun addMessage(author: String, text: String, type: String) {
        val a = messages()
        a.put(JSONObject().put("id", newId()).put("room", talkRoomId).put("author", author)
            .put("text", text).put("type", type).put("time", now()))
        saveArr("messages", a)
    }

    private fun votePoll(id: String, optIdx: Int) {
        val a = messages()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            if (m.optString("id") == id) {
                val votes = m.optJSONArray("votes") ?: JSONArray()
                while (votes.length() <= optIdx) votes.put(0)
                votes.put(optIdx, votes.optInt(optIdx) + 1)
                m.put("votes", votes)
            }
        }
        saveArr("messages", a); bumpStat("polling_vote"); showTab("talk")
    }

    private fun setApproval(id: String, status: String) {
        val a = messages()
        for (i in 0 until a.length()) {
            val m = a.getJSONObject(i)
            if (m.optString("id") == id) m.put("approval", status)
        }
        saveArr("messages", a); bumpStat("approval_" + status); showTab("talk")
    }

    // ---------- Stok konten dan skill ----------
    private fun screenStok(col: LinearLayout) {
        header(col, t("Stok", "Library"), t(
            "Stok konten dan daftar skill tersimpan lokal, bisa diekspor dan diimpor sebagai JSON, dan skill bisa ditransfer antar slot.",
            "Content stock and skills are stored locally, exportable and importable as JSON, and skills can be transferred between slots."))
        val seg = row(col).apply { setPadding(0, 0, 0, dp(12)) }
        seg.addView(btn(t("Stok Konten", "Content Stock"), stokMode == "konten") { stokMode = "konten"; showTab("stok") },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        seg.addView(btn(t("Daftar Skill", "Skills"), stokMode == "skill") { stokMode = "skill"; showTab("stok") },
            LinearLayout.LayoutParams(0, -2, 1f))
        val searchE = input(t("Cari judul, tag, atau isi", "Search title, tag, or body"), false, stokQuery)
        col.addView(searchE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(8) })
        col.addView(btn(t("Cari", "Search")) { stokQuery = searchE.text.toString().trim(); showTab("stok") },
            LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) })
        fun match(o: JSONObject): Boolean = stokQuery.isBlank() ||
            (o.optString("title") + " " + o.optString("tag") + " " + o.optString("owner") + " " + o.optString("body"))
                .contains(stokQuery, true)
        if (stokMode == "konten") {
            val arr = contents()
            if (arr.length() == 0) card(col).addView(tv(t("Stok konten masih kosong.", "Content stock is empty."), 14f, muted))
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (!match(item)) continue
                val c = card(col)
                c.addView(tv(item.optString("title"), 16f, ink, true))
                if (item.optString("tag").isNotBlank()) c.addView(tv("#" + item.optString("tag"), 12f, moss))
                c.addView(tv(item.optString("body").take(300), 14f, muted).apply { setPadding(0, dp(6), 0, dp(8)) })
                val r = row(c)
                r.addView(btn(t("Salin", "Copy")) { copyText(item.optString("body")) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                r.addView(btn(t("Hapus", "Delete")) {
                    deleteFrom("contents", item.optString("id")); showTab("stok")
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            col.addView(btn(t("Tambah stok konten", "Add content"), true) {
                itemForm(t("Stok konten baru", "New content"), listOf(
                    t("Judul", "Title"), t("Tag, contoh: promo, edukasi", "Tag, e.g. promo, education"), t("Isi konten", "Content body"))) { v ->
                    if (v[0].isBlank()) return@itemForm
                    val a = contents()
                    a.put(JSONObject().put("id", newId()).put("title", v[0]).put("tag", v[1]).put("body", v[2]).put("time", now()))
                    saveArr("contents", a); bumpStat("konten"); showTab("stok")
                }
            }, LinearLayout.LayoutParams(-1, -2))
        } else {
            val arr = skills()
            if (arr.length() == 0) card(col).addView(tv(t("Daftar skill masih kosong.", "No skills yet."), 14f, muted))
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                if (!match(item)) continue
                val c = card(col)
                c.addView(tv(item.optString("title"), 16f, ink, true))
                c.addView(tv(t("Pemilik slot: ", "Owner slot: ") + item.optString("owner", "-"), 12f, moss))
                c.addView(tv(item.optString("body").take(300), 14f, muted).apply { setPadding(0, dp(6), 0, dp(8)) })
                val r = row(c)
                r.addView(btn(t("Transfer slot", "Transfer slot")) { transferSkill(item) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                r.addView(btn(t("Salin", "Copy")) { copyText(item.optString("body")) },
                    LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
                r.addView(btn(t("Hapus", "Delete")) {
                    deleteFrom("skills", item.optString("id")); showTab("stok")
                }, LinearLayout.LayoutParams(0, -2, 1f))
            }
            col.addView(btn(t("Tambah skill", "Add skill"), true) {
                itemForm(t("Skill baru", "New skill"), listOf(
                    t("Nama skill", "Skill name"), t("Slot pemilik", "Owner slot"), t("Isi skill atau instruksi", "Skill body or instructions"))) { v ->
                    if (v[0].isBlank()) return@itemForm
                    val a = skills()
                    a.put(JSONObject().put("id", newId()).put("title", v[0]).put("owner", v[1]).put("body", v[2]).put("time", now()))
                    saveArr("skills", a); bumpStat("skill"); showTab("stok")
                }
            }, LinearLayout.LayoutParams(-1, -2))
        }
        val io = row(col).apply { setPadding(0, dp(12), 0, 0) }
        io.addView(btn(t("Ekspor JSON", "Export JSON")) { exportJson() },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        io.addView(btn(t("Impor JSON", "Import JSON")) {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            }
            try { startActivityForResult(intent, 42) } catch (e: Exception) { toast(e.message ?: "Error") }
        }, LinearLayout.LayoutParams(0, -2, 1f))
    }

    private fun itemForm(title: String, labels: List<String>, ok: (List<String>) -> Unit) {
        val fields = labels.mapIndexed { idx, label -> input(label, idx == labels.size - 1) }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0)
            fields.forEach { addView(it, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
        }
        AlertDialog.Builder(this).setTitle(title).setView(ScrollView(this).apply { addView(wrap) })
            .setPositiveButton(t("Simpan", "Save")) { _, _ -> ok(fields.map { it.text.toString().trim() }) }
            .setNegativeButton(t("Batal", "Cancel"), null).show()
    }

    private fun transferSkill(item: JSONObject) {
        val sa = slots()
        val names = (0 until sa.length()).map { sa.getJSONObject(it).optString("name") }.toTypedArray()
        if (names.isEmpty()) return
        AlertDialog.Builder(this).setTitle(t("Transfer skill ke slot", "Transfer skill to slot"))
            .setItems(names) { _, which ->
                val a = skills()
                a.put(JSONObject().put("id", newId()).put("title", item.optString("title"))
                    .put("owner", names[which]).put("body", item.optString("body")).put("time", now()))
                saveArr("skills", a); bumpStat("skill_transfer")
                toast(t("Skill ditransfer ke ", "Skill transferred to ") + names[which])
                showTab("stok")
            }.show()
    }

    private fun deleteFrom(key: String, id: String) {
        val a = loadArr(key); val out = JSONArray()
        for (i in 0 until a.length()) if (a.getJSONObject(i).optString("id") != id) out.put(a.getJSONObject(i))
        saveArr(key, out)
    }

    private fun copyText(text: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cm.setPrimaryClip(android.content.ClipData.newPlainText("MuseKu", text))
        toast(t("Tersalin", "Copied"))
    }

    private fun exportJson() {
        val data = JSONObject()
            .put("app", "MuseKu").put("version", 1).put("exportedAt", now())
            .put("contents", contents()).put("skills", skills())
            .put("rooms", rooms()).put("messages", messages())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE); type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "museku-backup.json")
        }
        pendingExport = data.toString(2)
        try { startActivityForResult(intent, 43) } catch (e: Exception) { toast(e.message ?: "Error") }
    }
    private var pendingExport: String? = null

    // ---------- Setelan, jaringan, statistik, update ----------
    private fun screenSetelan(col: LinearLayout) {
        header(col, t("Setelan", "Settings"), t(
            "Bahasa, jaringan, statistik aktivitas tim, dan update aplikasi.",
            "Language, network, team activity statistics, and app updates."))
        val c1 = card(col)
        c1.addView(tv(t("Bahasa", "Language"), 15f, ink, true))
        val langRow = row(c1).apply { setPadding(0, dp(8), 0, 0) }
        langRow.addView(btn("Indonesia", lang() == "id") { setSetting("lang", "id"); showTab("setelan") },
            LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        langRow.addView(btn("English", lang() == "en") { setSetting("lang", "en"); showTab("setelan") },
            LinearLayout.LayoutParams(0, -2, 1f))
        val keep = Switch(this).apply {
            text = t("Jaga slot tetap hidup saat aplikasi terbuka", "Keep slots alive while the app is open")
            textSize = 14f; setTextColor(ink)
            isChecked = setting("keepalive", "1") == "1"
            setOnCheckedChangeListener { _, v -> setSetting("keepalive", if (v) "1" else "0") }
        }
        c1.addView(keep.apply { setPadding(0, dp(12), 0, 0) })

        val c2 = card(col)
        c2.addView(tv(t("Jaringan", "Network"), 15f, ink, true))
        c2.addView(tv(t(
            "Proxy global dipakai slot yang tidak punya proxy sendiri. Proxy per slot diatur di tombol Atur pada slot. Android WebView hanya mengizinkan satu proxy untuk seluruh aplikasi, jadi MuseKu memasang proxy slot yang sedang aktif.",
            "The global proxy is used by slots without their own proxy. Per slot proxy is set in the slot Edit button. Android WebView allows only one app wide proxy, so MuseKu applies the active slot proxy."), 13f, muted)
            .apply { setPadding(0, dp(6), 0, dp(10)) })
        val proxyE = input("http://host:port / socks5://host:port", false, setting("proxy_global"))
        c2.addView(proxyE, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        val netRow = row(c2)
        netRow.addView(btn(t("Simpan proxy", "Save proxy"), true) {
            setSetting("proxy_global", proxyE.text.toString().trim())
            applyProxy(proxyE.text.toString().trim()) { toast(t("Proxy disimpan dan dipasang", "Proxy saved and applied")) }
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        netRow.addView(btn(t("Cek IP", "Check IP")) { checkIp() },
            LinearLayout.LayoutParams(0, -2, 1f))
        c2.addView(tv(t(
            "VPN tidak bisa dibuat dari dalam aplikasi ini, Android mewajibkan aplikasi VPN terpisah dengan izin sistem. Nyalakan VPN pilihanmu, lalu cek IP di sini untuk memastikan jalur jaringan berubah.",
            "A VPN cannot be created inside this app, Android requires a separate VPN app with system permission. Turn on your VPN, then check the IP here."), 12f, muted)
            .apply { setPadding(0, dp(10), 0, 0) })

        val c3 = card(col)
        c3.addView(tv(t("Statistik aktivitas tim", "Team activity statistics"), 15f, ink, true))
        val st = stats()
        val sa = slots()
        var bcOk = 0; var bcFail = 0
        for (i in 0 until sa.length()) {
            bcOk += sa.getJSONObject(i).optInt("bcOk", 0)
            bcFail += sa.getJSONObject(i).optInt("bcFail", 0)
        }
        val lines = listOf(
            t("Slot akun", "Account slots") to sa.length(),
            t("Slot dibuka", "Slots opened") to st.optInt("slot_dibuka"),
            t("Broadcast dijalankan", "Broadcast runs") to st.optInt("broadcast"),
            t("Broadcast terkirim", "Broadcast sent") to bcOk,
            t("Broadcast gagal", "Broadcast failed") to bcFail,
            t("Pesan Talk", "Talk messages") to st.optInt("talk_pesan"),
            t("Polling dibuat", "Polls created") to st.optInt("polling"),
            t("Approval disetujui", "Approvals approved") to st.optInt("approval_disetujui"),
            t("Approval ditolak", "Approvals rejected") to st.optInt("approval_ditolak"),
            t("Stok konten", "Content stock") to contents().length(),
            t("Skill", "Skills") to skills().length(),
            t("Transfer skill", "Skill transfers") to st.optInt("skill_transfer")
        )
        for ((label, value) in lines) {
            val r = row(c3).apply { setPadding(0, dp(4), 0, 0) }
            r.addView(tv(label, 14f, muted), LinearLayout.LayoutParams(0, -2, 1f))
            r.addView(tv(value.toString(), 14f, ink, true))
        }

        val cTema = card(col)
        cTema.addView(tv(t("Tampilan, wallpaper, dan tema", "Appearance, wallpaper, and theme"), 15f, ink, true))
        val temaRow = row(cTema).apply { setPadding(0, dp(8), 0, 0) }
        for ((key, label) in listOf("kertas" to t("Kertas", "Paper"), "gelap" to t("Gelap", "Dark"), "moss" to "Moss")) {
            temaRow.addView(btn(label, setting("theme", "kertas") == key) {
                setSetting("theme", key); recreate()
            }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        }
        val notif = Switch(this).apply {
            text = t("Notifikasi pesan akun", "Account message notifications")
            textSize = 14f; setTextColor(ink)
            isChecked = setting("notif", "0") == "1"
            setOnCheckedChangeListener { _, v ->
                setSetting("notif", if (v) "1" else "0")
                if (v && android.os.Build.VERSION.SDK_INT >= 33)
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 51)
            }
        }
        cTema.addView(notif.apply { setPadding(0, dp(12), 0, 0) })
        val pinRow = row(cTema).apply { setPadding(0, dp(10), 0, 0) }
        pinRow.addView(btn(if (setting("pin").isBlank()) t("Pasang kunci PIN", "Set PIN lock") else t("Ganti atau hapus PIN", "Change or remove PIN")) {
            promptText(t("PIN baru, kosongkan untuk menghapus", "New PIN, leave empty to remove"), "PIN") { v ->
                setSetting("pin", v.filter { it.isDigit() })
                toast(if (v.isBlank()) t("PIN dihapus", "PIN removed") else t("PIN dipasang", "PIN set"))
                showTab("setelan")
            }
        }, LinearLayout.LayoutParams(-1, -2))

        val cInfo = card(col)
        cInfo.addView(tv(t("Pusat pemberitahuan", "Announcement center"), 15f, ink, true))
        cInfo.addView(tv(t(
            "MuseKu 1.0.1: bar atas tidak lagi menembus status bar, logo baru, halaman Monitor dan Sesi, dock ganti slot, tema, diagnostik, log unduhan, template broadcast, pencarian stok, dan kunci PIN. Tips: buka tiap slot sekali supaya tabnya hangat sebelum broadcast.",
            "MuseKu 1.0.1: top bar no longer overlaps the status bar, new logo, Monitor and Sessions pages, slot dock, themes, diagnostics, download log, broadcast templates, library search, and PIN lock. Tip: open each slot once so tabs are warm before broadcasting."), 13f, muted)
            .apply { setPadding(0, dp(6), 0, dp(10)) })
        val infoRow = row(cInfo)
        infoRow.addView(btn(t("Salin diagnostik aman", "Copy safe diagnostics")) {
            val diag = "MuseKu diagnostik aman\nVersi: 1.0.1\nSlot: " + slots().length() +
                "\nTab hangat: " + webViews.count { it.value.url != null } +
                "\nMulti profile: " + WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) +
                "\nProxy global terpasang: " + setting("proxy_global").isNotBlank() +
                "\nBahasa: " + lang() + "\nTema: " + setting("theme", "kertas")
            copyText(diag)
        }, LinearLayout.LayoutParams(0, -2, 1f).apply { rightMargin = dp(8) })
        infoRow.addView(btn(t("Log unduhan", "Download log")) {
            val log = loadArr("download_log")
            val sb = StringBuilder()
            if (log.length() == 0) sb.append(t("Belum ada unduhan tercatat.", "No downloads recorded yet."))
            for (i in log.length() - 1 downTo maxOf(0, log.length() - 20)) {
                val d = log.getJSONObject(i)
                sb.append(fmtTime(d.optLong("time"))).append(" - ").append(d.optString("slot"))
                    .append("\n").append(d.optString("url")).append("\n\n")
            }
            AlertDialog.Builder(this).setTitle(t("Log unduhan", "Download log"))
                .setMessage(sb.toString()).setPositiveButton("OK", null).show()
        }, LinearLayout.LayoutParams(0, -2, 1f))

        val c4 = card(col)
        val verHead = row(c4)
        verHead.addView(logoView(40))
        verHead.addView(tv("MuseKu 1.0.1", 15f, ink, true))
        c4.addView(tv(t(
            "Aplikasi pihak ketiga buatan sendiri, bukan aplikasi resmi Meta. Akun Muse disiapkan dan login oleh pengguna sendiri.",
            "Independent third party app, not an official Meta app. Muse accounts are prepared and logged in by the user."), 13f, muted)
            .apply { setPadding(0, dp(6), 0, dp(10)) })
        c4.addView(btn(t("Cek update", "Check for updates"), true) { checkUpdate() },
            LinearLayout.LayoutParams(-1, -2))
    }

    private fun checkIp() {
        toast(t("Mengecek IP...", "Checking IP..."))
        Thread {
            var result = ""
            try {
                val conn = URL("https://api.ipify.org?format=json").openConnection() as HttpURLConnection
                conn.connectTimeout = 10000; conn.readTimeout = 10000
                val body = conn.inputStream.bufferedReader().readText()
                result = JSONObject(body).optString("ip")
            } catch (e: Exception) { result = "Error: " + (e.message ?: "") }
            handler.post {
                AlertDialog.Builder(this).setTitle(t("Cek IP", "IP check"))
                    .setMessage(t("IP publik jaringan aplikasi saat ini:\n", "Current app network public IP:\n") + result +
                        t("\n\nUntuk IP persis dari dalam slot WebView, buka slot lalu kunjungi api.ipify.org di sana.",
                            "\n\nFor the exact IP inside a WebView slot, open the slot and visit api.ipify.org there."))
                    .setPositiveButton("OK", null).show()
            }
        }.start()
    }

    private fun checkUpdate() {
        toast(t("Mengecek update...", "Checking for updates..."))
        Thread {
            var msg = ""
            var url: String? = null
            try {
                val conn = URL("https://api.github.com/repos/dandieoffice/museku/releases/latest")
                    .openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.setRequestProperty("User-Agent", "MuseKu")
                conn.connectTimeout = 10000; conn.readTimeout = 10000
                if (conn.responseCode == 404) {
                    msg = t("Belum ada rilis update di GitHub. Versi kamu 1.0.1 adalah versi terbaru yang terpasang.",
                        "No update release on GitHub yet. Your 1.0.1 is the installed version.")
                } else {
                    val o = JSONObject(conn.inputStream.bufferedReader().readText())
                    val tag = o.optString("tag_name").removePrefix("v")
                    val assets = o.optJSONArray("assets")
                    if (assets != null && assets.length() > 0)
                        url = assets.getJSONObject(0).optString("browser_download_url")
                    msg = if (tag == "1.0.1" || tag.isBlank())
                        t("Kamu sudah memakai versi terbaru 1.0.1.", "You are already on the latest 1.0.1.")
                    else t("Update tersedia: versi ", "Update available: version ") + tag +
                        t(". Unduh APK lalu instal menimpa versi lama, data slot tetap.",
                            ". Download the APK and install over the old version, slot data stays.")
                }
            } catch (e: Exception) {
                msg = t("Gagal cek update: ", "Update check failed: ") + (e.message ?: "")
            }
            handler.post {
                val b = AlertDialog.Builder(this).setTitle(t("Update MuseKu", "MuseKu update"))
                    .setMessage(msg).setPositiveButton("OK", null)
                if (url != null) b.setNeutralButton(t("Unduh APK", "Download APK")) { _, _ ->
                    try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (e: Exception) { }
                }
                b.show()
            }
        }.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            41 -> {
                val uris = mutableListOf<Uri>()
                data?.data?.let { uris.add(it) }
                data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
                fileCallback?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
                fileCallback = null
            }
            42 -> {
                if (resultCode == RESULT_OK && data?.data != null) {
                    try {
                        val text = contentResolver.openInputStream(data.data!!)?.bufferedReader()?.readText() ?: ""
                        val o = JSONObject(text)
                        o.optJSONArray("contents")?.let { saveArr("contents", it) }
                        o.optJSONArray("skills")?.let { saveArr("skills", it) }
                        o.optJSONArray("rooms")?.let { saveArr("rooms", it) }
                        o.optJSONArray("messages")?.let { saveArr("messages", it) }
                        talkRoomId = null
                        toast(t("Impor selesai", "Import done")); showTab("stok")
                    } catch (e: Exception) {
                        toast(t("Impor gagal: ", "Import failed: ") + (e.message ?: ""))
                    }
                }
            }
            43 -> {
                if (resultCode == RESULT_OK && data?.data != null && pendingExport != null) {
                    try {
                        contentResolver.openOutputStream(data.data!!)?.use { it.write(pendingExport!!.toByteArray()) }
                        toast(t("Ekspor selesai", "Export done"))
                    } catch (e: Exception) {
                        toast(t("Ekspor gagal: ", "Export failed: ") + (e.message ?: ""))
                    }
                    pendingExport = null
                }
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val id = openSlotId
        if (id != null) {
            val wv = webViews[id]
            if (wv != null && wv.canGoBack()) { wv.goBack(); return }
            showTab("akun"); return
        }
        super.onBackPressed()
    }

    override fun onPause() {
        super.onPause()
        CookieManager.getInstance().flush()
        if (setting("keepalive", "1") != "1") {
            for ((_, wv) in webViews) try { wv.onPause() } catch (e: Exception) { }
        }
    }

    override fun onResume() {
        super.onResume()
        for ((_, wv) in webViews) try { wv.onResume() } catch (e: Exception) { }
    }
}
