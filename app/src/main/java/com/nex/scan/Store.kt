package com.nex.scan

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Store {
    private fun dir(c: Context): File = File(c.filesDir, "scans").apply { mkdirs() }

    fun list(c: Context): List<File> =
        dir(c).listFiles { f -> f.isFile && f.extension.equals("pdf", true) }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun saveFrom(c: Context, uri: Uri): File {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = File(dir(c), "Scan_$stamp.pdf")
        c.contentResolver.openInputStream(uri)!!.use { i ->
            f.outputStream().use { o -> i.copyTo(o) }
        }
        return f
    }

    fun uriFor(c: Context, f: File): Uri =
        FileProvider.getUriForFile(c, "${c.packageName}.files", f)

    fun rename(f: File, newName: String): Boolean {
        val clean = newName.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .removeSuffix(".pdf").removeSuffix(".PDF").trim()
        if (clean.isEmpty()) return false
        val target = File(f.parentFile, "$clean.pdf")
        if (target.exists()) return false
        return f.renameTo(target)
    }

    fun nameOf(c: Context, uri: Uri): String {
        var n: String? = null
        try {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) n = it.getString(0) }
        } catch (_: Exception) {
        }
        return n ?: uri.lastPathSegment ?: "Dokumen.pdf"
    }

    fun share(c: Context, uri: Uri) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        c.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
