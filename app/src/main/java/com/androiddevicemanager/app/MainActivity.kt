package com.androiddevicemanager.app

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.content.IntentCompat
import com.androiddevicemanager.app.ui.Inbox
import com.androiddevicemanager.app.ui.Ui
import com.androiddevicemanager.app.ui.Root
import com.androiddevicemanager.app.ui.Theme

class MainActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 1)
        if (b == null) take(intent)
        setContent { Theme { Root() } }
    }

    override fun onNewIntent(i: Intent) { super.onNewIntent(i); take(i) }

    /** Archivos que otra app comparte con esta. */
    private fun take(i: Intent?) {
        val uris = when (i?.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(i, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(i, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        if (uris.isNotEmpty()) Inbox.take(uris) else i.getStringExtra(Intent.EXTRA_TEXT)?.let { t -> Inbox.link = Regex("https?://\\S+").find(t)?.value ?: return@let Ui.say("Comparte un archivo o un enlace a una app") }
    }
}
