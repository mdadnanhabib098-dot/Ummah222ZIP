package com.jahangir.islamiapp

import android.app.Application
import android.media.MediaPlayer
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- Data ----------------

data class SurahInfo(
    val number: Int,
    val name: String,
    val englishName: String,
    val englishNameTranslation: String,
    val ayahCount: Int,
    val revelationType: String
)

data class AyahItem(
    val numberInSurah: Int,
    val globalNumber: Int,
    val arabic: String,
    val bengali: String,
    val audioUrl: String
)

data class PrayerTimings(
    val fajr: String,
    val sunrise: String,
    val dhuhr: String,
    val asr: String,
    val maghrib: String,
    val isha: String,
    val hijriText: String,
    val gregorianText: String
)

data class DuaItem(val arabic: String, val bengali: String, val source: String)

data class QAItem(val question: String, val answer: String)

data class WordItem(val arabic: String, val bengali: String)

data class WordPair(val arabic: String, val bengali: String)

data class FatihaAyah(
    val number: Int,
    val arabic: String,
    val bengali: String,
    val words: List<WordPair>
)

fun bnDigits(input: String): String {
    val map = mapOf(
        '0' to '০', '1' to '১', '2' to '২', '3' to '৩', '4' to '৪',
        '5' to '৫', '6' to '৬', '7' to '৭', '8' to '৮', '9' to '৯'
    )
    return input.map { map[it] ?: it }.joinToString("")
}

fun cleanTime(raw: String): String = raw.substringBefore(" ").trim()

suspend fun httpGet(urlText: String): String = withContext(Dispatchers.IO) {
    val conn = (URL(urlText).openConnection() as HttpURLConnection).apply {
        requestMethod = "GET"
        connectTimeout = 15000
        readTimeout = 20000
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "IslamiApp/1.0")
        setRequestProperty("Accept", "application/json")
    }
    try {
        if (conn.responseCode != HttpURLConnection.HTTP_OK) {
            throw Exception("HTTP " + conn.responseCode)
        }
        conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    } finally {
        conn.disconnect()
    }
}

// ---------------- ViewModel ----------------

class IslamiViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("islami_app", 0)

    private val _surahs = MutableStateFlow<List<SurahInfo>>(emptyList())
    val surahs: StateFlow<List<SurahInfo>> = _surahs.asStateFlow()
    private val _surahLoading = MutableStateFlow(false)
    val surahLoading: StateFlow<Boolean> = _surahLoading.asStateFlow()
    private val _surahError = MutableStateFlow<String?>(null)
    val surahError: StateFlow<String?> = _surahError.asStateFlow()

    private val _selectedSurah = MutableStateFlow<SurahInfo?>(null)
    val selectedSurah: StateFlow<SurahInfo?> = _selectedSurah.asStateFlow()
    private val _ayahs = MutableStateFlow<List<AyahItem>>(emptyList())
    val ayahs: StateFlow<List<AyahItem>> = _ayahs.asStateFlow()
    private val _ayahLoading = MutableStateFlow(false)
    val ayahLoading: StateFlow<Boolean> = _ayahLoading.asStateFlow()
    private val _ayahError = MutableStateFlow<String?>(null)
    val ayahError: StateFlow<String?> = _ayahError.asStateFlow()

    private val _playingKey = MutableStateFlow<Int?>(null)
    val playingKey: StateFlow<Int?> = _playingKey.asStateFlow()
    private val _audioError = MutableStateFlow<String?>(null)
    val audioError: StateFlow<String?> = _audioError.asStateFlow()

    private val _prayer = MutableStateFlow<PrayerTimings?>(null)
    val prayer: StateFlow<PrayerTimings?> = _prayer.asStateFlow()
    private val _prayerLoading = MutableStateFlow(false)
    val prayerLoading: StateFlow<Boolean> = _prayerLoading.asStateFlow()
    private val _prayerError = MutableStateFlow<String?>(null)
    val prayerError: StateFlow<String?> = _prayerError.asStateFlow()
    private val _prayerNote = MutableStateFlow<String?>(null)
    val prayerNote: StateFlow<String?> = _prayerNote.asStateFlow()

    var city by mutableStateOf(prefs.getString("city", "Dhaka") ?: "Dhaka")
    var country by mutableStateOf(prefs.getString("country", "Bangladesh") ?: "Bangladesh")

    private var player: MediaPlayer? = null

    fun loadSurahs() {
        if (_surahs.value.isNotEmpty() || _surahLoading.value) return
        _surahLoading.value = true
        _surahError.value = null
        viewModelScope.launch {
            try {
                val json = httpGet("https://api.alquran.cloud/v1/surah")
                val data = JSONObject(json).getJSONArray("data")
                val list = ArrayList<SurahInfo>()
                for (i in 0 until data.length()) {
                    val o = data.getJSONObject(i)
                    list.add(
                        SurahInfo(
                            number = o.optInt("number"),
                            name = o.optString("name"),
                            englishName = o.optString("englishName"),
                            englishNameTranslation = o.optString("englishNameTranslation"),
                            ayahCount = o.optInt("numberOfAyahs"),
                            revelationType = o.optString("revelationType")
                        )
                    )
                }
                _surahs.value = list
            } catch (e: Exception) {
                _surahError.value = "সূরার তালিকা আনা যায়নি। ইন্টারনেট সংযোগ দেখুন।"
            }
            _surahLoading.value = false
        }
    }

    fun selectSurah(surah: SurahInfo) {
        stopAudio()
        _selectedSurah.value = surah
        _ayahs.value = emptyList()
        _ayahError.value = null
        _ayahLoading.value = true
        viewModelScope.launch {
            try {
                val url = "https://api.alquran.cloud/v1/surah/" + surah.number +
                    "/editions/quran-uthmani,bn.bengali,ar.alafasy"
                val root = JSONObject(httpGet(url))
                val data = root.get("data")
                val arabic = HashMap<Int, String>()
                val bengali = HashMap<Int, String>()
                val audio = HashMap<Int, String>()
                val global = HashMap<Int, Int>()
                fun parseEdition(obj: JSONObject) {
                    val ident = obj.optJSONObject("edition")?.optString("identifier") ?: ""
                    val ayahs = obj.optJSONArray("ayahs") ?: return
                    for (i in 0 until ayahs.length()) {
                        val a = ayahs.getJSONObject(i)
                        val n = a.optInt("numberInSurah", 0)
                        if (n == 0) continue
                        when (ident) {
                            "quran-uthmani" -> arabic[n] = a.optString("text")
                            "bn.bengali" -> bengali[n] = a.optString("text")
                            "ar.alafasy" -> {
                                var u = a.optString("audio")
                                if (u.isBlank()) u = a.optString("audioSecondary")
                                val g = a.optInt("number", 0)
                                if (u.isBlank() && g > 0) {
                                    u = "https://cdn.islamic.network/quran/audio/128/ar.alafasy/$g.mp3"
                                }
                                audio[n] = u
                                global[n] = g
                            }
                        }
                    }
                }
                if (data is JSONArray) {
                    for (i in 0 until data.length()) parseEdition(data.getJSONObject(i))
                } else if (data is JSONObject) {
                    parseEdition(data)
                }
                _ayahs.value = arabic.keys.sorted().map { n ->
                    AyahItem(n, global[n] ?: 0, arabic[n] ?: "", bengali[n] ?: "", audio[n] ?: "")
                }
                if (_ayahs.value.isEmpty()) {
                    _ayahError.value = "এই সূরার আয়াত আনা যায়নি। আবার চেষ্টা করুন।"
                }
            } catch (e: Exception) {
                _ayahError.value = "আয়াত আনা যায়নি। ইন্টারনেট সংযোগ দেখুন।"
            }
            _ayahLoading.value = false
        }
    }

    fun backToSurahList() {
        stopAudio()
        _selectedSurah.value = null
        _ayahs.value = emptyList()
        _ayahError.value = null
    }

    fun playAyah(ayah: AyahItem) {
        if (_playingKey.value == ayah.numberInSurah) {
            stopAudio()
            return
        }
        stopAudio()
        _audioError.value = null
        if (ayah.audioUrl.isBlank()) {
            _audioError.value = "এই আয়াতের অডিও পাওয়া যায়নি।"
            return
        }
        try {
            val mp = MediaPlayer()
            player = mp
            mp.setDataSource(ayah.audioUrl)
            mp.setOnPreparedListener {
                it.start()
                _playingKey.value = ayah.numberInSurah
            }
            mp.setOnCompletionListener { stopAudio() }
            mp.setOnErrorListener { _, _, _ ->
                _audioError.value = "অডিও চালানো যায়নি। ইন্টারনেট সংযোগ দেখুন।"
                _playingKey.value = null
                true
            }
            mp.prepareAsync()
        } catch (e: Exception) {
            _audioError.value = "অডিও চালানো যায়নি। ইন্টারনেট সংযোগ দেখুন।"
        }
    }

    fun stopAudio() {
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (e: Exception) {
        }
        player = null
        _playingKey.value = null
    }

    override fun onCleared() {
        stopAudio()
        super.onCleared()
    }

    fun loadPrayer() {
        if (_prayerLoading.value) return
        _prayerLoading.value = true
        _prayerError.value = null
        viewModelScope.launch {
            try {
                val cityEnc = URLEncoder.encode(city.trim(), "UTF-8")
                val countryEnc = URLEncoder.encode(country.trim(), "UTF-8")
                val url = "https://api.aladhan.com/v1/timingsByCity?city=$cityEnc&country=$countryEnc&method=1"
                val root = JSONObject(httpGet(url))
                val data = root.getJSONObject("data")
                val t = data.getJSONObject("timings")
                val date = data.getJSONObject("date")
                val hijri = date.getJSONObject("hijri")
                val hijriText = bnDigits(hijri.optString("day")) + " " +
                    hijri.getJSONObject("month").optString("en") + " " +
                    bnDigits(hijri.optString("year")) + " হিজরি"
                val timings = PrayerTimings(
                    fajr = cleanTime(t.optString("Fajr")),
                    sunrise = cleanTime(t.optString("Sunrise")),
                    dhuhr = cleanTime(t.optString("Dhuhr")),
                    asr = cleanTime(t.optString("Asr")),
                    maghrib = cleanTime(t.optString("Maghrib")),
                    isha = cleanTime(t.optString("Isha")),
                    hijriText = hijriText,
                    gregorianText = date.optString("readable")
                )
                _prayer.value = timings
                _prayerNote.value = null
                prefs.edit()
                    .putString("city", city.trim())
                    .putString("country", country.trim())
                    .putString("prayer_fajr", timings.fajr)
                    .putString("prayer_sunrise", timings.sunrise)
                    .putString("prayer_dhuhr", timings.dhuhr)
                    .putString("prayer_asr", timings.asr)
                    .putString("prayer_maghrib", timings.maghrib)
                    .putString("prayer_isha", timings.isha)
                    .putString("prayer_hijri", timings.hijriText)
                    .putString("prayer_gregorian", timings.gregorianText)
                    .putLong("prayer_saved_at", System.currentTimeMillis())
                    .apply()
            } catch (e: Exception) {
                val cached = loadCachedPrayer()
                if (cached != null) {
                    _prayer.value = cached.first
                    _prayerNote.value = "ইন্টারনেট নেই। সর্বশেষ আপডেট: " + cached.second
                    _prayerError.value = null
                } else {
                    _prayerError.value = "নামাজের সময় আনা যায়নি। ইন্টারনেট সংযোগ দেখুন।"
                }
            }
            _prayerLoading.value = false
        }
    }

    private fun loadCachedPrayer(): Pair<PrayerTimings, String>? {
        val fajr = prefs.getString("prayer_fajr", null) ?: return null
        val savedAt = prefs.getLong("prayer_saved_at", 0L)
        val savedText = if (savedAt > 0) {
            SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.US).format(Date(savedAt))
        } else {
            ""
        }
        return Pair(
            PrayerTimings(
                fajr = fajr,
                sunrise = prefs.getString("prayer_sunrise", "") ?: "",
                dhuhr = prefs.getString("prayer_dhuhr", "") ?: "",
                asr = prefs.getString("prayer_asr", "") ?: "",
                maghrib = prefs.getString("prayer_maghrib", "") ?: "",
                isha = prefs.getString("prayer_isha", "") ?: "",
                hijriText = prefs.getString("prayer_hijri", "") ?: "",
                gregorianText = prefs.getString("prayer_gregorian", "") ?: ""
            ),
            bnDigits(savedText)
        )
    }

    // Tasbih counter (persisted)
    private val _tasbihCount = MutableStateFlow(prefs.getInt("tasbih_count", 0))
    val tasbihCount: StateFlow<Int> = _tasbihCount.asStateFlow()
    private val _tasbihDhikr = MutableStateFlow(prefs.getString("tasbih_dhikr", "সুবহানাল্লাহ") ?: "সুবহানাল্লাহ")
    val tasbihDhikr: StateFlow<String> = _tasbihDhikr.asStateFlow()
    private val _tasbihTarget = MutableStateFlow(prefs.getInt("tasbih_target", 33))
    val tasbihTarget: StateFlow<Int> = _tasbihTarget.asStateFlow()

    fun tasbihTap() {
        _tasbihCount.value = _tasbihCount.value + 1
        prefs.edit().putInt("tasbih_count", _tasbihCount.value).apply()
    }

    fun tasbihReset() {
        _tasbihCount.value = 0
        prefs.edit().putInt("tasbih_count", 0).apply()
    }

    fun tasbihSelect(dhikr: String) {
        _tasbihDhikr.value = dhikr
        prefs.edit().putString("tasbih_dhikr", dhikr).apply()
    }

    fun tasbihSetTarget(target: Int) {
        _tasbihTarget.value = target
        prefs.edit().putInt("tasbih_target", target).apply()
    }
}

