package com.nishant.jarvis

/**
 * v1.4: Roman Hinglish -> Devanagari for the Multilingual neural voices (Andrew, Brian, William, Ava).
 * Checked on 2026-10-26: those voices read Roman Hinglish as English ("main app to video edit car rahahun") but read
 * Devanagari as clean Hindi, so Hindi words are converted and English/tech words stay in Latin letters
 * (the voices switch to English for them). Lexicon first, then a phonetic rule set for words that look Hindi.
 */
object Hinglish {
    val DEVANAGARI_VOICES = setOf(
        "en-US-AndrewMultilingualNeural", "en-US-BrianMultilingualNeural",
        "en-AU-WilliamMultilingualNeural", "en-US-AvaMultilingualNeural"
    )

    /** v1.11: the hi-IN neural voices (Madhur, Swara) also read Devanagari Hindi more naturally than Roman ("ise" was read "I-S-E"). */
    fun needsDevanagari(voice: String) = voice in DEVANAGARI_VOICES || voice.startsWith("hi-IN-") || voice.endsWith("MultilingualNeural")

    /** v1.11: words his replies use a lot that the rules got wrong or left in Latin. */
    private val EXTRA = mapOf(
        "tumhari" to "तुम्हारी", "tumhare" to "तुम्हारे", "kat" to "कट", "kaat" to "काट", "kata" to "कटा", "kati" to "कटी", "dono" to "दोनों",
        "seekh" to "सीख", "seekho" to "सीखो", "sikho" to "सीखो", "batana" to "बताना", "kisi" to "किसी", "ban" to "बन", "bani" to "बनी", "bane" to "बने",
        "dun" to "दूँ", "doon" to "दूँ", "daal" to "डाल", "dal" to "डाल", "ise" to "इसे", "maine" to "मैंने", "humne" to "हमने", "wahi" to "वही", "yahi" to "यही",
        "sirf" to "सिर्फ़", "zaroor" to "ज़रूर", "jaroor" to "ज़रूर", "matlab" to "मतलब", "chalega" to "चलेगा", "milega" to "मिलेगा", "mil" to "मिल",
        "rakha" to "रखा", "bhejo" to "भेजो", "bhej" to "भेज", "saade" to "साढ़े", "baje" to "बजे", "baj" to "बज", "gayi" to "गई", "naya" to "नया", "nayi" to "नई",
        "pura" to "पूरा", "poora" to "पूरा", "puri" to "पूरी", "khatam" to "ख़त्म", "shuru" to "शुरू", "taiyaar" to "तैयार", "galti" to "गलती", "saal" to "साल",
    )

