package com.smartgarage.android

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.smartgarage.android.ui.navigation.AppScaffold
import com.smartgarage.android.ui.theme.SmartGarageTheme

class MainActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark-only UI: light status/nav icons on the charcoal background.
        val bars = SystemBarStyle.dark(Color.parseColor("#121417"))
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        setContent {
            SmartGarageTheme {
                AppScaffold(widthSizeClass = calculateWindowSizeClass(this).widthSizeClass)
            }
        }
    }
}