// ---------------- Dua list (offline) ----------------

val DUA_LIST = listOf(
    DuaItem(
        arabic = "اللَّهُمَّ بِاسْمِكَ أَمُوتُ وَأَحْيَا",
        bengali = "হে আল্লাহ, তোমার নামেই আমি ঘুমাই, তোমার নামেই জাগি।",
        source = "ঘুমের দোয়া — সহীহ আল-বুখারী ৬৩২৫"
    ),
    DuaItem(
        arabic = "الْحَمْدُ لِلَّهِ الَّذِي أَحْيَانَا بَعْدَ مَا أَمَاتَنَا وَإِلَيْهِ النُّشُورُ",
        bengali = "সমস্ত প্রশংসা আল্লাহর, যিনি আমাদের ঘুমের পর জাগালেন, আর তাঁর কাছেই ফিরে যেতে হবে।",
        source = "ঘুম থেকে ওঠার দোয়া — সহীহ আল-বুখারী ৬৩১২"
    ),
    DuaItem(
        arabic = "بِسْمِ اللَّهِ",
        bengali = "আল্লাহর নামে।",
        source = "খাওয়ার আগে — সহীহ আল-বুখারী ৫৩৭৬"
    ),
    DuaItem(
        arabic = "مَنْ كَانَ يُؤْمِنُ بِاللَّهِ وَالْيَوْمِ الْآخِرِ فَلْيَقُلْ خَيْرًا أَوْ لِيَصْمُتْ",
        bengali = "যে আল্লাহ ও শেষ দিনের প্রতি ঈমান রাখে, সে যেন ভালো কথা বলে, না হয় চুপ থাকে।",
        source = "হাদিস — সহীহ আল-বুখারী ৬০১৮"
    ),
    DuaItem(
        arabic = "الطُّهُورُ شَطْرُ الْإِيمَانِ",
        bengali = "পবিত্রতা ঈমানের অর্ধেক।",
        source = "হাদিস — সহীহ মুসলিম ২২৩"
    ),
    DuaItem(
        arabic = "تَبَسُّمُكَ فِي وَجْهِ أَخِيكَ لَكَ صَدَقَةٌ",
        bengali = "তোমার ভাইয়ের মুখে তোমার হাসি তোমার জন্য সদকা।",
        source = "হাদিস — জামি‘ আত-তিরমিযী ১৯৫৬"
    ),
    DuaItem(
        arabic = "لَا يُؤْمِنُ أَحَدُكُمْ حَتَّى يُحِبَّ لِأَخِيهِ مَا يُحِبُّ لِنَفْسِهِ",
        bengali = "তোমাদের কেউ ততক্ষণ মুমিন হবে না, যতক্ষণ সে তার ভাইয়ের জন্য তা-ই ভালোবাসবে, যা সে নিজের জন্য ভালোবাসে।",
        source = "হাদিস — সহীহ আল-বুখারী ১৩"
    ),
    DuaItem(
        arabic = "خَيْرُكُمْ مَنْ تَعَلَّمَ الْقُرْآنَ وَعَلَّمَهُ",
        bengali = "তোমাদের মধ্যে সেরা সেই ব্যক্তি, যে কুরআন শেখে ও শেখায়।",
        source = "হাদিস — সহীহ আল-বুখারী ৫০২৭"
    )
)


val TASBIH_LIST = listOf(
    "সুবহানাল্লাহ",
    "আলহামদুলিল্লাহ",
    "আল্লাহু আকবার",
    "আস্তাগফিরুল্লাহ",
    "লা ইলাহা ইল্লাল্লাহ",
    "সুবহানাল্লাহি ওয়া বিহামদিহি"
)

