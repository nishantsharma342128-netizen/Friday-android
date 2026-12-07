package com.nishant.jarvis

import android.app.Activity
import android.os.Bundle

/** Examples never include the real PIN; unlock + verify first, then pick a persona in that chat. */
class RemoteHelpActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (root, body, _) = UiKit.screen(this)
        setContentView(root)
        body.addView(UiKit.appBar(this, "🧩 Remote help", { finish() }))
        body.addView(UiKit.helper(this, "Pehle dost ke phone se APNE WhatsApp/SMS par 'Friday <PIN> help' bhejo. PIN sirf apne app mein set karo; yahan kabhi nahi dikhega. Sahi PIN se 15 min usi chat mein bina PIN baat, 'bye' se band."))
        body.addView(UiKit.section(this, "Persona se baat"))
        body.addView(UiKit.helper(this, "Friday ek reel ka hook likh\nISHA python code likh jo files sort kare\nJARVIS score kya hai\nNaam badalne tak wahi persona jawab degi."))
        body.addView(UiKit.section(this, "WhatsApp par banao"))
        body.addView(UiKit.helper(this, "Friday chai brand ka logo bana → image ka https link + Pictures/Friday\nISHA is topic pe reel script likh → text (max 3 parts); 'aur' se aage\nFRIDAY 3D scene bana space ka → phone unlock karo, notification se Studio kholo; background mein video nahi banti."))
        body.addView(UiKit.section(this, "Live info"))
        body.addView(UiKit.helper(this, "IND NZ score · India ka match · score kya hai → live Cricbuzz, 30 sec cache. Baaki aaj ki cheezen existing live web search se; verified data na mile to guess nahi."))
        body.addView(UiKit.section(this, "Trip + rates (v1.19)"))
        body.addView(UiKit.helper(this, "Manali trip plan kar bike se 3 din 8000 budget → route, km, kharcha, din-wise (max 3 msg) + Google Maps link\nJaipur jana hai kiraye ki gaadi se → Friday ek sawaal poochega (scooty/bike/car)\nbitcoin ka rate · dollar kitne ka hai → live rate + 'as of' time"))
        body.addView(UiKit.section(this, "Security aur limitations"))
        body.addView(UiKit.helper(this, "Remote Friday OFF rahega jab tak PIN set + enabled nahi. Galat PIN silent; 5 galat tries par 1 ghanta block. WhatsApp reply notification action ke through sirf text bhejti hai. Images/videos attachment nahi jaate; self-chat notification aur M06 background behavior phone par test karna hoga."))
    }
}
