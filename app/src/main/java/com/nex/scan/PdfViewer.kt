@file:OptIn(ExperimentalMaterial3Api::class)

package com.nex.scan

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.tween
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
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
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlin.math.min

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
                    textAlign = TextAlign.Center
                )
                d == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                else -> PagesView(d)
            }
        }
    }
}

/**
 * Semua halaman diletakkan di satu kanvas. Zoom dan geser hanya mengubah satu transformasi
 * (skala + translasi), seperti aplikasi PDF pada umumnya, jadi titik di bawah jari
 * tetap di tempatnya dan tidak bergantung pada tata letak daftar.
 */
@Composable
private fun PagesView(doc: PdfDoc) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val decay = rememberSplineBasedDecay<Float>()

    var scale by remember { mutableFloatStateOf(1f) }
    var tx by remember { mutableFloatStateOf(0f) }
    var ty by remember { mutableFloatStateOf(0f) }
    var renderScale by remember { mutableFloatStateOf(1f) }
    val flingJobs = remember { mutableListOf<Job>() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val baseW = maxWidth
        val basePx = with(density) { baseW.toPx() }
        val viewH = with(density) { maxHeight.toPx() }
        val padPx = with(density) { 8.dp.toPx() }
        val maxScale = 4f

        val pageH = remember(doc, basePx) {
            FloatArray(doc.pageCount) { (basePx - 2 * padPx) / doc.ratios[it] }
        }
        val tops = remember(pageH) {
            FloatArray(pageH.size).also { t ->
                var y = padPx
                for (i in pageH.indices) {
                    t[i] = y
                    y += pageH[i] + padPx
                }
            }
        }
        val contentH = (if (tops.isEmpty()) 0f else tops.last() + pageH.last()) + padPx

        fun clampX(x: Float, s: Float): Float = x.coerceIn(min(0f, basePx - basePx * s), 0f)
        fun clampY(y: Float, s: Float): Float = y.coerceIn(min(0f, viewH - contentH * s), 0f)

        fun cancelFling() {
            flingJobs.forEach { it.cancel() }
            flingJobs.clear()
        }

        // Titik konten yang tadinya di prevC dipindah ke curC, sambil skala berubah z kali.
        fun transformBy(prevC: Offset, curC: Offset, z: Float) {
            val s = (scale * z).coerceIn(1f, maxScale)
            val r = s / scale
            val nx = curC.x - (prevC.x - tx) * r
            val ny = curC.y - (prevC.y - ty) * r
            scale = s
            tx = clampX(nx, s)
            ty = clampY(ny, s)
        }

        fun fling(vx: Float, vy: Float) {
            cancelFling()
            flingJobs += scope.launch {
                AnimationState(initialValue = ty, initialVelocity = vy).animateDecay(decay) {
                    val c = clampY(value, scale)
                    ty = c
                    if (c != value) cancelAnimation()
                }
            }
            flingJobs += scope.launch {
                AnimationState(initialValue = tx, initialVelocity = vx).animateDecay(decay) {
                    val c = clampX(value, scale)
                    tx = c
                    if (c != value) cancelAnimation()
                }
            }
        }

        LaunchedEffect(basePx, viewH) {
            tx = clampX(tx, scale)
            ty = clampY(ty, scale)
        }

        val current by remember(tops) {
            derivedStateOf {
                val yc = (viewH / 2f - ty) / scale
                var idx = 0
                for (i in tops.indices) {
                    if (tops[i] <= yc) idx = i else break
                }
                idx
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .pointerInput(basePx, viewH) {
                    detectTapGestures(onDoubleTap = { o ->
                        cancelFling()
                        val target = if (scale > 1.5f) 1f else 2.5f
                        val from = scale
                        scope.launch {
                            animate(0f, 1f, animationSpec = tween(220)) { f, _ ->
                                val want = from + (target - from) * f
                                transformBy(o, o, want / scale)
                            }
                            renderScale = scale
                        }
                    })
                }
                .pointerInput(basePx, viewH) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        cancelFling()
                        val vt = VelocityTracker()
                        var pastSlop = false
                        var zoomAcc = 1f
                        var panAcc = Offset.Zero
                        var lastN = 1
                        do {
                            val ev = awaitPointerEvent()
                            val n = ev.changes.count { it.pressed }
                            if (ev.changes.none { it.isConsumed }) {
                                val z = ev.calculateZoom()
                                val pan = ev.calculatePan()
                                if (!pastSlop) {
                                    zoomAcc *= z
                                    panAcc += pan
                                    val zoomMotion = abs(1f - zoomAcc) * ev.calculateCentroidSize(useCurrent = false)
                                    if (zoomMotion > slop || panAcc.getDistance() > slop) pastSlop = true
                                }
                                if (pastSlop) {
                                    val prevC = ev.calculateCentroid(useCurrent = false)
                                    val curC = ev.calculateCentroid(useCurrent = true)
                                    if (prevC.isSpecified && curC.isSpecified && (z != 1f || pan != Offset.Zero)) {
                                        transformBy(prevC, curC, z)
                                    }
                                    if (n == 1) {
                                        if (lastN != 1) vt.resetTracking()
                                        ev.changes.firstOrNull { it.pressed }?.let { vt.addPointerInputChange(it) }
                                    } else if (n >= 2) {
                                        vt.resetTracking()
                                    }
                                    ev.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            }
                            if (n > 0) lastN = n
                        } while (ev.changes.any { it.pressed })
                        renderScale = scale
                        if (pastSlop) {
                            val v = vt.calculateVelocity()
                            if (abs(v.x) > 50f || abs(v.y) > 50f) fling(v.x, v.y)
                        }
                    }
                }
        ) {
            Column(
                modifier = Modifier
                    .wrapContentHeight(Alignment.Top, unbounded = true)
                    .width(baseW)
                    .graphicsLayer {
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = scale
                        scaleY = scale
                        translationX = tx
                        translationY = ty
                    }
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val widthPx = (basePx * renderScale).toInt().coerceIn(200, 2400)
                for (i in 0 until doc.pageCount) {
                    // 2 = render, 1 = pertahankan bitmap yang ada, 0 = kosongkan (jauh dari layar)
                    val zone = remember(i, tops, viewH) {
                        derivedStateOf {
                            val top = tops[i] * scale + ty
                            val bottom = (tops[i] + pageH[i]) * scale + ty
                            when {
                                bottom > -viewH * 1.5f && top < viewH * 2.5f -> 2
                                bottom > -viewH * 3f && top < viewH * 4f -> 1
                                else -> 0
                            }
                        }
                    }
                    PageItem(doc, i, widthPx, zone)
                }
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            shape = CircleShape,
            color = Color(0xCC0F1B33)
        ) {
            Text(
                "${current + 1} / ${doc.pageCount}",
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                color = Color.White, fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun PageItem(doc: PdfDoc, index: Int, widthPx: Int, zoneState: State<Int>) {
    var bmp by remember(index) { mutableStateOf<Bitmap?>(null) }
    val zone = zoneState.value
    val render = zone == 2
    val clear = zone == 0

    LaunchedEffect(index, widthPx, render, clear) {
        if (render) {
            val b = withContext(Dispatchers.IO) { doc.render(index, widthPx) }
            if (b != null) bmp = b
        } else if (clear) {
            bmp = null
        }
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
