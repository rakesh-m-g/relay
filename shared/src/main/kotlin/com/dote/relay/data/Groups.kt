package com.dote.relay.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A browsable set of songs: one language, or one mood or kind of track. */
data class Group(val id: String, val title: String, val kind: Kind, val songs: List<Song>, val hue: Float) {
    enum class Kind { Language, Mood }
}

/**
 * Sorts the listener's songs into languages and moods without any online lookup.
 *
 * Language comes first from the writing itself (Tamil, Malayalam, Hindi, Japanese and so on each
 * have their own script), then from words in the song or chat name ("Tamil hits", "Bollywood"),
 * and last from company: a Latin-lettered song takes the language most of its artist's songs, or
 * its chat's songs, are in. Moods come from words in the title and chat name.
 */
object Groups {
    private val _all = MutableStateFlow<List<Group>>(emptyList())
    val all: StateFlow<List<Group>> = _all.asStateFlow()

    val languages: List<Group> get() = _all.value.filter { it.kind == Group.Kind.Language }
    val moods: List<Group> get() = _all.value.filter { it.kind == Group.Kind.Mood }

    /**
     * A group by id. "both:<mood id>|<language id>" is the songs two groups share, such as
     * sad songs in Tamil.
     */
    fun group(id: String): Group? {
        if (!id.startsWith("both:")) return _all.value.firstOrNull { it.id == id }
        val (a, b) = id.removePrefix("both:").split('|').takeIf { it.size == 2 } ?: return null
        val mood = group(a) ?: return null
        val lang = group(b) ?: return null
        val inLang = lang.songs.toSet()
        return Group(id, "${mood.title} · ${lang.title}", Group.Kind.Mood, mood.songs.filter { it in inLang }, mood.hue)
    }

    /**
     * Unicode blocks of the scripts that name a language, as (first, last, language). Written out
     * rather than taken from Java's Character.UnicodeScript, which iPhones don't have.
     */
    private val SCRIPTS: List<Triple<Int, Int, String>> = listOf(
        Triple(0x0B80, 0x0BFF, "Tamil"),
        Triple(0x0D00, 0x0D7F, "Malayalam"),
        Triple(0x0C00, 0x0C7F, "Telugu"),
        Triple(0x0C80, 0x0CFF, "Kannada"),
        Triple(0x0900, 0x097F, "Hindi"), Triple(0xA8E0, 0xA8FF, "Hindi"),
        Triple(0x0980, 0x09FF, "Bengali"),
        Triple(0x0A00, 0x0A7F, "Punjabi"),
        Triple(0x0A80, 0x0AFF, "Gujarati"),
        Triple(0x0B00, 0x0B7F, "Odia"),
        Triple(0x0D80, 0x0DFF, "Sinhala"),
        Triple(0x0600, 0x06FF, "Arabic & Urdu"), Triple(0x0750, 0x077F, "Arabic & Urdu"), Triple(0x08A0, 0x08FF, "Arabic & Urdu"),
        Triple(0xFB50, 0xFDFF, "Arabic & Urdu"), Triple(0xFE70, 0xFEFF, "Arabic & Urdu"),
        Triple(0xAC00, 0xD7AF, "Korean"), Triple(0x1100, 0x11FF, "Korean"), Triple(0x3130, 0x318F, "Korean"),
        Triple(0x3040, 0x309F, KANA), Triple(0x30A0, 0x30FF, KANA), Triple(0x31F0, 0x31FF, KANA),
        Triple(0x4E00, 0x9FFF, "Chinese"), Triple(0x3400, 0x4DBF, "Chinese"), Triple(0xF900, 0xFAFF, "Chinese"), Triple(0x20000, 0x2A6DF, "Chinese"),
        Triple(0x0400, 0x052F, "Russian"),
        Triple(0x0E00, 0x0E7F, "Thai"),
        Triple(0x0590, 0x05FF, "Hebrew"),
        Triple(0x0370, 0x03FF, "Greek"), Triple(0x1F00, 0x1FFF, "Greek"),
    )

