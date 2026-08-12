package com.mofaegh.lostlens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.mofaegh.lostlens.ui.colorpicker.ColorPickerSheet
import com.mofaegh.lostlens.ui.colorpicker.LostLensColors
import com.mofaegh.lostlens.ui.home.HomeScreen

@Composable
fun LostLensApp() {

    var showColorPicker by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedColorName by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    val selectedColor = LostLensColors.find {
        it.name == selectedColorName
    }

    HomeScreen(
        selectedColor = selectedColor,
        onChooseColor = {
            showColorPicker = true
        },
        onAddPhoto = {
            // Photo picker will be added later
        },
        onStartSearch = {
            // Camera search will be added later
        }
    )

    if (showColorPicker) {
        ColorPickerSheet(
            selectedColor = selectedColor,
            onColorSelected = { color ->
                selectedColorName = color.name
                showColorPicker = false
            },
            onDismiss = {
                showColorPicker = false
            }
        )
    }
}