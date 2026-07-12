package fi.okko.training_calculator.photos

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

/** App-private photo files (cache of server photos + pending captures). */
class PhotoStorage(context: Context) {

    private val appContext = context.applicationContext

    fun dir(): File = File(appContext.filesDir, "photos").apply { mkdirs() }

    fun fileFor(name: String): File = File(dir(), name)

    fun newCaptureFile(): File = File(dir(), "capture_${System.currentTimeMillis()}.jpg")

    fun captureUri(file: File): Uri =
        FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)

    /** Logout wipe: local cache only — server copies stay. */
    fun clearAll() {
        dir().listFiles()?.forEach { it.delete() }
    }
}
