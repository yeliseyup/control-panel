package com.yeliseyup.controlpanel

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import org.json.JSONObject
import java.net.URL

@CloudstreamPlugin
class ControlPanelPlugin : Plugin() {

    private val PREFS = "yeliseyup_cp_prefs"
    private val KEY_ENABLED = "enabled_providers"
    private val KEY_FAV = "favorite_providers"
    private val KEY_HEALTH = "health_broken_cache"
    private val KEY_HEALTH_LOADED = "health_loaded"
    private val KEY_SEARCH_HISTORY = "search_history"
    private val KEY_FAV_CATS = "favorite_categories"
    private val KEY_PINNED = "pinned_providers"
    private val KEY_TEST_RESULTS = "test_results_cache"
    private val KEY_DOMAIN_CANDIDATES = "domain_candidates_cache"
    private val DOMAIN_CHANGES_URL = "https://raw.githubusercontent.com/yeliseyup/yeliseyup/builds/.github/data/domain-changes.json"
    private val HEALTH_URL = "https://raw.githubusercontent.com/yeliseyup/yeliseyup/builds/health_report.json"

    override fun load(context: Context) {
        openSettings = { ctx ->
            try {
                showControlPanel(ctx)
            } catch (e: Throwable) {
                Toast.makeText(ctx, "ControlPanel hata: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun fetchHealthBroken(ctx: Context): Set<String> {
        return try {
            val json = URL(HEALTH_URL).readText()
            val obj = JSONObject(json)
            val arr = obj.optJSONArray("broken_list") ?: return emptySet()
            val result = mutableSetOf<String>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                item.optString("internalName").takeIf { it.isNotEmpty() }?.let { result.add(it) }
            }
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putStringSet(KEY_HEALTH, result)
                .putBoolean(KEY_HEALTH_LOADED, true)
                .apply()
            result
        } catch (_: Throwable) {
            emptySet()
        }
    }

    private fun getCachedHealth(ctx: Context): Pair<Set<String>, Boolean> {
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val set = prefs.getStringSet(KEY_HEALTH, null)?.toSet() ?: emptySet()
        val loaded = prefs.getBoolean(KEY_HEALTH_LOADED, false)
        return set to loaded
    }

    private fun fetchDomainCandidates(): Map<String, String> {
        return try {
            val json = URL(DOMAIN_CHANGES_URL).readText()
            val obj = JSONObject(json)
            val arr = obj.optJSONArray("changes") ?: return emptyMap()
            val result = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val item = arr.getJSONObject(i)
                val p = item.optString("plugin").takeIf { it.isNotEmpty() } ?: continue
                val added = item.optJSONArray("added")
                if (added != null && added.length() > 0) {
                    result[p] = added.getString(0)
                }
            }
            result
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    private fun testUrl(url: String): Int {
        return try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36")
            val code = conn.responseCode
            conn.disconnect()
            code
        } catch (_: Throwable) {
            -1
        }
    }

    private fun showControlPanel(ctx: Context) {
        val providers = APIHolder.allProviders.sortedBy { it.name }
        val nameToProvider = LinkedHashMap<String, Any>()
        for (p in providers) if (!nameToProvider.containsKey(p.name)) nameToProvider[p.name] = p
        val allNames: List<String> = nameToProvider.keys.toList()

        val providerTypes = HashMap<String, List<TvType>>()
        val providerInfo = HashMap<String, String>()
        for (p in providers) {
            val types = try { p.supportedTypes.toList() } catch (_: Throwable) { emptyList<TvType>() }
            providerTypes[p.name] = types
            providerInfo[p.name] = try {
                "URL: ${p.mainUrl}\nDil: ${p.lang ?: "?"}\nDesteklenen: ${types.joinToString(", ") { it.name }}"
            } catch (_: Throwable) { "Bilgi yok" }
        }

        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = prefs.getStringSet(KEY_ENABLED, null)?.toMutableSet()
        val enabled: MutableSet<String> = if (stored == null) allNames.toMutableSet()
            else stored.filter { allNames.contains(it) }.toMutableSet()
        val favStored = prefs.getStringSet(KEY_FAV, null)?.toMutableSet() ?: mutableSetOf()
        val favorites: MutableSet<String> = favStored.filter { allNames.contains(it) }.toMutableSet()
        val searchHistory: MutableList<String> = (prefs.getStringSet(KEY_SEARCH_HISTORY, null) ?: emptySet()).toMutableList()
        val favCats: MutableSet<String> = (prefs.getStringSet(KEY_FAV_CATS, null) ?: emptySet()).toMutableSet()
        val pinned: MutableSet<String> = (prefs.getStringSet(KEY_PINNED, null) ?: emptySet()).toMutableSet()
        val testResults: MutableMap<String, String> = (prefs.getStringSet(KEY_TEST_RESULTS, null) ?: emptySet())
            .associate { it.substringBefore("=") to it.substringAfter("=") }.toMutableMap()
        var domainCandidates: Map<String, String> = emptyMap()
        Thread {
            try {
                domainCandidates = fetchDomainCandidates()
            } catch (_: Throwable) {}
        }.start()

        // Saglik durumu: once cache'ten oku (aninda dogru renk), arkada tazele
        val (cachedBroken, hasHealth) = getCachedHealth(ctx)
        var broken: Set<String> = cachedBroken
        Thread {
            fetchHealthBroken(ctx)
        }.start()

        val colorSecondary = TypedValue()
        ctx.theme.resolveAttribute(android.R.attr.textColorSecondary, colorSecondary, true)

        val search = EditText(ctx).apply {
            hint = "Ara... (${allNames.size} sağlayıcı)"
            setSingleLine(true)
            setPadding(24, 20, 24, 20)
        }

        val counter = TextView(ctx).apply {
            setPadding(24, 8, 24, 8)
            setTextColor(colorSecondary.data)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        var filtered: List<String> = allNames
        lateinit var adapter: BaseAdapter
        var onlyActive = false
        var sortMode = 0
        var activeCategory: TvType? = null
        var favOnlyCategories = false

        fun sortNames(list: List<String>): List<String> {
            val pinnedFirst = list.sortedWith(compareBy({ !pinned.contains(it) }, { it.lowercase() }))
            return when (sortMode) {
                1 -> pinnedFirst.sortedWith(compareBy({ !favorites.contains(it) }, { it.lowercase() }))
                2 -> pinnedFirst.sortedWith(compareBy({ !enabled.contains(it) }, { it.lowercase() }))
                else -> pinnedFirst
            }
        }

        fun updateCounter() {
            val aktif = enabled.size
            val pasif = allNames.size - aktif
            counter.text = "Aktif: $aktif · Pasif: $pasif · Favori: ${favorites.size} · Gösteriliyor: ${filtered.size}"
        }

        fun refreshFilter() {
            val q = search.text?.toString()?.trim()?.lowercase() ?: ""
            var list = allNames.filter { name ->
                val mq = q.isEmpty() || name.lowercase().contains(q)
                val mc = activeCategory == null || (providerTypes[name]?.contains(activeCategory) == true)
                val ma = !onlyActive || enabled.contains(name)
                val mf = !favOnlyCategories || (providerTypes[name]?.any { favCats.contains(it.name) } == true)
                mq && mc && ma && mf
            }
            filtered = sortNames(list)
            adapter.notifyDataSetChanged()
            updateCounter()
        }

        // Kategori sekmeleri (yatay kaydirilabilir)
        val tabScroll = HorizontalScrollView(ctx).apply {
            setPadding(8, 4, 8, 0)
            isHorizontalScrollBarEnabled = false
        }
        val tabRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val categories = listOf(
            "Hepsi" to null, "Film" to TvType.Movie, "Dizi" to TvType.TvSeries,
            "Anime" to TvType.Anime, "Canlı" to TvType.Live,
            "Belgesel" to TvType.Documentary, "Asya" to TvType.AsianDrama, "Çizgi" to TvType.Cartoon
        )
        val tabButtons = mutableListOf<Pair<Button, TvType?>>()
        fun refreshTabLabels() {
            for ((b, t) in tabButtons) {
                val base = categories.firstOrNull { it.second == t }?.first ?: ""
                b.text = if (t != null && favCats.contains(t.name)) "$base ★" else base
            }
        }
        for ((label, type) in categories) {
            val btn = Button(ctx).apply {
                text = label; textSize = 11f; setPadding(12, 2, 12, 2)
                setOnClickListener {
                    activeCategory = type
                    for ((b, t) in tabButtons) b.alpha = if (t == type) 1.0f else 0.5f
                    refreshFilter()
                }
                setOnLongClickListener {
                    if (type != null) {
                        if (favCats.contains(type.name)) favCats.remove(type.name) else favCats.add(type.name)
                        prefs.edit().putStringSet(KEY_FAV_CATS, favCats).apply()
                        refreshTabLabels()
                        Toast.makeText(ctx, if (favCats.contains(type.name)) "$label favori kategori" else "$label favoriden cikarildi", Toast.LENGTH_SHORT).show()
                        refreshFilter()
                    }
                    true
                }
            }
            btn.alpha = if (type == null) 1.0f else 0.5f
            tabButtons.add(btn to type)
            tabRow.addView(btn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        refreshTabLabels()
        tabScroll.addView(tabRow)

        // Aksiyon butonları
        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(8, 2, 8, 2)
        }
        val btnAll = Button(ctx).apply { text = "Tümünü Aç"; textSize = 11f }
        val btnNone = Button(ctx).apply { text = "Tümünü Kapat"; textSize = 11f }
        val btnClear = Button(ctx).apply { text = "Önbellek"; textSize = 11f }
        btnRow.addView(btnAll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(btnNone, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        btnRow.addView(btnClear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // Alt butonlar
        val optRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(8, 2, 8, 4)
        }
        val cbOnlyActive = CheckBox(ctx).apply { text = "Sadece aktif"; textSize = 11f }
        cbOnlyActive.setOnCheckedChangeListener { _, v -> onlyActive = v; refreshFilter() }
        val btnSort = Button(ctx).apply { text = "Sırala: A-Z"; textSize = 11f }
        btnSort.setOnClickListener {
            sortMode = (sortMode + 1) % 3
            btnSort.text = when (sortMode) {
                0 -> "Sırala: A-Z"; 1 -> "Sırala: Favori"; else -> "Sırala: Aktif"
            }
            refreshFilter()
        }
        val btnExport = Button(ctx).apply { text = "Export"; textSize = 11f }
        val btnImport = Button(ctx).apply { text = "Import"; textSize = 11f }
        val btnTestAll = Button(ctx).apply { text = "Test Et"; textSize = 11f }
        btnTestAll.setOnClickListener {
            Toast.makeText(ctx, "Tümü test ediliyor...", Toast.LENGTH_SHORT).show()
            Thread {
                for (n in filtered) {
                    val u = try { (nameToProvider[n] as? com.lagradost.cloudstream3.MainAPI)?.mainUrl ?: "" } catch (_: Throwable) { "" }
                    if (u.isNotEmpty()) {
                        val code = testUrl(u)
                        val res = if (code in 200..399) "200" else "$code"
                        testResults[n] = res
                    }
                }
                prefs.edit().putStringSet(KEY_TEST_RESULTS, testResults.map { "${it.key}=${it.value}" }.toSet()).apply()
            }.start()
        }
        val btnFavCat = Button(ctx).apply { text = "Fav. Kat."; textSize = 11f }
        btnFavCat.setOnClickListener {
            favOnlyCategories = !favOnlyCategories
            btnFavCat.alpha = if (favOnlyCategories) 1.0f else 0.5f
            refreshFilter()
        }
        btnFavCat.alpha = 0.5f
        optRow.addView(cbOnlyActive, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))
        optRow.addView(btnSort, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val btnTestClear = Button(ctx).apply {
            text = "Temizle"; textSize = 11f
            setOnClickListener {
                testResults.clear()
                prefs.edit().remove(KEY_TEST_RESULTS).apply()
                adapter.notifyDataSetChanged()
                Toast.makeText(ctx, "Test sonuclari temizlendi", Toast.LENGTH_SHORT).show()
            }
        }
        optRow.addView(btnTestAll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        optRow.addView(btnTestClear, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        optRow.addView(btnFavCat, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        optRow.addView(btnExport, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        optRow.addView(btnImport, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val listView = ListView(ctx).apply { dividerHeight = 1 }

        adapter = object : BaseAdapter() {
            override fun getCount() = filtered.size
            override fun getItem(pos: Int) = filtered[pos]
            override fun getItemId(pos: Int) = pos.toLong()

            override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
                val name = filtered[pos]
                val row = (convertView as? LinearLayout) ?: LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(16, 8, 16, 8)
                }
                val tv = (row.getChildAt(0) as? TextView) ?: TextView(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                // Saglik durumu noktasi + pin + test sonucu
                val dot = when {
                    !hasHealth -> "⚪ "
                    broken.contains(name) -> "🔴 "
                    else -> "🟢 "
                }
                val tr = testResults[name]
                val testMark = when {
                    tr == null -> ""
                    tr == "200" -> " [✓]"
                    else -> " [?]"
                }
                val pinMark = if (pinned.contains(name)) "📌 " else ""
                tv.text = dot + pinMark + (if (favorites.contains(name)) "★ " else "") + name + testMark
                tv.setOnLongClickListener {
                    AlertDialog.Builder(ctx)
                        .setTitle(name)
                        .setMessage(providerInfo[name] ?: "Bilgi yok")
                        .setPositiveButton("Kapat", null)
                        .show()
                    true
                }
                val sw = (row.getChildAt(1) as? Switch) ?: Switch(ctx)
                sw.setOnCheckedChangeListener(null)
                sw.tag = name
                sw.isChecked = enabled.contains(name)
                sw.setOnCheckedChangeListener { _, isChecked ->
                    val n = sw.tag as? String ?: return@setOnCheckedChangeListener
                    if (isChecked) enabled.add(n) else enabled.remove(n)
                    prefs.edit().putStringSet(KEY_ENABLED, enabled).apply()
                    updateCounter()
                }
                val favBtn = (row.getChildAt(2) as? Button) ?: Button(ctx).apply {
                    textSize = 14f; setPadding(8, 0, 8, 0); minWidth = 0; minimumWidth = 0
                }
                favBtn.text = if (favorites.contains(name)) "★" else "☆"
                favBtn.setOnClickListener {
                    if (favorites.contains(name)) favorites.remove(name) else favorites.add(name)
                    prefs.edit().putStringSet(KEY_FAV, favorites).apply()
                    refreshFilter()
                }
                val testBtn = (row.getChildAt(3) as? Button) ?: Button(ctx).apply {
                    text = "⚡"; textSize = 12f; setPadding(4, 0, 4, 0); minWidth = 0; minimumWidth = 0
                }
                testBtn.setOnClickListener {
                    val u = try { (nameToProvider[name] as? com.lagradost.cloudstream3.MainAPI)?.mainUrl ?: "" } catch (_: Throwable) { "" }
                    if (u.isNotEmpty()) {
                        Thread {
                            val code = testUrl(u)
                            val res = if (code in 200..399) "200" else "$code"
                            testResults[name] = res
                            prefs.edit().putStringSet(KEY_TEST_RESULTS, testResults.map { "${it.key}=${it.value}" }.toSet()).apply()
                            tv.post {
                                adapter.notifyDataSetChanged()
                                if (code !in 200..399) {
                                    val candidate = domainCandidates[name] ?: domainCandidates[name.lowercase()]
                                    val msg = if (candidate != null) {
                                        "Site erişilemiyor (kod: $code).\n\nBulunan aday domain: $candidate\n\nKopyalamak için Kopyala'ya bas."
                                    } else {
                                        "Site erişilemiyor (kod: $code).\n\nBu eklenti için aday domain bulunamadı."
                                    }
                                    AlertDialog.Builder(ctx)
                                        .setTitle("Aday Domain - $name")
                                        .setMessage(msg)
                                        .setPositiveButton("Kopyala") { _, _ ->
                                            val cb = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                            cb.setPrimaryClip(android.content.ClipData.newPlainText("domain", candidate ?: u))
                                            Toast.makeText(ctx, "Kopyalandı", Toast.LENGTH_SHORT).show()
                                        }
                                        .setNegativeButton("Kapat", null)
                                        .show()
                                }
                            }
                        }.start()
                    }
                }
                testBtn.setOnLongClickListener {
                    if (pinned.contains(name)) pinned.remove(name) else pinned.add(name)
                    prefs.edit().putStringSet(KEY_PINNED, pinned).apply()
                    refreshFilter()
                    true
                }
                if (row.childCount == 0) {
                    row.addView(tv)
                    row.addView(sw)
                    row.addView(favBtn, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                    row.addView(testBtn, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ))
                }
                return row
            }
        }
        listView.adapter = adapter

        val historyRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(8, 0, 8, 0)
        }
        fun refreshHistoryChips() {
            historyRow.removeAllViews()
            if (search.text.isNullOrEmpty()) {
                for (h in searchHistory.take(5)) {
                    val chip = Button(ctx).apply {
                        text = h; textSize = 10f; setPadding(8, 0, 8, 0)
                        setOnClickListener {
                            search.setText(h)
                            search.setSelection(h.length)
                        }
                    }
                    historyRow.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
            }
        }
        refreshHistoryChips()

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                refreshFilter()
                refreshHistoryChips()
                val q = s?.toString()?.trim() ?: ""
                if (q.length >= 2) {
                    if (searchHistory.contains(q)) searchHistory.remove(q)
                    searchHistory.add(0, q)
                    while (searchHistory.size > 5) searchHistory.removeAt(searchHistory.size - 1)
                    prefs.edit().putStringSet(KEY_SEARCH_HISTORY, searchHistory.toSet()).apply()
                }
            }
        })

        btnAll.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Tümünü Aç")
                .setMessage("${filtered.size} sağlayıcının tümünü açmak istediğinize emin misiniz?")
                .setPositiveButton("Evet") { _, _ ->
                    enabled.addAll(filtered)
                    prefs.edit().putStringSet(KEY_ENABLED, enabled).apply()
                    adapter.notifyDataSetChanged(); updateCounter()
                }
                .setNegativeButton("İptal", null)
                .show()
        }
        btnNone.setOnClickListener {
            AlertDialog.Builder(ctx)
                .setTitle("Tümünü Kapat")
                .setMessage("${filtered.size} sağlayıcının tümünü kapatmak istediğinize emin misiniz?")
                .setPositiveButton("Evet") { _, _ ->
                    for (n in filtered) enabled.remove(n)
                    prefs.edit().putStringSet(KEY_ENABLED, enabled).apply()
                    adapter.notifyDataSetChanged(); updateCounter()
                }
                .setNegativeButton("İptal", null)
                .show()
        }
        btnClear.setOnClickListener {
            var total = 0L
            try {
                total = ctx.cacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
                ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            } catch (_: Throwable) {}
            Toast.makeText(ctx, "Önbellek temizlendi (${total / 1024} KB)", Toast.LENGTH_SHORT).show()
        }

        btnExport.setOnClickListener {
            val json = "{\"enabled\":[${enabled.joinToString(",") { "\"$it\"" }}]," +
                    "\"favorites\":[${favorites.joinToString(",") { "\"$it\"" }}]}"
            AlertDialog.Builder(ctx)
                .setTitle("Export (kopyala)")
                .setMessage(json)
                .setPositiveButton("Kapat", null)
                .show()
        }

