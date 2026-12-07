package com.nishant.jarvis

/**
 * v1.14: 30+ free neural voices (the same free Edge online voices the app already speaks with; no key, no money).
 * Each entry = a real Edge voice or a "preset" (voice + rate % + pitch Hz) so a few base voices give distinct characters
 * (Boss, Deep, Cute, Calm, News anchor...). Hindi/Hinglish text is converted to Devanagari for Hindi + Multilingual voices ([Hinglish]).
 */
object VoiceCatalog {
    data class V(val id: String, val name: String, val group: String, val male: Boolean, val note: String)

    const val G_HINDI = "Hindi / Hinglish"
    const val G_INDIAN = "Indian English"
    const val G_MULTI = "Multilingual (Hindi + English)"
    const val G_STYLE = "Special styles (Boss, Deep, Cute…)"
    const val G_ENGLISH = "English only (British / American)"
    val GROUPS = listOf(G_STYLE, G_HINDI, G_MULTI, G_INDIAN, G_ENGLISH)

    /** Presets: id → (voice, rate adj %, pitch adj Hz). */
    val PRESETS: Map<String, EdgeTts.Preset> = mapOf(
        "boss:ava" to EdgeTts.Preset("en-US-AvaMultilingualNeural", 8, 10),
        "boss:swara" to EdgeTts.Preset("hi-IN-SwaraNeural", 8, 10),
        "boss:emma" to EdgeTts.Preset("en-US-EmmaMultilingualNeural", 8, 10),
        "deep:madhur" to EdgeTts.Preset("hi-IN-MadhurNeural", -4, -14),
        "boss:madhur" to EdgeTts.Preset("hi-IN-MadhurNeural", 8, -4),
        "cute:swara" to EdgeTts.Preset("hi-IN-SwaraNeural", 6, 28),
        "calm:neerja" to EdgeTts.Preset("en-IN-NeerjaNeural", -8, -2),
        "anchor:brian" to EdgeTts.Preset("en-US-BrianMultilingualNeural", -2, -8),
        "hero:andrew" to EdgeTts.Preset("en-US-AndrewMultilingualNeural", 4, -10),
        "fast:prabhat" to EdgeTts.Preset("en-IN-PrabhatNeural", 16, 0),
        "jarvis:ryan" to EdgeTts.Preset("en-GB-RyanNeural", -6, -10),
    )

    val ALL = listOf(
        V("boss:ava", "Ava Boss", G_STYLE, false, "tez + confident, Friday default ★"),
        V("boss:swara", "Swara Boss", G_STYLE, false, "desi, confident"),
        V("boss:emma", "Emma Boss", G_STYLE, false, "Friday default"),
        V("boss:madhur", "Madhur Boss", G_STYLE, true, "desi ladka, tez"),
        V("deep:madhur", "Friday Deep", G_STYLE, true, "bhaari, filmy awaaz"),
        V("hero:andrew", "Hero Andrew", G_STYLE, true, "bhaari, hero wali"),
        V("cute:swara", "Cute Swara", G_STYLE, false, "patli, cartoon jaisi (reel wali)"),
        V("calm:neerja", "Calm Neerja", G_STYLE, false, "shaant, dheemi"),
        V("anchor:brian", "News Anchor", G_STYLE, true, "news reader style"),
        V("fast:prabhat", "Fast Prabhat", G_STYLE, true, "ekdum tez"),
        V("jarvis:ryan", "Iron Man Friday", G_STYLE, true, "British butler (English only)"),
        V("hi-IN-MadhurNeural", "Madhur", G_HINDI, true, "Hindi/Hinglish ★"),
        V("hi-IN-SwaraNeural", "Swara", G_HINDI, false, "Hindi/Hinglish"),
        V("en-US-AvaMultilingualNeural", "Ava", G_MULTI, false, "Friday default ★"),
        V("en-US-EmmaMultilingualNeural", "Emma", G_MULTI, false, "soft, friendly"),
        V("en-US-AndrewMultilingualNeural", "Andrew", G_MULTI, true, "warm"),
        V("en-US-BrianMultilingualNeural", "Brian", G_MULTI, true, "casual"),
        V("en-AU-WilliamMultilingualNeural", "William", G_MULTI, true, "Australian touch"),
        V("fr-FR-RemyMultilingualNeural", "Remy", G_MULTI, true, "French touch"),
        V("fr-FR-VivienneMultilingualNeural", "Vivienne", G_MULTI, false, "French touch"),
        V("de-DE-FlorianMultilingualNeural", "Florian", G_MULTI, true, "German touch"),
        V("de-DE-SeraphinaMultilingualNeural", "Seraphina", G_MULTI, false, "German touch"),
        V("it-IT-GiuseppeMultilingualNeural", "Giuseppe", G_MULTI, true, "Italian touch"),
        V("ko-KR-HyunsuMultilingualNeural", "Hyunsu", G_MULTI, true, "Korean touch"),
        V("pt-BR-ThalitaMultilingualNeural", "Thalita", G_MULTI, false, "Brazilian touch"),
        V("en-IN-PrabhatNeural", "Prabhat", G_INDIAN, true, "Indian English"),
        V("en-IN-NeerjaNeural", "Neerja", G_INDIAN, false, "Indian English"),
        V("en-IN-NeerjaExpressiveNeural", "Neerja Expressive", G_INDIAN, false, "expressive"),
        V("en-GB-RyanNeural", "Ryan", G_ENGLISH, true, "British"),
        V("en-GB-ThomasNeural", "Thomas", G_ENGLISH, true, "British"),
        V("en-GB-SoniaNeural", "Sonia", G_ENGLISH, false, "British"),
        V("en-GB-LibbyNeural", "Libby", G_ENGLISH, false, "British"),
        V("en-US-GuyNeural", "Guy", G_ENGLISH, true, "American"),
        V("en-US-ChristopherNeural", "Christopher", G_ENGLISH, true, "American"),
        V("en-US-JennyNeural", "Jenny", G_ENGLISH, false, "American"),
        V("en-US-AriaNeural", "Aria", G_ENGLISH, false, "American"),
    )
    private val byId = ALL.associateBy { it.id }
    fun get(id: String) = byId[id]
    fun label(id: String) = byId[id]?.let { it.name + " · " + it.note } ?: id
    /** The real Edge voice behind an id (presets resolve). */
    fun base(id: String) = PRESETS[id]?.voice ?: id
    fun englishOnly(id: String): Boolean { val b = base(id); return b.startsWith("en-GB-") || b in setOf("en-US-GuyNeural", "en-US-ChristopherNeural", "en-US-JennyNeural", "en-US-AriaNeural") }
}
