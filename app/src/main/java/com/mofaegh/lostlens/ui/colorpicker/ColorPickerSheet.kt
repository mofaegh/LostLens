package com.mofaegh.lostlens.ui.colorpicker

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class LostLensColor(
    val name: String,
    val color: Color
)

val LostLensColors = listOf(
    LostLensColor("Black", Color(0xFF111111)),
    LostLensColor("Gray", Color(0xFF777777)),
    LostLensColor("White", Color(0xFFF2F2F2)),

    LostLensColor("Red", Color(0xFFE53935)),
    LostLensColor("Orange", Color(0xFFFB8C00)),
    LostLensColor("Yellow", Color(0xFFFDD835)),

    LostLensColor("Green", Color(0xFF43A047)),
    LostLensColor("Teal", Color(0xFF00897B)),
    LostLensColor("Cyan", Color(0xFF00ACC1)),

    LostLensColor("Blue", Color(0xFF1E88E5)),
    LostLensColor("Navy", Color(0xFF283593)),
    LostLensColor("Purple", Color(0xFF8E24AA)),

    LostLensColor("Pink", Color(0xFFD81B60)),
    LostLensColor("Brown", Color(0xFF6D4C41)),
    LostLensColor("Beige", Color(0xFFD7CCC8))
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ColorPickerSheet(
    selectedColor: LostLensColor?,
    onColorSelected: (LostLensColor) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {

            Text(
                text = "Choose a color",
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Pick the closest color. It doesn't need to be exact.",
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(modifier = Modifier.height(28.dp))

            LostLensColors
                .chunked(5)
                .forEach { rowColors ->

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {

                        rowColors.forEach { item ->

                            val isSelected = item == selectedColor

                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {

                                androidx.compose.foundation.layout.Box(
                                    modifier = Modifier
                                        .size(52.dp)
                                        .clip(CircleShape)
                                        .background(item.color)
                                        .then(
                                            if (isSelected) {
                                                Modifier.border(
                                                    width = 3.dp,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    shape = CircleShape
                                                )
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .clickable {
                                            onColorSelected(item)
                                        }
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = item.name,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))
                }
        }
    }
}