val QA_LIST = listOf(
    QAItem(
        "ওযু কীভাবে ভাঙে?",
        "প্রস্রাব-পায়খানা হলে, বায়ু বের হলে, গভীর ঘুম বা অজ্ঞান হলে ওযু ভেঙে যায়। তখন আবার ওযু করে নামাজ পড়তে হয়।"
    ),
    QAItem(
        "তায়াম্মুম কীভাবে করে?",
        "পানি না পেলে, বা পানি ব্যবহার করলে ক্ষতি হওয়ার আশঙ্কা থাকলে পবিত্র মাটি বা ধুলোয় হাত মেরে মুখ ও দুই হাত মাসেহ করে তায়াম্মুম করা যায়। বিস্তারিত নিয়ম আলেমের কাছে জেনে নিন।"
    ),
    QAItem(
        "যাকাত কী?",
        "যাকাত ইসলামের একটি ফরজ ইবাদত। নির্দিষ্ট পরিমাণ (নিসাব) সম্পদ এক বছর নিজের কাছে থাকলে তার একটি অংশ গরিব-মিসকিনসহ নির্ধারিত খাতে দিতে হয়। সাধারণত নগদ অর্থের ক্ষেত্রে ২.৫% ধরা হয়। সঠিক নিসাব ও হিসাব আলেমের কাছে জেনে নিন।"
    ),
    QAItem(
        "রোজা কীভাবে ভাঙে?",
        "ইচ্ছা করে খাওয়া-পান করা বা এ ধরনের কাজে রোজা ভেঙে যায়। ভুলে খেয়ে ফেললে রোজা ভাঙে না; মনে পড়লেই খাওয়া বন্ধ করে রোজা চালিয়ে যেতে হয়।"
    ),
    QAItem(
        "জানাজার নামাজ কীভাবে পড়ে?",
        "জানাজার নামাজে চার তাকবির বলা হয়। প্রথম তাকবিরের পর সানা, দ্বিতীয় তাকবিরের পর দরুদ, তৃতীয় তাকবিরের পর মৃত ব্যক্তির জন্য দোয়া পড়া হয়, আর চতুর্থ তাকবিরের পর সালাম ফেরানো হয়।"
    ),
    QAItem(
        "ঘরে ঢোকার সময় কী করব?",
        "ঘরে ঢোকার সময় বিসমিল্লাহ বলা ও ঘরের লোকদের সালাম দেওয়া ভালো আমল।"
    ),
    QAItem(
        "ঘর থেকে বের হওয়ার দোয়া কী?",
        "বিসমিল্লাহি তাওয়াক্কালতু আলাল্লাহি, ওয়া লা হাওলা ওয়া লা কুওয়াতা ইল্লা বিল্লাহ — অর্থ: আল্লাহর নামে, আল্লাহর ওপর ভরসা করলাম। আল্লাহ ছাড়া কোনো শক্তি নেই। (সুনান আবু দাউদ ৫০৯৫)"
    ),
    QAItem(
        "নামাজে মনোযোগ না আসলে কী করব?",
        "ধীরে ধীরে ও অর্থ বুঝে পড়ার চেষ্টা করুন, নামাজের আগে মনকে শান্ত করুন এবং আল্লাহর সামনে দাঁড়াচ্ছেন — এই অনুভূতি মনে রাখুন। মনোযোগ ধীরে ধীরে বাড়ে, হতাশ হবেন না।"
    ),
    QAItem(
        "কাযা নামাজ কী?",
        "কোনো ফরজ নামাজ সময়মতো পড়া না হলে পরে সেটা পড়ে নেওয়াকেই কাযা বলে। মনে পড়লে বা সুযোগ হলেই কাযা পড়ে নেওয়া উচিত।"
    ),
    QAItem(
        "সিজদায়ে সাহু কখন দিতে হয়?",
        "নামাজে কোনো ভুল হলে, যেমন ওয়াজিব ছুটে গেলে, শেষ বৈঠকে সিজদায়ে সাহু দিয়ে ভুল সংশোধন করা হয়। ঠিক কখন দিতে হবে, তা বিস্তারিতভাবে আলেমের কাছে জেনে নিন।"
    ),
    QAItem(
        "গোসল কখন ফরজ হয়?",
        "জানাবাত হলে এবং হায়েজ বা নিফাস শেষ হলে গোসল ফরজ হয়। গোসল করে পবিত্র হয়ে নামাজ পড়তে হয়।"
    ),
    QAItem(
        "মসজিদে ঢোকার দোয়া কী?",
        "আল্লাহুম্মাফতাহ লি আবওয়াবা রহমাতিক — অর্থ: হে আল্লাহ, আমার জন্য তোমার রহমতের দরজাগুলো খুলে দাও।"
    ),
    QAItem(
        "খাওয়ার পর কী বলব?",
        "আলহামদুলিল্লাহিল্লাযি আতআমানা ওয়া সাকানা ওয়া জাআলানা মুসলিমিন — অর্থ: সমস্ত প্রশংসা আল্লাহর, যিনি আমাদের খাওয়ালেন, পান করালেন এবং মুসলিম বানালেন।"
    ),
    QAItem(
        "রাগ হলে কী করব?",
        "আউযু বিল্লাহি মিনাশ শাইতানির রাজিম পড়ুন, ওযু করুন বা জায়গা বদলে নিন। দাঁড়িয়ে থাকলে বসে যান। রাগ কমে আসবে, ইনশাআল্লাহ।"
    ),
    QAItem(
        "তাওবা কীভাবে করব?",
        "গুনাহ ছেড়ে দিন, আন্তরিকভাবে অনুতপ্ত হোন, আর কখনো না করার দৃঢ় সংকল্প করুন এবং আল্লাহর কাছে ক্ষমা চান। আল্লাহ ক্ষমাশীল, তিনি তাওবা কবুল করেন।"
    )
)

