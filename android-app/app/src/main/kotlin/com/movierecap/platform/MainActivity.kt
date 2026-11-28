package com.movierecap.platform

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.movierecap.platform.ui.navigation.AppNavHost
import com.movierecap.platform.ui.theme.ApplySystemBars
import com.movierecap.platform.ui.theme.MovieRecapTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MovieRecapTheme {
                ApplySystemBars(activity = this)
                val container = (application as MovieRecapApp).container
                AppNavHost(container)
            }
        }
    }
}