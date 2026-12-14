@file:OptIn(ExperimentalMaterial3Api::class)

package com.nex.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.roundToInt

class PdfDoc(private val renderer: PdfRenderer, private val pfd: ParcelFileDescriptor) {
    private val lock = Mutex()

    @Volatile
    private var closed = false
    val pageCount: Int = renderer.pageCount

    val ratios: FloatArray = FloatArray(pageCount) { i ->
        try {
            renderer.openPage(i).use { it.width.toFloat() / it.height }
        } catch (_: Exception) {
            0.707f
        }
    }

    suspend fun render(index: Int, width: Int): Bitmap? = lock.withLock {
        if (closed) {
            null
        } else {
            try {
                renderer.openPage(index).use { p ->
                    val h = (width.toFloat() * p.height / p.width).toInt().coerceAtLeast(1)
                    val b = Bitmap.createBitmap(width, h, Bitmap.Config.ARGB_8888)
                    b.eraseColor(AColor.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    b
                }
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun close() = lock.withLock {
        if (!closed) {
            closed = true
            try {
                renderer.close()
                pfd.close()
            } catch (_: Exception) {
            }
        }
    }
}

private fun openDoc(ctx: Context, uri: Uri): PdfDoc {
    fun tryOpen(p: ParcelFileDescriptor?): PdfDoc? {
        if (p == null) return null
        return try {
            PdfDoc(PdfRenderer(p), p)
        } catch (_: Exception) {
            try { p.close() } catch (_: Exception) {}
            null
        }
    }

    val direct = try {
        ctx.contentResolver.openFileDescriptor(uri, "r")
    } catch (_: Exception) {
        null
    }
    tryOpen(direct)?.let { return it }

    val tmp = File(ctx.cacheDir, "view.pdf")
    ctx.contentResolver.openInputStream(uri)!!.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
    return tryOpen(ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY))
        ?: throw IOException("PDF tidak dapat dibuka")
}

@Composable
fun PdfViewer(uri: Uri, title: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    var doc by remember(uri) { mutableStateOf<PdfDoc?>(null) }
    var error by remember(uri) { mutableStateOf<String?>(null) }

    LaunchedEffect(uri) {
        try {
            doc = withContext(Dispatchers.IO) { openDoc(ctx, uri) }
        } catch (_: Exception) {
            error = "PDF tidak dapat dibuka.\nFile mungkin rusak atau dikunci password."
        }
    }
    DisposableEffect(uri) {
        onDispose {
            val d = doc
            if (d != null) CoroutineScope(Dispatchers.IO).launch { d.close() }
        }
    }

    val cs = MaterialTheme.colorScheme
    Scaffold(
        containerColor = cs.surfaceVariant,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title.removeSuffix(".pdf").removeSuffix(".PDF"),
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontSize = 17.sp, fontWeight = FontWeight.SemiBold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Kembali")
                    }
                },
                actions = {
                    IconButton(onClick = { Store.share(ctx, uri) }) {
                        Icon(Icons.Default.Share, contentDescription = "Bagikan")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background)
            )
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            val d = doc
            when {
                error != null -> Text(
                    error!!,
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = cs.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center
                )
                d == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> PagesView(d)
            }
        }
    }
}

private class Anchor(val index: Int, val fy: Float, val fx: Float)

@Composable
private fun PagesView(doc: PdfDoc) {
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    var scale by remember { mutableFloatStateOf(1f) }
    var renderScale by remember { mutableFloatStateOf(1f) }
    var offX by remember { mutableFloatStateOf(0f) }

    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val baseW = maxWidth
        val basePx = with(density) { baseW.toPx() }
        val padPx = with(density) { 8.dp.toPx() }

        fun clampX(x: Float, s: Float): Float = x.coerceIn(-(basePx * s - basePx), 0f)

        // Catat titik konten yang sedang berada di bawah posisi p.
        fun anchorAt(p: Offset): Anchor {
            val items = listState.layoutInfo.visibleItemsInfo
            val item = items.lastOrNull { it.offset + padPx <= p.y } ?: items.firstOrNull()
            val fy = if (item != null && item.size > 0) (p.y - (item.offset + padPx)) / item.size else 0f
            return Anchor(item?.index ?: 0, fy, (p.x - offX) / (basePx * scale))
        }

        // Atur skala baru sehingga titik anchor berada di posisi cur. Dihitung mutlak
        // dari anchor, bukan dari tata letak lama, jadi tidak ada geseran yang menumpuk.
        fun applyAnchor(a: Anchor, cur: Offset, newScale: Float) {
            val s = newScale.coerceIn(1f, 4f)
            val newSize = (basePx * s - 2 * padPx) * doc.ratios[a.index]
            listState.requestScrollToItem(a.index, (padPx - cur.y + a.fy * newSize).roundToInt())
            offX = clampX(cur.x - a.fx * basePx * s, s)
            scale = s
        }

        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(basePx) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        var anchor: Anchor? = null
                        var lastCount = 0
                        do {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val n = ev.changes.count { it.pressed }
                            if (n >= 2) {
                                val cur = ev.calculateCentroid(useCurrent = true)
                                if (cur.isSpecified) {
                                    val a = anchor
                                    if (a == null || n != lastCount) {
                                        anchor = anchorAt(cur)
                                    } else {
                                        applyAnchor(a, cur, scale * ev.calculateZoom())
                                    }
                                }
                                lastCount = n
                                ev.changes.forEach { it.consume() }
                            } else {
                                anchor = null
                                lastCount = n
                                if (scale > 1f && n == 1) {
                                    val c = ev.changes.first()
                                    offX = clampX(offX + c.positionChange().x, scale)
                                }
                            }
                        } while (ev.changes.any { it.pressed })
                        renderScale = scale
                    }
                }
                .pointerInput(basePx) {
                    detectTapGestures(onDoubleTap = { o ->
                        val target = if (scale > 1.5f) 1f else 2.5f
                        applyAnchor(anchorAt(o), o, target)
                        renderScale = scale
                    })
                }
        ) {
            LazyColumn(
                modifier = Modifier
                    .wrapContentWidth(Alignment.Start, unbounded = true)
                    .width(baseW * scale)
                    .fillMaxHeight()
                    .offset { IntOffset(offX.roundToInt(), 0) },
                state = listState,
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(List(doc.pageCount) { it }) { index, _ ->
                    PageItem(doc, index, (basePx * renderScale).toInt().coerceIn(200, 2400))
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            shape = CircleShape,
            color = Color(0xCC0F1B33)
        ) {
            Text(
                "${listState.firstVisibleItemIndex + 1} / ${doc.pageCount}",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color.White, fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun PageItem(doc: PdfDoc, index: Int, widthPx: Int) {
    var bmp by remember(index) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(index, widthPx) {
        val b = withContext(Dispatchers.IO) { doc.render(index, widthPx) }
        if (b != null) bmp = b
    }

    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(doc.ratios[index])
            .shadow(2.dp, RoundedCornerShape(4.dp))
            .background(Color.White)
    ) {
        bmp?.let {
            Image(
                it.asImageBitmap(), contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds
            )
        }
    }
}