val WORD_LIST = listOf(
    WordItem("الله", "আল্লাহ — একমাত্র উপাস্য"),
    WordItem("رب", "রব — প্রতিপালক"),
    WordItem("الرحمن", "রহমান — পরম করুণাময়"),
    WordItem("الرحيم", "রহীম — অতি দয়ালু"),
    WordItem("سلام", "সালাম — শান্তি"),
    WordItem("إيمان", "ঈমান — বিশ্বাস"),
    WordItem("كتاب", "কিতাব — গ্রন্থ, বই"),
    WordItem("نور", "নূর — আলো"),
    WordItem("جنة", "জান্নাত — স্বর্গ, বাগান"),
    WordItem("جهنم", "জাহান্নাম — নরক"),
    WordItem("صبر", "সবর — ধৈর্য"),
    WordItem("شكر", "শুকর — কৃতজ্ঞতা"),
    WordItem("توبة", "তাওবা — অনুতাপ, ফিরে আসা"),
    WordItem("دنيا", "দুনিয়া — পার্থিব জীবন"),
    WordItem("آخرة", "আখিরাত — পরকাল"),
    WordItem("نبي", "নবী — নবী"),
    WordItem("رسول", "রাসূল — প্রেরিত, রাসূল"),
    WordItem("ملائكة", "মালাইকা — ফেরেশতাগণ"),
    WordItem("شيطان", "শয়তান — শয়তান"),
    WordItem("كافر", "কাফির — অস্বীকারকারী"),
    WordItem("مؤمن", "মুমিন — বিশ্বাসী, ঈমানদার"),
    WordItem("صلاة", "সালাত — নামাজ"),
    WordItem("زكاة", "যাকাত — নির্ধারিত দান"),
    WordItem("صيام", "সিয়াম — রোজা"),
    WordItem("حج", "হজ্জ — হজ্জ"),
    WordItem("هداية", "হিদায়াত — সঠিক পথনির্দেশ"),
    WordItem("رحمة", "রহমত — দয়া, করুণা"),
    WordItem("مغفرة", "মাগফিরাত — ক্ষমা"),
    WordItem("جهاد", "জিহাদ — আল্লাহর পথে চেষ্টা ও সংগ্রাম"),
    WordItem("قرآن", "কুরআন — পঠিত গ্রন্থ, কুরআন"),
    WordItem("آية", "আয়াত — নিদর্শন, আয়াত"),
    WordItem("سورة", "সূরা — অধ্যায়"),
    WordItem("حق", "হক — সত্য, অধিকার"),
    WordItem("باطل", "বাতিল — মিথ্যা, বাতিল"),
    WordItem("نفس", "নফস — আত্মা, প্রবৃত্তি"),
    WordItem("قلب", "কলব — অন্তর, হৃদয়"),
    WordItem("رزق", "রিযিক — জীবিকা"),
    WordItem("دعاء", "দোয়া — প্রার্থনা"),
    WordItem("عبادة", "ইবাদত — উপাসনা")
)

val FATIHA_LIST = listOf(
    FatihaAyah(
        1,
        "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ",
        "পরম করুণাময়, অতি দয়ালু আল্লাহর নামে।",
        listOf(
            WordPair("بِسْمِ", "নামে"),
            WordPair("اللَّهِ", "আল্লাহর"),
            WordPair("الرَّحْمَٰنِ", "পরম করুণাময়ের"),
            WordPair("الرَّحِيمِ", "অতি দয়ালুর")
        )
    ),
    FatihaAyah(
        2,
        "الْحَمْدُ لِلَّهِ رَبِّ الْعَالَمِينَ",
        "সমস্ত প্রশংসা আল্লাহর, যিনি জগৎসমূহের প্রতিপালক।",
        listOf(
            WordPair("الْحَمْدُ", "সমস্ত প্রশংসা"),
            WordPair("لِلَّهِ", "আল্লাহর জন্য"),
            WordPair("رَبِّ", "প্রতিপালকের"),
            WordPair("الْعَالَمِينَ", "জগৎসমূহের")
        )
    ),
    FatihaAyah(
        3,
        "الرَّحْمَٰنِ الرَّحِيمِ",
        "যিনি পরম করুণাময়, অতি দয়ালু।",
        listOf(
            WordPair("الرَّحْمَٰنِ", "পরম করুণাময়"),
            WordPair("الرَّحِيمِ", "অতি দয়ালু")
        )
    ),
    FatihaAyah(
        4,
        "مَالِكِ يَوْمِ الدِّينِ",
        "যিনি প্রতিদান দিবসের মালিক।",
        listOf(
            WordPair("مَالِكِ", "মালিক / অধিপতি"),
            WordPair("يَوْمِ", "দিনের"),
            WordPair("الدِّينِ", "প্রতিদান / বিচারের")
        )
    ),
    FatihaAyah(
        5,
        "إِيَّاكَ نَعْبُدُ وَإِيَّاكَ نَسْتَعِينُ",
        "আমরা শুধু তোমারই ইবাদত করি এবং শুধু তোমার কাছেই সাহায্য চাই।",
        listOf(
            WordPair("إِيَّاكَ", "তোমারই"),
            WordPair("نَعْبُدُ", "আমরা ইবাদত করি"),
            WordPair("وَإِيَّاكَ", "এবং তোমারই কাছে"),
            WordPair("نَسْتَعِينُ", "আমরা সাহায্য চাই")
        )
    ),
    FatihaAyah(
        6,
        "اهْدِنَا الصِّرَاطَ الْمُسْتَقِيمَ",
        "আমাদের সরল পথ দেখাও।",
        listOf(
            WordPair("اهْدِنَا", "আমাদের পথ দেখাও"),
            WordPair("الصِّرَاطَ", "পথে"),
            WordPair("الْمُسْتَقِيمَ", "সরল / সোজা")
        )
    ),
    FatihaAyah(
        7,
        "صِرَاطَ الَّذِينَ أَنْعَمْتَ عَلَيْهِمْ غَيْرِ الْمَغْضُوبِ عَلَيْهِمْ وَلَا الضَّالِّينَ",
        "তাদের পথ, যাদের তুমি নিয়ামত দিয়েছ; তাদের পথ নয়, যাদের উপর গজব পড়েছে এবং যারা পথভ্রষ্ট হয়েছে।",
        listOf(
            WordPair("صِرَاطَ", "পথ"),
            WordPair("الَّذِينَ", "যাদের"),
            WordPair("أَنْعَمْتَ", "তুমি নিয়ামত দিয়েছ"),
            WordPair("عَلَيْهِمْ", "তাদের উপর"),
            WordPair("غَيْرِ", "নয়"),
            WordPair("الْمَغْضُوبِ", "গজবপ্রাপ্তদের"),
            WordPair("عَلَيْهِمْ", "তাদের উপর"),
            WordPair("وَلَا", "এবং নয়"),
            WordPair("الضَّالِّينَ", "পথভ্রষ্টদের")
        )
    )
)