        btnImport.setOnClickListener {
            val input = EditText(ctx).apply { hint = "JSON yapıştır" }
            AlertDialog.Builder(ctx)
                .setTitle("Import")
                .setView(input)
                .setPositiveButton("Yükle") { _, _ ->
                    try {
                        val txt = input.text.toString()
                        val regexEnabled = Regex("\"enabled\"\\s*:\\s*\\[([^\\]]*)\\]")
                        val regexFav = Regex("\"favorites\"\\s*:\\s*\\[([^\\]]*)\\]")
                        val enMatch = regexEnabled.find(txt)
                        if (enMatch != null) {
                            val names = enMatch.groupValues[1].split(",").map { it.trim().trim('"') }.filter { it.isNotEmpty() }
                            enabled.clear(); enabled.addAll(names.filter { allNames.contains(it) })
                            prefs.edit().putStringSet(KEY_ENABLED, enabled).apply()
                        }
                        val fvMatch = regexFav.find(txt)
                        if (fvMatch != null) {
                            val names = fvMatch.groupValues[1].split(",").map { it.trim().trim('"') }.filter { it.isNotEmpty() }
                            favorites.clear(); favorites.addAll(names.filter { allNames.contains(it) })
                            prefs.edit().putStringSet(KEY_FAV, favorites).apply()
                        }
                        refreshFilter()
                        Toast.makeText(ctx, "Import tamam", Toast.LENGTH_SHORT).show()
                    } catch (e: Throwable) {
                        Toast.makeText(ctx, "Import hata: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("İptal", null)
                .show()
        }

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(8, 8, 8, 8)
        }
        root.addView(counter)
        root.addView(search)
        root.addView(historyRow)
        root.addView(tabScroll)
        root.addView(btnRow)
        root.addView(optRow)
        root.addView(listView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))

        updateCounter()

        AlertDialog.Builder(ctx)
            .setTitle("Yeliseyup Kontrol Paneli (${allNames.size})")
            .setView(root)
            .setPositiveButton("Kapat", null)
            .show()
    }
}
