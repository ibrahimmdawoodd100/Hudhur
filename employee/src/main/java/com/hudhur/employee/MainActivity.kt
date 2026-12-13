package com.hudhur.employee

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import com.hudhur.core.data.HudhurFirebase
import com.hudhur.core.ui.components.NotConfiguredScreen
import com.hudhur.core.ui.theme.AppAccent
import com.hudhur.core.ui.theme.HudhurTheme

/** FragmentActivity (not ComponentActivity) because BiometricPrompt needs it. */
class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        HudhurFirebase.init(this)
        setContent {
            HudhurTheme(AppAccent.EMPLOYEE) {
                if (HudhurFirebase.isConfigured) EmployeeApp(this) else NotConfiguredScreen()
            }
        }
    }
}
