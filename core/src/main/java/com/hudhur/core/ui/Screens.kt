package com.hudhur.core.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.hudhur.core.data.Fb
import com.hudhur.core.data.FbConfig
import com.hudhur.core.data.userMessage

/**
 * First-run screen when the APK was built without the directory config:
 * paste the Firebase web config of the central directory project once.
 */
@Composable
fun ConnectionSetupScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var text by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    CenterScreen {
        Text("🔥", fontSize = 56.sp)
        Text("ربط التطبيق بالدليل المركزي", fontSize = 20.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(6.dp))
        Hint("الصق إعدادات Firebase لمشروع الدليل المركزي (Firebase Console → Project Settings → Your apps → Config). تُحفظ على هذا الجهاز ولن تُطلب مجدداً.", size = 13)
        Spacer(Modifier.height(12.dp))
        Field(text, { text = it; error = null }, "const firebaseConfig = { ... }", lines = 6)
        error?.let { Text(it, color = C.Red, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(12.dp))
        Btn("✅ حفظ وتشغيل") {
            val cfg = FbConfig.parseLoose(text)
            if (cfg == null) error = "يرجى لصق الإعدادات كاملة: apiKey و appId و projectId على الأقل"
            else { Fb.saveDirectoryConfig(ctx, cfg); onDone() }
        }
    }
}

private val Int.dp get() = androidx.compose.ui.unit.Dp(this.toFloat())

/** Username + password card (directoryLogin / directoryEmployeeLogin). */
@Composable
fun DirLoginScreen(icon: String, title: String, sub: String, onLogin: suspend (String, String) -> Unit, footer: @Composable () -> Unit = {}) {
    var user by rememberSaveable { mutableStateOf("") }
    var pass by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var busy by rememberSaveable { mutableStateOf(false) }
    val scope = rememberScope()
    CenterScreen {
        Logo(icon)
        Spacer(Modifier.height(16.dp))
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Black, textAlign = TextAlign.Center)
        Hint(sub, size = 13)
        Spacer(Modifier.height(20.dp))
        Field(user, { user = it.trim(); error = null }, "اسم المستخدم")
        Spacer(Modifier.height(10.dp))
        Field(pass, { pass = it; error = null }, "الرقم السري", password = true)
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = C.Red, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(16.dp))
        Btn(if (busy) "جاري التحقق..." else "✅ دخول", enabled = !busy) {
            if (user.isBlank() || pass.isBlank()) { error = "يرجى إدخال اسم المستخدم والرقم السري"; return@Btn }
            busy = true
            scope.task(onError = { error = it.userMessage(); busy = false }) { onLogin(user, pass); busy = false }
        }
        Spacer(Modifier.height(10.dp))
        footer()
    }
}
