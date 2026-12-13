package com.hudhur.core.ui

import android.content.Context
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener

/** A live database value (the old `.on('value')` listener); null until the first answer. */
@Composable
fun liveValue(key: Any, query: () -> Query): Any? {
    var v by remember(key) { mutableStateOf<Any?>(null) }
    DisposableEffect(key) {
        val q = query()
        val l = object : ValueEventListener {
            override fun onDataChange(s: DataSnapshot) { v = s.value ?: emptyMap<String, Any?>() }
            override fun onCancelled(e: DatabaseError) { v = v ?: emptyMap<String, Any?>() }
        }
        q.addValueEventListener(l)
        onDispose { q.removeEventListener(l) }
    }
    return v
}

/** Prints an HTML page with the system print dialog ("Save as PDF"), like the old window.print(). */
object Printer {
    private var keep: WebView? = null
    fun html(ctx: Context, title: String, html: String) {
        val wv = WebView(ctx)
        keep = wv
        wv.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val pm = ctx.getSystemService(Context.PRINT_SERVICE) as PrintManager
                pm.print(title, view.createPrintDocumentAdapter(title), PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4.asLandscape()).build())
            }
        }
        wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    const val CSS = "body{font-family:sans-serif;background:#fff;color:#1a1a2e;padding:24px;direction:rtl}h1{font-size:22px;color:#f5a623;margin-bottom:4px}" +
        "h2{font-size:15px;color:#161b2e;border-bottom:2px solid #f5a623;padding-bottom:6px}.sub{font-size:13px;color:#666;margin-bottom:20px}" +
        "table{width:100%;border-collapse:collapse;font-size:12px}th{background:#161b2e;color:#f5a623;padding:10px;text-align:right}td{padding:8px 10px;border-bottom:1px solid #eee}" +
        ".note-present{color:#22c55e;font-weight:700}.note-absent{color:#ef4444;font-weight:700}.note-excused{color:#3b82f6;font-weight:700}.note-leave{color:#a855f7;font-weight:700}.note-holiday{color:#f5a623;font-weight:700}"
}