    /** Hiragana and katakana: only Japanese uses them. */
    private const val KANA = "Japanese (kana)"

    private fun scriptOf(cp: Int): String? = SCRIPTS.firstOrNull { cp in it.first..it.second }?.third

    /** Words that name a language, as they appear in song and channel names. */
    private val LANGUAGE_WORDS = mapOf(
        "Tamil" to listOf("tamil", "kollywood", "tamizh", "thamizh"),
        "Malayalam" to listOf("malayalam", "mollywood"),
        "Hindi" to listOf("hindi", "bollywood"),
        "Telugu" to listOf("telugu", "tollywood"),
        "Kannada" to listOf("kannada", "sandalwood"),
        "Punjabi" to listOf("punjabi"),
        "Bengali" to listOf("bengali", "bangla"),
        "Marathi" to listOf("marathi"),
        "English" to listOf("english", "hollywood", "billboard"),
        "Korean" to listOf("kpop", "korean"),
        "Japanese" to listOf("jpop", "anime", "japanese"),
        "Arabic & Urdu" to listOf("arabic", "urdu"),
        "Spanish" to listOf("spanish", "latino", "reggaeton"),
    )

    /** Moods and kinds of track, with the words that mark them. */
    private val MOODS = linkedMapOf(
        "Love & romance" to listOf("love", "kadhal", "kaadhal", "pyaar", "pyar", "ishq", "prema", "premam", "romantic", "romance", "pranayam", "mohabbat"),
        "Sad songs" to listOf("sad", "breakup", "lonely", "alone", "pain", "dard", "judaai", "heartbreak", "crying", "tears"),
        "Party & dance" to listOf("party", "dance", "kuthu", "dj", "club", "mass", "dappankuthu", "bhangra"),
        "Lo-fi & chill" to listOf("lofi", "chill", "slowed", "reverb", "relax", "sleep", "calm"),
        "Devotional" to listOf("devotional", "bhakti", "bhajan", "god", "amman", "murugan", "ayyappa", "krishna", "shiva", "ganesh", "worship", "christian", "nasheed", "qawwali", "aarti", "mantra"),
        "Instrumental & BGM" to listOf("instrumental", "bgm", "theme", "karaoke", "piano", "flute", "violin", "ost", "background"),
        "Remixes & mashups" to listOf("remix", "mashup", "remake"),
        "Covers & unplugged" to listOf("cover", "unplugged", "acoustic", "live", "concert", "reprise"),
        "8D & 3D audio" to listOf("8d", "3d", "16d"),
        "Old is gold" to listOf("old", "classic", "classics", "evergreen", "retro", "vintage", "70s", "80s", "90s", "oldies"),
    )

    private fun words(text: String): Set<String> =
        text.lowercase().replace("lo-fi", "lofi").replace("k-pop", "kpop").replace("j-pop", "jpop")
            .split(Regex("""[^\p{L}\p{N}]+""")).filter { it.isNotBlank() }.toSet()

