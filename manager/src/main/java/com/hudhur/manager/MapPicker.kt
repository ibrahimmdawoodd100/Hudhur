package com.hudhur.manager

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hudhur.core.ui.Btn
import com.hudhur.core.ui.C
import com.hudhur.core.ui.Field
import com.hudhur.core.ui.Hint
import com.hudhur.core.ui.Row2
import com.hudhur.core.ui.Select
import com.hudhur.core.ui.Ui
import com.hudhur.core.ui.rememberScope
import com.hudhur.core.ui.task
import com.hudhur.core.util.LocationHelper
import com.hudhur.core.util.Places

/** State of the satellite map picker (the old Leaflet gz-map / wh-gz-map). */
class MapState(lat: Double? = null, lng: Double? = null, radiusM: Double = 300.0) {
    var lat by mutableStateOf(lat)
    var lng by mutableStateOf(lng)
    var value by mutableStateOf(if (radiusM >= 1000) "%.2f".format(radiusM / 1000) else radiusM.toLong().toString())
    var unit by mutableStateOf(if (radiusM >= 1000) "km" else "m")
    var others by mutableStateOf<List<Triple<Double, Double, Double>>>(emptyList())
    val radius: Double get() = (value.toDoubleOrNull() ?: 300.0).let { if (unit == "km") it * 1000 else it }
    fun setRadius(r: Double) { if (r >= 1000) { value = "%.2f".format(r / 1000); unit = "km" } else { value = r.toLong().toString(); unit = "m" } }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MapPicker(act: MainActivity, st: MapState, onSearchName: ((String) -> Unit)? = null) {
    val scope = rememberScope()
    var q by remember { mutableStateOf("") }
    var web by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    Column {
        Row2 {
            Field(q, { q = it }, "🔍 ابحث عن مكان", Modifier.weight(1f))
            Btn("بحث", Modifier.width(80.dp), C.Blue) {
                if (q.isBlank()) return@Btn
                Ui.toast("جاري البحث...")
                scope.task {
                    val p = Places.search(act, q.trim())
                    if (p != null) { st.lat = p.first; st.lng = p.second; onSearchName?.invoke(q.trim()); Ui.ok("تم تحديد الموقع ✅") }
                    else Ui.err("لم يتم العثور على الموقع، جرّب اسماً آخر")
                }
            }
        }
        Btn("📍 استخدم موقعي الحالي", color = C.Surface, small = true) {
            act.askLocation {
                Ui.toast("جاري تحديد موقعك...")
                scope.task {
                    val f = LocationHelper.currentFix(act, 15_000)
                    if (f != null) { st.lat = f.lat; st.lng = f.lng; Ui.ok("تم تحديد موقعك ✅") } else Ui.err("تعذّر تحديد الموقع، تأكد من إذن الموقع")
                }
            }
        }
        Row2 {
            Field(st.value, { st.value = it }, "نصف القطر", Modifier.weight(1f), number = true)
            Select("الوحدة", listOf("m" to "متر", "km" to "كيلومتر"), st.unit, { st.unit = it }, Modifier.weight(1f))
        }
        AndroidView(factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                setOnTouchListener { v, _ -> v.parent?.requestDisallowInterceptTouchEvent(true); false }
                addJavascriptInterface(object {
                    @JavascriptInterface fun pick(lat: Double, lng: Double) { Handler(Looper.getMainLooper()).post { st.lat = lat; st.lng = lng } }
                    @JavascriptInterface fun ready() { Handler(Looper.getMainLooper()).post { ready = true } }
                }, "Android")
                loadUrl("file:///android_asset/map.html")
                web = this
            }
        }, modifier = Modifier.fillMaxWidth().height(320.dp).clip(RoundedCornerShape(12.dp)))
        val la = st.lat; val ln = st.lng
        Hint(if (la != null && ln != null) "📌 %.6f ، %.6f".format(la, ln) else "اضغط على الخريطة لتحديد الموقع")
    }
    LaunchedEffect(ready, st.lat, st.lng, st.radius) {
        val w = web ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        val la = st.lat; val ln = st.lng
        if (la != null && ln != null) w.evaluateJavascript("setLoc($la,$ln,${st.radius})", null)
    }
    LaunchedEffect(ready, st.others) {
        val w = web ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        w.evaluateJavascript("showZones([" + st.others.joinToString(",") { "{lat:${it.first},lng:${it.second},radius:${it.third}}" } + "])", null)
    }
}
