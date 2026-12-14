package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.ui.theme.LocalNeumorphicPalette

import androidx.compose.material.icons.filled.Lock

@Composable
fun ParentalPinDialog(
    onDismiss: () -> Unit,
    onSuccess: () -> Unit,
    viewModel: MainViewModel,
    subtitle: String = "Kısıtlı içeriği açmak için ebeveyn PIN kodunu giriniz"
) {
    val palette = LocalNeumorphicPalette.current
    var enteredText by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            modifier = Modifier
                .width(360.dp)
                .liquidGlassSurface(
                    cornerRadius = 22.dp,
                    elevation = 12.dp,
                    surfaceColor = palette.surface,
                    accentTint = palette.accentPrimary.copy(alpha = 0.25f)
                )
                .clip(RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LiquidGlassIconOrb(
                    icon = Icons.Default.Lock,
                    contentDescription = "Ebeveyn Kilidi",
                    accentColor = palette.accentPrimary,
                    isActive = true,
                    orbSize = 44.dp,
                    iconSize = 21.dp,
                    cornerRadius = 14.dp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Ebeveyn Kilidi",
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(18.dp))

                // Recessed LED socket row for PIN dots
                Row(
                    modifier = Modifier
                        .neumorphicInset(cornerRadius = 12.dp, depth = 2.dp)
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (i in 0 until 4) {
                        SkeuomorphicLedDot(
                            color = palette.accentPrimary,
                            isActive = i < enteredText.length,
                            size = 12.dp
                        )
                    }
                }

                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = errorMessage ?: "",
                        color = palette.accentDanger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Spacer(modifier = Modifier.height(22.dp))

                val buttons = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("Sil", "0", "Tamam")
                )

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    buttons.forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            row.forEach { char ->
                                PinButton(
                                    char = char,
                                    onClick = {
                                        when (char) {
                                            "Sil" -> {
                                                if (enteredText.isNotEmpty()) {
                                                    enteredText = enteredText.dropLast(1)
                                                    errorMessage = null
                                                }
                                            }
                                            "Tamam" -> {
                                                if (enteredText.length == 4) {
                                                    val ok = viewModel.verifyPinAndUnlock(enteredText)
                                                    if (ok) {
                                                        onSuccess()
                                                    } else {
                                                        errorMessage = "Hatalı PIN! Lütfen tekrar deneyiniz."
                                                        enteredText = ""
                                                    }
                                                }
                                            }
                                            else -> {
                                                if (enteredText.length < 4) {
                                                    enteredText += char
                                                    errorMessage = null
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                TextButton(onClick = onDismiss) {
                    Text("İptal", color = palette.accentPrimary, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun PinButton(
    char: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalNeumorphicPalette.current
    val interactionSource = remember { MutableInteractionSource() }
    val isFocusedByInteraction by interactionSource.collectIsFocusedAsState()
    var hasFocus by remember { mutableStateOf(false) }
    val isFocused = isFocusedByInteraction || hasFocus

    val keySurface = if (isFocused) palette.raised else palette.surface

    val keyTint = when {
        isFocused -> palette.focusRingPrimary
        char == "Kaydet" || char == "Tamam" -> palette.accentPrimary
        char == "Sil" -> palette.accentDanger
        else -> MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .size(54.dp)
            .tvFocusGlow(
                isFocused = isFocused,
                cornerRadius = 27.dp,
                focusedScale = 1.12f,
                borderWidth = 2.5.dp
            )
            .neumorphicExtruded(
                cornerRadius = 27.dp,
                shadowElevation = if (isFocused) 5.dp else 3.dp,
                surfaceColor = keySurface,
                accentTint = if (isFocused) palette.focusRingPrimary else null
            )
            .clip(CircleShape)
            .onFocusChanged { hasFocus = it.isFocused }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        when (char) {
            "Sil" -> Icon(
                imageVector = Icons.Default.Delete,
                contentDescription = "Sil",
                tint = keyTint,
                modifier = Modifier.size(19.dp)
            )
            "Tamam" -> Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = "Tamam",
                tint = keyTint,
                modifier = Modifier.size(19.dp)
            )
            "Kaydet" -> Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Kaydet",
                tint = keyTint,
                modifier = Modifier.size(21.dp)
            )
            else -> Text(
                text = char,
                color = keyTint,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        }
    }
}
