package com.nex.scan

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {

    private class Viewing(val uri: Uri, val title: String)

    private var viewing by mutableStateOf<Viewing?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        handle(intent)
        setContent {
            NexTheme {
                val v = viewing
                BackHandler(enabled = v != null) { viewing = null }
                if (v == null) {
                    HomeScreen(onOpen = { uri, name -> viewing = Viewing(uri, name) })
                } else {
                    PdfViewer(uri = v.uri, title = v.title, onBack = { viewing = null })
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW) {
            i.data?.let { viewing = Viewing(it, Store.nameOf(this, it)) }
        }
    }
}
