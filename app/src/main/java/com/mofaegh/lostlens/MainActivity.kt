package com.mofaegh.lostlens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.mofaegh.lostlens.ui.home.HomeScreen
import com.mofaegh.lostlens.ui.theme.LostLensTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()

        setContent {
            LostLensTheme {
                HomeScreen(
                    onChooseColor = {
                        // Color picker will be added next
                    },
                    onAddPhoto = {
                        // Photo picker will be added later
                    },
                    onStartSearch = {
                        // Camera search screen will be added later
                    }
                )
            }
        }
    }
}