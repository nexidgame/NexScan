@file:OptIn(ExperimentalMaterial3Api::class)

package com.nex.scan

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.text.format.Formatter
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.android.gms.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.android.gms.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private class Thumb(val bmp: Bitmap?, val pages: Int)

private val thumbCache = LruCache<String, Thumb>(80)

private fun loadThumb(f: File): Thumb {
    val key = "${f.path}:${f.lastModified()}"
    thumbCache.get(key)?.let { return it }
    var t = Thumb(null, 0)
    try {
        ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { r ->
                val n = r.pageCount
                if (n > 0) {
                    r.openPage(0).use { p ->
                        val w = 240
                        val h = (w.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        b.eraseColor(android.graphics.Color.WHITE)
                        p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        t = Thumb(b, n)
                    }
                }
            }
        }
    } catch (_: Exception) {
    }
    thumbCache.put(key, t)
    return t
}

@Composable
fun HomeScreen(onOpen: (Uri, String) -> Unit) {
    val ctx = LocalContext.current
    var files by remember { mutableStateOf(Store.list(ctx)) }
    val snack = remember { SnackbarHostState() }
    var message by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(message) {
        message?.let {
            snack.showSnackbar(it)
            message = null
        }
    }

    val scanLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            val pdf = GmsDocumentScanningResult.fromActivityResultIntent(r.data)?.pdf
            if (pdf != null) {
                try {
                    val f = Store.saveFrom(ctx, pdf.uri)
                    files = Store.list(ctx)
                    onOpen(Store.uriFor(ctx, f), f.name)
                } catch (e: Exception) {
                    message = "Gagal menyimpan hasil pindai"
                }
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onOpen(uri, Store.nameOf(ctx, uri))
    }

    fun startScan() {
        val opts = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        GmsDocumentScanning.getClient(opts)
            .getStartScanIntent(ctx as Activity)
            .addOnSuccessListener { sender ->
                scanLauncher.launch(IntentSenderRequest.Builder(sender).build())
            }
            .addOnFailureListener { message = "Pemindai tidak tersedia di perangkat ini" }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snack) },
        topBar = {
            TopAppBar(
                title = { Text("Nex Scan", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ActionCard(
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.ic_scan,
                        label = "Pindai Dokumen",
                        filled = true,
                        onClick = { startScan() }
                    )
                    ActionCard(
                        modifier = Modifier.weight(1f),
                        icon = R.drawable.ic_pdf,
                        label = "Buka PDF",
                        filled = false,
                        onClick = { picker.launch(arrayOf("application/pdf")) }
                    )
                }
            }
            item {
                Text(
                    "Dokumen",
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 16.sp,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            if (files.isEmpty()) {
                item {
                    Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "Belum ada dokumen.\nKetuk Pindai Dokumen untuk memulai.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            } else {
                items(files, key = { it.path }) { f ->
                    DocRow(
                        f = f,
                        onOpen = { onOpen(Store.uriFor(ctx, f), f.name) },
                        onShare = { Store.share(ctx, Store.uriFor(ctx, f)) },
                        onRename = { renaming = f },
                        onDelete = { deleting = f }
                    )
                }
            }
        }
    }

    renaming?.let { f ->
        var text by remember(f.path) { mutableStateOf(f.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Ganti nama") },
            text = {
                OutlinedTextField(value = text, onValueChange = { text = it }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    if (!Store.rename(f, text)) message = "Nama tidak valid atau sudah dipakai"
                    files = Store.list(ctx)
                    renaming = null
                }) { Text("Simpan") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Batal") } }
        )
    }

    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Hapus dokumen?") },
            text = { Text(f.name) },
            confirmButton = {
                TextButton(onClick = {
                    f.delete()
                    files = Store.list(ctx)
                    deleting = null
                }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Batal") } }
        )
    }
}

@Composable
private fun ActionCard(
    modifier: Modifier,
    icon: Int,
    label: String,
    filled: Boolean,
    onClick: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = if (filled) cs.primary else cs.surface,
        border = if (filled) null else BorderStroke(1.dp, cs.outline)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(40.dp).clip(CircleShape)
                    .background(if (filled) Color.White.copy(alpha = 0.22f) else cs.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(icon), null,
                    tint = if (filled) Color.White else cs.primary
                )
            }
            Text(
                label,
                fontWeight = FontWeight.SemiBold,
                color = if (filled) Color.White else cs.onSurface
            )
        }
    }
}

@Composable
private fun DocRow(
    f: File,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val ctx = LocalContext.current
    val cs = MaterialTheme.colorScheme
    var thumb by remember(f.path, f.lastModified()) { mutableStateOf<Thumb?>(null) }
    LaunchedEffect(f.path, f.lastModified()) {
        thumb = withContext(Dispatchers.IO) { loadThumb(f) }
    }
    var menu by remember { mutableStateOf(false) }
    val date = remember(f.lastModified()) {
        SimpleDateFormat("d MMM yyyy, HH:mm", Locale("id", "ID")).format(Date(f.lastModified()))
    }

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = cs.surface,
        border = BorderStroke(1.dp, cs.outline),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                Modifier.width(56.dp).height(74.dp).clip(RoundedCornerShape(8.dp))
                    .background(cs.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                val b = thumb?.bmp
                if (b != null) {
                    Image(b.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Icon(painterResource(R.drawable.ic_pdf), null, tint = cs.primary)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    f.nameWithoutExtension,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = cs.onSurface
                )
                val pages = thumb?.pages ?: 0
                val size = Formatter.formatShortFileSize(ctx, f.length())
                Text(
                    if (pages > 0) "$pages halaman · $size" else size,
                    fontSize = 12.sp, color = cs.onSurfaceVariant
                )
                Text(date, fontSize = 12.sp, color = cs.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Default.MoreVert, null, tint = cs.onSurfaceVariant)
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Bagikan") }, onClick = { menu = false; onShare() })
                    DropdownMenuItem(text = { Text("Ganti nama") }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(
                        text = { Text("Hapus", color = cs.error) },
                        onClick = { menu = false; onDelete() }
                    )
                }
            }
        }
    }
}