    private val LEX: Map<String, String> = run {
        val m = HashMap<String, String>()
        """
        main=मैं mai=मैं mein=में me=में mujhe=मुझे mujhko=मुझको mera=मेरा meri=मेरी mere=मेरे hum=हम humein=हमें hamara=हमारा hamari=हमारी
        tum=तुम tumhe=तुम्हें tumhara=तुम्हारा tera=तेरा teri=तेरी tere=तेरे tu=तू aap=आप ap=आप aapka=आपका aapki=आपकी aapke=आपके aapko=आपको apka=आपका apki=आपकी apke=आपके apko=आपको
        apna=अपना apni=अपनी apne=अपने yeh=यह ye=ये yah=यह woh=वो wo=वो vo=वो voh=वो is=इस isko=इसको ise=इसे iska=इसका iski=इसकी iske=इसके us=उस usko=उसको use=उसे uska=उसका uski=उसकी uske=उसके
        in=इन inko=इनको un=उन unko=उनको kya=क्या kyu=क्यों kyun=क्यों kyon=क्यों kaise=कैसे kaisa=कैसा kaisi=कैसी kahan=कहाँ kaha=कहा kab=कब kaun=कौन kitna=कितना kitni=कितनी kitne=कितने
        hai=है hain=हैं ho=हो hoon=हूँ hu=हूँ hun=हूँ hoga=होगा hogi=होगी honge=होंगे tha=था thi=थी the=थे raha=रहा rahi=रही rahe=रहे rha=रहा rhi=रही
        kar=कर karo=करो karke=करके karna=करना karta=करता karti=करती karte=करते kiya=किया ki=की ka=का ke=के ko=को se=से par=पर pe=पे tak=तक liye=लिए lie=लिए
        aur=और ya=या lekin=लेकिन par=पर magar=मगर toh=तो to=तो bhi=भी hi=ही na=ना nahi=नहीं nahin=नहीं mat=मत haan=हाँ han=हाँ ha=हाँ ji=जी
        accha=अच्छा achha=अच्छा acha=अच्छा theek=ठीक thik=ठीक sahi=सही galat=गलत bahut=बहुत bohot=बहुत bhut=बहुत thoda=थोड़ा thodi=थोड़ी zyada=ज़्यादा jyada=ज़्यादा kam=कम
        bas=बस abhi=अभी ab=अब phir=फिर fir=फिर pehle=पहले baad=बाद aaj=आज kal=कल roz=रोज़ hamesha=हमेशा kabhi=कभी jaldi=जल्दी dheere=धीरे
        bolo=बोलो bol=बोल bola=बोला boli=बोली bolna=बोलना bata=बता batao=बताओ bataiye=बताइए batata=बताता batati=बताती samjho=समझो samajh=समझ samjha=समझा dekho=देखो dekh=देख dekha=देखा dekhna=देखना
        suno=सुनो sun=सुन suna=सुना chalo=चलो chal=चल chala=चला chali=चली jao=जाओ ja=जा jaa=जा gaya=गया gayi=गई gaye=गए aao=आओ aa=आ aaya=आया aayi=आई aate=आते aata=आता aati=आती
        do=दो de=दे diya=दिया di=दी dena=देना lo=लो le=ले liya=लिया lena=लेना rakho=रखो rakh=रख banao=बनाओ bana=बना banaya=बनाया banake=बनाके banane=बनाने
        sakta=सकता sakti=सकती sakte=सकते chahiye=चाहिए chahte=चाहते chahta=चाहता lagta=लगता lagti=लगती lagenge=लगेंगे lagega=लगेगा laga=लगा lagao=लगाओ hatao=हटाओ hata=हटा
        boss=बॉस bhai=भाई yaar=यार dost=दोस्त sir=सर ji=जी
        ek=एक teen=तीन char=चार paanch=पाँच panch=पाँच chhe=छह saat=सात aath=आठ nau=नौ das=दस sau=सौ hazaar=हज़ार hazar=हज़ार lakh=लाख crore=करोड़ minute=मिनट minat=मिनट ghanta=घंटा
        din=दिन raat=रात subah=सुबह shaam=शाम waqt=वक़्त samay=समय time=टाइम
        kaam=काम kam=कम cheez=चीज़ baat=बात sawal=सवाल jawab=जवाब tarah=तरह tarika=तरीका wala=वाला wali=वाली wale=वाले sab=सब sabse=सबसे sabko=सबको kuch=कुछ koi=कोई
        naya=नया nayi=नई naye=नए purana=पुराना bada=बड़ा badi=बड़ी chhota=छोटा chhoti=छोटी mast=मस्त zabardast=ज़बरदस्त badhiya=बढ़िया shandaar=शानदार
        mil=मिल mila=मिला milega=मिलेगा milegi=मिलेगी ready=रेडी dikhao=दिखाओ dikha=दिखा dikhata=दिखाता bhejo=भेजो bheju=भेजूँ bhej=भेज daal=डाल daalo=डालो dal=डाल dena=देना
        kaat=काट kaato=काटो kaata=काटा kaati=काटी kaatungi=काटूँगी kaatunga=काटूँगा diye=दिए dungi=दूँगी dunga=दूँगा karungi=करूँगी karunga=करूँगा
        rahi=रही chuno=चुनो chun=चुन lagaungi=लगाऊँगी lagaunga=लगाऊँगा banaungi=बनाऊँगी banaunga=बनाऊँगा hataungi=हटाऊँगी lagi=लगी
        socho=सोचो seekho=सीखो seekhna=सीखना galti=गलती sunao=सुनाओ sunna=सुनना padho=पढ़ो likho=लिखो likh=लिख likha=लिखा dhundh=ढूँढ dhoondh=ढूँढ
        bolungi=बोलूँगी bolunga=बोलूँगा boli=बोली karti=करती hoti=होती hota=होता chahiye=चाहिए pakka=पक्का bilkul=बिल्कुल zaroor=ज़रूर
        shukriya=शुक्रिया dhanyavaad=धन्यवाद namaste=नमस्ते swagat=स्वागत khush=खुश dukh=दुख pyaar=प्यार
        baje=बजे barish=बारिश mausam=मौसम garmi=गर्मी thand=ठंड
        """.trim().split(Regex("\\s+")).forEach { p -> val i = p.indexOf('='); if (i > 0) m[p.substring(0, i)] = p.substring(i + 1) }
        m
    }

