package __PKG__

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast

/** Common intents to other apps. */
object SnIntentsKt {
    private fun go(c: Context, i: Intent) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { c.startActivity(i) } catch (e: ActivityNotFoundException) {
            Toast.makeText(c, "Koi app nahi mila", Toast.LENGTH_SHORT).show()
        }
    }

    fun share(c: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        go(c, Intent.createChooser(send, "Share karo"))
    }

    fun openUrl(c: Context, url: String) = go(c, Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    fun dial(c: Context, number: String) = go(c, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
    fun maps(c: Context, place: String) = go(c, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(place))))

    fun email(c: Context, to: String, subject: String, body: String) = go(c,
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$to"))
            .putExtra(Intent.EXTRA_SUBJECT, subject)
            .putExtra(Intent.EXTRA_TEXT, body))

    fun whatsapp(c: Context, text: String) = go(c,
        Intent(Intent.ACTION_SEND).setType("text/plain").setPackage("com.whatsapp").putExtra(Intent.EXTRA_TEXT, text))

    fun appSettings(c: Context) = go(c,
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + c.packageName)))
}
