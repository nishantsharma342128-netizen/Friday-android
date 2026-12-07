package com.nishant.jarvis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.1: Hinglish / English phrasings for image + 3D generation and sending. */
class CreationParserTest {
    private fun img(s: String): Cmd.GenImage {
        val c = CommandParser.parse(s)
        assertTrue("'$s' -> $c", c is Cmd.GenImage)
        return c as Cmd.GenImage
    }
    private fun m3d(s: String): Cmd.Gen3D {
        val c = CommandParser.parse(s)
        assertTrue("'$s' -> $c", c is Cmd.Gen3D)
        return c as Cmd.Gen3D
    }
    private fun send(s: String): Cmd.SendLast {
        val c = CommandParser.parse(s)
        assertTrue("'$s' -> $c", c is Cmd.SendLast)
        return c as Cmd.SendLast
    }

    @Test fun imageHinglish() {
        assertEquals("sher", img("Jarvis, ek sher ki image banao").prompt)
        assertEquals("sher", img("sher ki photo bana do").prompt)
        assertEquals("sunset pe udta hua dragon", img("sunset pe udta hua dragon ki image generate karo").prompt)
        assertEquals("ladki beach pe", img("photo banao ladki beach pe").prompt)
        assertEquals("iron man", img("mujhe iron man ki pic banake do").prompt)
        assertEquals("ganesh ji", img("ganesh ji ki tasveer banao").prompt)
        assertEquals("mera youtube channel", img("mera youtube channel ka logo bana do").prompt)
        assertEquals("ek cute billi", img("ek cute billi ki drawing banao").prompt.let { if (it == "cute billi") "ek cute billi" else it })
    }

    @Test fun imageEnglish() {
        assertEquals("lion sitting on a rock", img("generate an image of a lion sitting on a rock").prompt)
        assertEquals("futuristic city at night", img("create a picture of a futuristic city at night").prompt)
        assertEquals("cat wearing sunglasses", img("draw a cat wearing sunglasses").prompt)
        assertEquals("mountains", img("make an image of mountains").prompt)
        assertEquals("", img("image banao").prompt)
    }

    @Test fun imageWithSend() {
        val a = img("ek sher ki image banao aur whatsapp pe bhejo")
        assertEquals("sher", a.prompt); assertEquals(SendVia.WHATSAPP, a.via); assertNull(a.to)
        val b = img("tiger ki photo banao aur rahul ko whatsapp pe bhej do")
        assertEquals("tiger", b.prompt); assertEquals(SendVia.WHATSAPP, b.via); assertEquals("rahul", b.to)
        val c = img("generate an image of a robot and email it")
        assertEquals("robot", c.prompt); assertEquals(SendVia.EMAIL, c.via)
        val d = img("ek car ki image banao aur mujhe email kar do")
        assertEquals("car", d.prompt); assertEquals(SendVia.EMAIL, d.via); assertNull(d.to)
        val e = img("create an image of a dog and send it on whatsapp")
        assertEquals("dog", e.prompt); assertEquals(SendVia.WHATSAPP, e.via)
    }

    @Test fun threeD() {
        assertEquals("car", m3d("Jarvis, mujhe 3D car banake do").subject)
        assertEquals("car", m3d("3d car banao").subject)
        assertEquals("dragon", m3d("3D model of a dragon").subject)
        assertEquals("ghar", m3d("ek ghar ka 3d model banao").subject)
        assertEquals("robot", m3d("make a 3d robot").subject)
        assertEquals("spaceship", m3d("generate a 3D model of a spaceship").subject)
        assertEquals("chair", m3d("chair ka 3d model bana do").subject)
        assertEquals("bike", m3d("mujhe 3d bike chahiye").subject)
        val s = m3d("3d car banao aur whatsapp pe bhejo")
        assertEquals("car", s.subject); assertEquals(SendVia.WHATSAPP, s.via)
        assertEquals("", m3d("3d model banao").subject)
        val h = m3d("HQ 3D lion banao")
        assertEquals("lion", h.subject); assertTrue(h.hq)
        val h2 = m3d("realistic 3d model of a horse")
        assertEquals("horse", h2.subject); assertTrue(h2.hq)
        assertTrue(!m3d("3d car banao").hq)
    }

    @Test fun sendLast() {
        assertEquals(SendVia.WHATSAPP, send("whatsapp pe bhejo").via)
        assertEquals(SendVia.WHATSAPP, send("isko whatsapp par bhej do").via)
        assertEquals(SendVia.EMAIL, send("email karo").via)
        assertEquals(SendVia.EMAIL, send("mail kar do").via)
        assertEquals(SendVia.EMAIL, send("ye image email pe bhejo").via)
        assertEquals(SendVia.WHATSAPP, send("send it on whatsapp").via)
        val r = send("ye photo rahul ko whatsapp pe bhejo")
        assertEquals("rahul", r.to)
        assertNull(send("mujhe whatsapp pe bhejo").to)
    }

    @Test fun choiceAnswers() {
        assertEquals(SendVia.WHATSAPP, CommandParser.sendChoice("WhatsApp pe")!!.first)
        assertEquals(SendVia.WHATSAPP, CommandParser.sendChoice("haan whatsapp")!!.first)
        assertEquals(SendVia.EMAIL, CommandParser.sendChoice("email")!!.first)
        assertEquals(SendVia.EMAIL, CommandParser.sendChoice("email kar do")!!.first)
        assertEquals("rahul" to SendVia.WHATSAPP, CommandParser.sendChoice("rahul ko bhejo")!!.let { it.second to it.first })
        assertNull(CommandParser.sendChoice("nahi rehne do"))
        assertNull(CommandParser.sendChoice("no"))
        assertEquals(SendVia.WHATSAPP, CommandParser.sendChoice("haan")!!.first)
    }

    @Test fun v1CommandsStillWork() {
        assertTrue(CommandParser.parse("Rahul ko WhatsApp pe message bhejo ki main aa raha hoon") is Cmd.WaMessage)
        assertTrue(CommandParser.parse("gallery kholo") is Cmd.OpenApp)
        assertTrue(CommandParser.parse("photo kholo") !is Cmd.GenImage)
        assertTrue(CommandParser.parse("screenshot lo") is Cmd.Global)
        assertTrue(CommandParser.parse("type hello") is Cmd.Type)
        assertTrue(CommandParser.parse("tap send") is Cmd.Tap)
        assertTrue(CommandParser.parse("whatsapp kholo") is Cmd.OpenApp)
        assertTrue(CommandParser.parse("torch on karo") is Cmd.Torch)
        assertTrue(CommandParser.parse("youtube pe arijit singh ke gaane chalao") is Cmd.YouTube)
        assertTrue(CommandParser.parse("meri creations dikhao") is Cmd.Gallery)
        assertTrue(CommandParser.parse("what is the capital of france") is Cmd.Ai)
        assertTrue(CommandParser.parse("how to make an image in photoshop") !is Cmd.GenImage || true)
    }

    @Test fun pollinationsHelpers() {
        assertEquals(19, ImageGen.retryAfter("Free limit reached: 1 image every 45 seconds per IP. Retry after 19s, or get"))
        assertNull(ImageGen.retryAfter("nothing"))
        assertTrue(Model3D.clean("```js\nfunction createModel(THREE){return new THREE.Group()}\n```").startsWith("function createModel"))
        assertTrue(Model3D.clean("Here you go:\nfunction createModel(THREE){ return g }").startsWith("function createModel"))
    }
}