// ---------------- UI ----------------

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Color(0xFF2F8F5B),
                    secondary = Color(0xFF46AD73),
                    background = Color(0xFFEEF4F0),
                    surface = Color(0xFFFFFFFF)
                )
            ) {
                IslamiApp()
            }
        }
    }
}

@Composable
fun IslamiApp(vm: IslamiViewModel = viewModel()) {
    var tab by remember { mutableStateOf(0) }
    var globalQuery by remember { mutableStateOf("") }
    var qaFocus by remember { mutableStateOf("") }
    var wordFocus by remember { mutableStateOf("") }
    val surahsForSearch by vm.surahs.collectAsState()
    val selectedSurah by vm.selectedSurah.collectAsState()
    val tabs = listOf("কুরআন", "নামাজ", "দোয়া", "প্রশ্ন-উত্তর", "শব্দার্থ", "তসবিহ")

    // Back button: first go back to the previous screen (ayah -> surah list,
    // search -> clear search, other tab -> Quran tab). Only exit when already
    // on the Quran surah list with no search open.
    BackHandler(enabled = globalQuery.isNotBlank() || selectedSurah != null || tab != 0) {
        when {
            selectedSurah != null -> vm.backToSurahList()
            globalQuery.isNotBlank() -> globalQuery = ""
            tab != 0 -> tab = 0
        }
    }

    LaunchedEffect(Unit) {
        vm.loadSurahs()
        vm.loadPrayer()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = "ইসলামিক অ্যাপ",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, start = 16.dp, end = 16.dp),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = globalQuery,
            onValueChange = { globalQuery = it },
            label = { Text("সবকিছু খুঁজুন — সূরা, দোয়া, প্রশ্ন, শব্দ") },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            singleLine = true
        )
        if (globalQuery.isNotBlank()) {
            OutlinedButton(
                onClick = { globalQuery = "" },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
            ) { Text("✕ সার্চ মুছুন") }
        }
        Spacer(modifier = Modifier.height(8.dp))
        ScrollableTabRow(selectedTabIndex = tab, edgePadding = 0.dp) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = {
                        if (index != 0) vm.stopAudio()
                        tab = index
                    },
                    text = { Text(title) }
                )
            }
        }
        if (globalQuery.isNotBlank()) {
            SearchResults(
                vm = vm,
                query = globalQuery,
                surahs = surahsForSearch,
                onOpenSurah = { surah ->
                    vm.selectSurah(surah)
                    tab = 0
                    globalQuery = ""
                },
                onOpenDua = { tab = 2; globalQuery = "" },
                onOpenQA = { focus -> qaFocus = focus; tab = 3; globalQuery = "" },
                onOpenWord = { focus -> wordFocus = focus; tab = 4; globalQuery = "" }
            )
        } else {
            when (tab) {
                0 -> QuranTab(vm)
                1 -> PrayerTab(vm)
                2 -> DuaTab()
                3 -> QATab(focusQuery = qaFocus)
                4 -> WordTab(focusQuery = wordFocus)
                5 -> TasbihTab(vm)
            }
        }
    }
}

