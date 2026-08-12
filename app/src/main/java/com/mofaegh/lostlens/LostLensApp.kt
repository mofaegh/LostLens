package com.mofaegh.lostlens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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

    var selectedPhotoUri by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    val selectedColor = LostLensColors.find {
        it.name == selectedColorName
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->

        if (uri != null) {
            selectedPhotoUri = uri.toString()
        }
    }

    HomeScreen(
        selectedColor = selectedColor,
        selectedPhotoUri = selectedPhotoUri,

        onChooseColor = {
            showColorPicker = true
        },

        onAddPhoto = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(
                    ActivityResultContracts.PickVisualMedia.ImageOnly
                )
            )
        },

        onRemovePhoto = {
            selectedPhotoUri = null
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