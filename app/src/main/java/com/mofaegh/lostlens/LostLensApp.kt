package com.mofaegh.lostlens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.mofaegh.lostlens.ui.colorpicker.ColorPickerSheet
import com.mofaegh.lostlens.ui.colorpicker.LostLensColors
import com.mofaegh.lostlens.ui.home.HomeScreen
import com.mofaegh.lostlens.ui.search.SearchScreen

@Composable
fun LostLensApp() {

    val context = LocalContext.current

    var showColorPicker by rememberSaveable {
        mutableStateOf(false)
    }

    var selectedColorName by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var selectedPhotoUri by rememberSaveable {
        mutableStateOf<String?>(null)
    }

    var isSearching by rememberSaveable {
        mutableStateOf(false)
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

    val cameraPermissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {

                isSearching = true

            } else {

                Toast.makeText(
                    context,
                    "Camera permission is required to search.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    if (isSearching) {

        SearchScreen(
            selectedColorName = selectedColor?.name,
            selectedColorArgb = selectedColor?.color?.toArgb(),
            selectedPhotoUri = selectedPhotoUri,

            onBack = {
                isSearching = false
            }
        )

    } else {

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

                val cameraPermissionGranted =
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.CAMERA
                    ) == PackageManager.PERMISSION_GRANTED

                if (cameraPermissionGranted) {

                    isSearching = true

                } else {

                    cameraPermissionLauncher.launch(
                        Manifest.permission.CAMERA
                    )
                }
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
}