@Composable
fun QuranTab(vm: IslamiViewModel) {
    val surahs by vm.surahs.collectAsState()
    val surahLoading by vm.surahLoading.collectAsState()
    val surahError by vm.surahError.collectAsState()
    val selected by vm.selectedSurah.collectAsState()

    if (selected != null) {
        AyahView(vm, selected!!)
        return
    }

    var query by remember { mutableStateOf("") }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("সূরা খুঁজুন (নাম বা নম্বর)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (surahLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) { CircularProgressIndicator() }
            Text(
                text = "সূরার তালিকা আসছে...",
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                textAlign = TextAlign.Center
            )
        } else if (surahError != null) {
            Text(text = surahError!!, color = Color(0xFFB00020))
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { vm.loadSurahs() }) { Text("আবার চেষ্টা করুন") }
        } else {
            val q = query.trim()
            val filtered = if (q.isEmpty()) {
                surahs
            } else {
                surahs.filter {
                    it.number.toString() == q ||
                        it.englishName.contains(q, ignoreCase = true) ||
                        it.englishNameTranslation.contains(q, ignoreCase = true) ||
                        it.name.contains(q)
                }
            }
            if (filtered.isEmpty()) {
                Text(text = "কোনো সূরা মেলেনি।")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(filtered) { surah ->
                        Card(
                            onClick = { vm.selectSurah(surah) },
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = bnDigits(surah.number.toString()),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 18.sp,
                                    modifier = Modifier.padding(end = 12.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = surah.englishName, fontWeight = FontWeight.Bold)
                                    Text(
                                        text = surah.englishNameTranslation +
                                            " • " + bnDigits(surah.ayahCount.toString()) + " আয়াত" +
                                            " • " + if (surah.revelationType == "Meccan") "মাক্কী" else if (surah.revelationType == "Medinan") "মাদানী" else surah.revelationType,
                                        fontSize = 13.sp
                                    )
                                }
                                Text(text = surah.name, fontSize = 20.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AyahView(vm: IslamiViewModel, surah: SurahInfo) {
    val ayahs by vm.ayahs.collectAsState()
    val ayahLoading by vm.ayahLoading.collectAsState()
    val ayahError by vm.ayahError.collectAsState()
    val playingKey by vm.playingKey.collectAsState()
    val audioError by vm.audioError.collectAsState()

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        OutlinedButton(onClick = { vm.backToSurahList() }) {
            Text("← সূরার তালিকায় ফিরুন")
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = bnDigits(surah.number.toString()) + ". " + surah.englishName,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold
        )
        Text(text = surah.name, fontSize = 24.sp, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth())
        Text(
            text = "আরবি: উসমানি লিপি • বাংলা অনুবাদ: মুহিউদ্দীন খান • তিলাওয়াত: মিশারী আল-আফাসী",
            fontSize = 12.sp,
            color = Color.Gray
        )
        if (audioError != null) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = audioError!!, color = Color(0xFFB00020))
        }
        Spacer(modifier = Modifier.height(8.dp))
        if (ayahLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) { CircularProgressIndicator() }
            Text(
                text = "আয়াত আসছে...",
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                textAlign = TextAlign.Center
            )
        } else if (ayahError != null) {
            Text(text = ayahError!!, color = Color(0xFFB00020))
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { vm.selectSurah(surah) }) { Text("আবার চেষ্টা করুন") }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(ayahs) { ayah ->
                    val isPlaying = playingKey == ayah.numberInSurah
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(
                                text = bnDigits(ayah.numberInSurah.toString()) + " নং আয়াত",
                                fontSize = 13.sp,
                                color = Color.Gray
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = ayah.arabic,
                                fontSize = 24.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(text = ayah.bengali, fontSize = 15.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(onClick = { vm.playAyah(ayah) }) {
                                Text(if (isPlaying) "■ থামান" else "▶ শুনুন")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PrayerTab(vm: IslamiViewModel) {
    val prayer by vm.prayer.collectAsState()
    val prayerLoading by vm.prayerLoading.collectAsState()
    val prayerError by vm.prayerError.collectAsState()
    val prayerNote by vm.prayerNote.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(text = "নামাজের সময়", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.city,
            onValueChange = { vm.city = it },
            label = { Text("শহর") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedTextField(
            value = vm.country,
            onValueChange = { vm.country = it },
            label = { Text("দেশ") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = { vm.loadPrayer() },
            enabled = !prayerLoading,
            modifier = Modifier.fillMaxWidth()
        ) { Text("সময় আনুন") }
        Spacer(modifier = Modifier.height(12.dp))
        if (prayerLoading) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) { CircularProgressIndicator() }
            Text(
                text = "সময় আসছে...",
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                textAlign = TextAlign.Center
            )
        }
        if (prayerError != null) {
            Text(text = prayerError!!, color = Color(0xFFB00020))
            Spacer(modifier = Modifier.height(8.dp))
            Button(onClick = { vm.loadPrayer() }) { Text("আবার চেষ্টা করুন") }
        }
        if (prayerNote != null) {
            Text(text = prayerNote!!, color = Color.Gray, fontSize = 13.sp)
            Spacer(modifier = Modifier.height(8.dp))
        }
        val p = prayer
        if (p != null) {
            Text(text = p.hijriText, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(text = p.gregorianText, fontSize = 14.sp, color = Color.Gray)
            Spacer(modifier = Modifier.height(12.dp))
            val rows = listOf(
                "ফজর" to p.fajr,
                "সূর্যোদয়" to p.sunrise,
                "যোহর" to p.dhuhr,
                "আসর" to p.asr,
                "মাগরিব" to p.maghrib,
                "এশা" to p.isha
            )
            rows.forEach { row ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = row.first, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Text(text = bnDigits(row.second), fontSize = 17.sp)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "গণনা পদ্ধতি: ইউনিভার্সিটি অব ইসলামিক সায়েন্সেস, করাচি। স্থানীয় মসজিদের সময়ের সাথে মিলিয়ে নিন।",
                fontSize = 12.sp,
                color = Color.Gray
            )
        }
    }
}

@Composable
fun DuaTab() {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            text = "বাংলা অংশ সংক্ষিপ্ত অর্থ। এই তালিকা অফলাইনেও চলবে।",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(12.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(DUA_LIST) { dua ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        if (dua.arabic.isNotBlank()) {
                            Text(
                                text = dua.arabic,
                                fontSize = 22.sp,
                                textAlign = TextAlign.End,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        Text(text = dua.bengali, fontSize = 15.sp)
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(text = dua.source, fontSize = 13.sp, color = Color.Gray)
                    }
                }
            }
        }
    }
}

@Composable
fun SearchResults(
    vm: IslamiViewModel,
    query: String,
    surahs: List<SurahInfo>,
    onOpenSurah: (SurahInfo) -> Unit,
    onOpenDua: () -> Unit,
    onOpenQA: (String) -> Unit,
    onOpenWord: (String) -> Unit
) {
    val q = query.trim()
    val surahMatches = surahs.filter {
        it.number.toString() == q ||
            it.englishName.contains(q, ignoreCase = true) ||
            it.englishNameTranslation.contains(q, ignoreCase = true) ||
            it.name.contains(q)
    }
    val duaMatches = DUA_LIST.filter {
        it.bengali.contains(q, ignoreCase = true) ||
            it.source.contains(q, ignoreCase = true) ||
            it.arabic.contains(q)
    }
    val qaMatches = QA_LIST.filter {
        it.question.contains(q, ignoreCase = true) ||
            it.answer.contains(q, ignoreCase = true)
    }
    val wordMatches = WORD_LIST.filter {
        it.arabic.contains(q) || it.bengali.contains(q, ignoreCase = true)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(text = "খোঁজার ফলাফল", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "সূরা খুঁজতে ইন্টারনেটে সূরার তালিকা আসা লাগবে। দোয়া, প্রশ্ন-উত্তর ও শব্দার্থ অফলাইনেও খোঁজা যায়।",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (surahMatches.isEmpty() && duaMatches.isEmpty() && qaMatches.isEmpty() && wordMatches.isEmpty()) {
            Text(text = "কিছু মেলেনি। অন্য শব্দ দিয়ে খুঁজে দেখুন।")
        }
        if (surahMatches.isNotEmpty()) {
            Text(text = "সূরা (" + bnDigits(surahMatches.size.toString()) + ")", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            surahMatches.forEach { surah ->
                Card(
                    onClick = { onOpenSurah(surah) },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(text = bnDigits(surah.number.toString()) + ". " + surah.englishName, fontWeight = FontWeight.Bold)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        if (duaMatches.isNotEmpty()) {
            Text(text = "দোয়া / হাদিস (" + bnDigits(duaMatches.size.toString()) + ")", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            duaMatches.forEach { dua ->
                Card(
                    onClick = onOpenDua,
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Text(text = dua.bengali, modifier = Modifier.padding(14.dp))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        if (qaMatches.isNotEmpty()) {
            Text(text = "প্রশ্ন-উত্তর (" + bnDigits(qaMatches.size.toString()) + ")", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            qaMatches.forEach { qa ->
                Card(
                    onClick = { onOpenQA(qa.question) },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Text(text = qa.question, fontWeight = FontWeight.Bold, modifier = Modifier.padding(14.dp))
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }
        if (wordMatches.isNotEmpty()) {
            Text(text = "শব্দার্থ (" + bnDigits(wordMatches.size.toString()) + ")", fontWeight = FontWeight.Bold)
            Spacer(modifier = Modifier.height(8.dp))
            wordMatches.forEach { word ->
                Card(
                    onClick = { onOpenWord(word.bengali) },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(text = word.arabic, fontSize = 20.sp)
                        Text(text = word.bengali)
                    }
                }
            }
        }
    }
}

@Composable
fun QATab(focusQuery: String = "") {
    var q by remember(focusQuery) { mutableStateOf(focusQuery) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFFDCEBE3)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "এখানে সংক্ষিপ্ত ও সাধারণ উত্তর দেওয়া হয়েছে। বিস্তারিত মাসআলার জন্য নির্ভরযোগ্য আলেমের কাছে জিজ্ঞেস করুন।",
                fontSize = 14.sp,
                modifier = Modifier.padding(14.dp)
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            label = { Text("প্রশ্ন খুঁজুন") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))
        val query = q.trim()
        val filtered = if (query.isEmpty()) {
            QA_LIST
        } else {
            QA_LIST.filter {
                it.question.contains(query, ignoreCase = true) ||
                    it.answer.contains(query, ignoreCase = true)
            }
        }
        if (filtered.isEmpty()) {
            Text(text = "কোনো প্রশ্ন মেলেনি।")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(filtered) { qa ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.White),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text(text = qa.question, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(text = qa.answer, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun WordTab(focusQuery: String = "") {
    var q by remember(focusQuery) { mutableStateOf(focusQuery) }
    val query = q.trim()
    val filteredWords = if (query.isEmpty()) {
        WORD_LIST
    } else {
        WORD_LIST.filter {
            it.arabic.contains(query) || it.bengali.contains(query, ignoreCase = true)
        }
    }
    val filteredFatiha = if (query.isEmpty()) {
        FATIHA_LIST
    } else {
        FATIHA_LIST.filter { ayah ->
            ayah.arabic.contains(query) ||
                ayah.bengali.contains(query, ignoreCase = true) ||
                ayah.words.any {
                    it.arabic.contains(query) || it.bengali.contains(query, ignoreCase = true)
                }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(text = "শব্দার্থ", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "কুরআনের পরিচিত আরবি শব্দের সংক্ষিপ্ত বাংলা অর্থ। এই তালিকা অফলাইনেও চলবে।",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedTextField(
            value = q,
            onValueChange = { q = it },
            label = { Text("শব্দ খুঁজুন (আরবি বা বাংলা)") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (filteredWords.isEmpty()) {
            Text(text = "কোনো শব্দ মেলেনি।")
        } else {
            filteredWords.forEach { word ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(text = word.arabic, fontSize = 22.sp)
                        Text(text = word.bengali, modifier = Modifier.weight(1f), textAlign = TextAlign.End)
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(20.dp))
        Text(text = "সূরা আল-ফাতিহা — শব্দে শব্দে", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "শেখার জন্য সহজ অর্থ। প্রতিটি আয়াতের নিচে তার শব্দগুলোর অর্থ দেওয়া হয়েছে।",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(12.dp))
        if (filteredFatiha.isEmpty()) {
            Text(text = "ফাতিহার কোনো আয়াত মেলেনি।")
        } else {
            filteredFatiha.forEach { ayah ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "আয়াত " + bnDigits(ayah.number.toString()),
                            fontSize = 13.sp,
                            color = Color.Gray
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = ayah.arabic,
                            fontSize = 24.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "অর্থ: " + ayah.bengali, fontSize = 15.sp)
                        Spacer(modifier = Modifier.height(10.dp))
                        ayah.words.forEach { word ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = word.arabic, fontSize = 19.sp)
                                Text(text = word.bengali, textAlign = TextAlign.End)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TasbihTab(vm: IslamiViewModel) {
    val count by vm.tasbihCount.collectAsState()
    val dhikr by vm.tasbihDhikr.collectAsState()
    val target by vm.tasbihTarget.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(text = "তসবিহ", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            text = "যিকির বেছে নিন, তারপর বড় বোতামে চাপ দিন। গণনা ফোনে সংরক্ষিত থাকে।",
            fontSize = 13.sp,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(12.dp))
        TASBIH_LIST.forEach { item ->
            val selected = item == dhikr
            if (selected) {
                Button(
                    onClick = { vm.tasbihSelect(item) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) { Text(item) }
            } else {
                OutlinedButton(
                    onClick = { vm.tasbihSelect(item) },
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) { Text(item) }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = "লক্ষ্য", fontWeight = FontWeight.Bold)
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(33, 100, 1000).forEach { t ->
                if (t == target) {
                    Button(onClick = { vm.tasbihSetTarget(t) }) { Text(bnDigits(t.toString())) }
                } else {
                    OutlinedButton(onClick = { vm.tasbihSetTarget(t) }) { Text(bnDigits(t.toString())) }
                }
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = dhikr,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Text(
            text = bnDigits(count.toString()),
            fontSize = 56.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Text(
            text = "লক্ষ্য: " + bnDigits(target.toString()) + " • মোট গণনা: " + bnDigits(count.toString()),
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = { vm.tasbihTap() },
            modifier = Modifier.fillMaxWidth().height(120.dp)
        ) { Text("তসবিহ গুনুন", fontSize = 24.sp) }
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = { vm.tasbihReset() },
            modifier = Modifier.fillMaxWidth()
        ) { Text("গণনা শূন্য করুন") }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "হিজরির তারিখ নামাজ ট্যাবে দেখা যায়।",
            fontSize = 13.sp,
            color = Color.Gray
        )
    }
}