    /** Common English words that must stay English even if they look Hindi-ish. */
    private val ENGLISH = """
        the a an and or but if then than so very not no yes ok okay hello hi hey please thanks thank sorry good great nice best
        video edit editing short shorts reel youtube instagram whatsapp app apps phone mobile code coding developer android google
        chatgpt gemini ai music caption captions title description hook thumbnail upload channel subscribe like share comment
        voice friday jarvis model image photo file save open close start stop play pause next back done ready
        one two three four five six seven eight nine ten hundred thousand am pm sec second seconds minute minutes hour hours
        is it in on at to of for with from by this that these those what why how when where who you your we our they he she his her
        """.trim().split(Regex("\\s+")).toSet()

    private val HINDI_SUFFIX = Regex("(?:aa|ee|oo|iye|ega|egi|enge|ogi|oge|ungi|unga|kar|wala|wali|wale|iyan|iyon|aon|ayein|na|ne|ni|ta|ti|te|ya|yi|ye|ao|ai|ein|on)$")
    private val HINDI_CLUSTER = Regex("(?:kh|gh|bh|dh|jh|chh|aa|ee|oo)")

    fun looksHindi(w: String): Boolean {
        val l = w.lowercase()
        if (l.length < 2 || l in ENGLISH) return false
        if (LEX.containsKey(l)) return true
        return HINDI_SUFFIX.containsMatchIn(l) && HINDI_CLUSTER.containsMatchIn(l) || (l.endsWith("aa") || l.endsWith("iye"))
    }

    /** Converts every Hindi-looking Roman word; keeps English, numbers, punctuation and existing Devanagari. */
    fun toDevanagari(text: String): String {
        val sb = StringBuilder()
        val re = Regex("[A-Za-z]+")
        var last = 0
        for (m in re.findAll(text)) {
            sb.append(text, last, m.range.first)
            val w = m.value
            val l = w.lowercase()
            sb.append(EXTRA[l] ?: LEX[l] ?: if (looksHindi(l)) phonetic(l) else w)
            last = m.range.last + 1
        }
        sb.append(text.substring(last))
        return sb.toString()
    }

    private val CONS = linkedMapOf(
        "chh" to "छ", "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ", "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ", "sh" to "श",
        "k" to "क", "g" to "ग", "j" to "ज", "t" to "त", "d" to "द", "n" to "न", "p" to "प", "b" to "ब", "m" to "म", "y" to "य",
        "r" to "र", "l" to "ल", "v" to "व", "w" to "व", "s" to "स", "h" to "ह", "f" to "फ़", "z" to "ज़", "q" to "क़", "x" to "क्स", "c" to "क"
    )
    // roman -> (independent vowel, matra)
    private val VOW = linkedMapOf(
        "aa" to ("आ" to "ा"), "ai" to ("ऐ" to "ै"), "au" to ("औ" to "ौ"), "ee" to ("ई" to "ी"), "ii" to ("ई" to "ी"), "oo" to ("ऊ" to "ू"),
        "uu" to ("ऊ" to "ू"), "a" to ("अ" to ""), "i" to ("इ" to "ि"), "u" to ("उ" to "ु"), "e" to ("ए" to "े"), "o" to ("ओ" to "ो")
    )

    /** Rule-based phonetic transliteration of one lower-case Roman word. */
    fun phonetic(w: String): String {
        val sb = StringBuilder()
        var i = 0
        var prevCons = false
        while (i < w.length) {
            // nasal n before a consonant / at the end after a vowel -> anusvara
            if (w[i] == 'n' && i > 0 && !prevCons && (i == w.length - 1 || (CONS.keys.any { w.startsWith(it, i + 1) } && w[i + 1] != 'h' && w[i + 1] != 'y'))) {
                sb.append("ं"); i++; prevCons = false; continue
            }
            val c = CONS.keys.firstOrNull { w.startsWith(it, i) }
            if (c != null) {
                if (prevCons) sb.append("्")
                sb.append(CONS[c]); i += c.length; prevCons = true; continue
            }
            val v = VOW.keys.firstOrNull { w.startsWith(it, i) }
            if (v != null) {
                val (ind, matra) = VOW[v]!!
                val isFinalA = v == "a" && i + 1 == w.length && prevCons
                sb.append(if (prevCons) (if (isFinalA) "ा" else matra) else ind)
                i += v.length; prevCons = false; continue
            }
            sb.append(w[i]); i++; prevCons = false
        }
        return sb.toString()
    }
}