    /** The language a piece of text is written in, judged by its script; null for Latin or mixed noise. */
    fun scriptLanguage(text: String): String? {
        val counts = HashMap<String, Int>()
        var kana = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            // Characters outside the first 65,536 come as two halves.
            val cp = if (c.isHighSurrogate() && i + 1 < text.length) ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00) + 0x10000 else c.code
            val letter = if (cp > 0xFFFF) true else c.isLetter()
            i += if (cp > 0xFFFF) 2 else 1
            if (!letter) continue
            val script = scriptOf(cp) ?: continue
            if (script == KANA) kana = true
            else counts[script] = (counts[script] ?: 0) + 1
        }
        // Japanese mixes kanji with kana; kanji alone is read as Chinese.
        if (kana) return "Japanese"
        return counts.filterValues { it >= 2 }.maxByOrNull { it.value }?.key
    }

    fun wordLanguage(text: String): String? {
        val w = words(text)
        return LANGUAGE_WORDS.entries.firstOrNull { (_, keys) -> keys.any { it in w } }?.key
    }

    fun moodsOf(text: String): List<String> {
        val w = words(text)
        return MOODS.filter { (_, keys) -> keys.any { it in w } }.keys.toList()
    }

    /** Language for each song id. [chatTitles] adds the chat's name as a clue. */
    fun languages(songs: List<Song>, chatTitles: Map<Long, String>): Map<String, String> {
        val found = HashMap<String, String>()
        for (s in songs) {
            val lang = scriptLanguage(s.title + " " + s.artist) ?: wordLanguage(s.title + " " + s.artist)
            if (lang != null) found[s.id] = lang
        }
        // Songs still unknown borrow the language most of their artist's known songs share,
        // then their chat's, then a language named in the chat's title.
        fun majority(ids: List<String>): String? {
            val langs = ids.mapNotNull { found[it] }
            if (langs.size < 2) return null
            val (top, n) = langs.groupingBy { it }.eachCount().maxBy { it.value }
            return if (n * 10 >= langs.size * 7) top else null
        }
        val byArtist = HashMap<String, MutableList<String>>()
        val byChat = HashMap<Long, MutableList<String>>()
        for (s in songs) {
            Music.artistNames(s).firstOrNull()?.let { byArtist.getOrPut(Music.artistKey(it)) { ArrayList() }.add(s.id) }
            byChat.getOrPut(s.chatId) { ArrayList() }.add(s.id)
        }
        val artistLang = byArtist.mapValues { majority(it.value) }
        val chatLang = byChat.mapValues { majority(it.value) }
        for (s in songs) {
            if (s.id in found) continue
            val lang = Music.artistNames(s).firstOrNull()?.let { artistLang[Music.artistKey(it)] }
                ?: chatLang[s.chatId]
                ?: chatTitles[s.chatId]?.let { wordLanguage(it) }
            if (lang != null) found[s.id] = lang
        }
        return found
    }

    private fun hue(name: String): Float = ((name.hashCode() and 0x7fffffff) % 360).toFloat()

    /** Rebuilds the groups. Heavy; call off the main thread. Groups need at least three songs. */
    fun refresh(songs: List<Song>, chatTitles: Map<Long, String>) {
        val lang = languages(songs, chatTitles)
        val languageGroups = songs.groupBy { lang[it.id] }
            .filterKeys { it != null }
            .filterValues { it.size >= 3 }
            .map { (name, list) -> Group("lang:$name", name!!, Group.Kind.Language, list, hue(name)) }
            .sortedByDescending { it.songs.size }
        val moodLists = LinkedHashMap<String, MutableList<Song>>()
        for (s in songs) {
            for (m in moodsOf(s.title + " " + (chatTitles[s.chatId] ?: ""))) moodLists.getOrPut(m) { ArrayList() }.add(s)
        }
        // Short and long songs are a kind of their own, judged by length.
        songs.filter { it.durationSeconds in 1..150 }.takeIf { it.size >= 3 }?.let { moodLists["Quick hits"] = it.toMutableList() }
        songs.filter { it.durationSeconds >= 420 }.takeIf { it.size >= 3 }?.let { moodLists["Long listens"] = it.toMutableList() }
        songs.filter { it.quality == Quality.Lossless || it.quality == Quality.High }.takeIf { it.size >= 3 }?.let { moodLists["Hi-fi picks"] = it.toMutableList() }
        val moodGroups = moodLists.filterValues { it.size >= 3 }
            .map { (name, list) -> Group("mood:$name", name, Group.Kind.Mood, list.distinct(), hue(name)) }
        _all.value = languageGroups + moodGroups
    }

    /** The language of one song, as last worked out. */
    fun languageOf(song: Song): String? = languages.firstOrNull { g -> g.songs.any { it.id == song.id } }?.title
}
