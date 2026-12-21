package com.example.chibiruntime

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.chibiruntime.ui.main.MainScreen
import com.example.chibiruntime.ui.theme.ChibiRuntimeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ChibiRuntimeTheme { MainScreen() }
        }
    }
}
