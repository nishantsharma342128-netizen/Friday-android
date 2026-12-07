package __PKG__

import android.content.Context
import java.io.File

/** Internal storage text files. */
object SnFilesKt {
    fun write(c: Context, name: String, text: String): Boolean =
        try { File(c.filesDir, name).writeText(text); true } catch (e: Exception) { false }

    fun append(c: Context, name: String, line: String) {
        try { File(c.filesDir, name).appendText(line + "\n") } catch (e: Exception) { }
    }

    fun read(c: Context, name: String): String {
        val f = File(c.filesDir, name)
        return if (f.exists()) f.readText() else ""
    }

    fun delete(c: Context, name: String) = File(c.filesDir, name).delete()

    fun list(c: Context): List<String> = c.filesDir.list()?.sorted() ?: emptyList()
}
