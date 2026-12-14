package com.example.utils

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LetterAvatar(
    name: String,
    modifier: Modifier = Modifier
) {
    val initials = name.trim().split("\\s+".toRegex())
        .take(2)
        .joinToString("") { it.firstOrNull()?.uppercase() ?: "" }
        .take(2)

    val colors = listOf(
        Color(0xFFE94560), // Ruby Red
        Color(0xFF0F3460), // Space Blue
        Color(0xFF2C1E14), // Deep Espresso
        Color(0xFF533483), // Midnight Violet
        Color(0xFF1B4F72), // Navy Blue
        Color(0xFF117A65), // Teal Green
        Color(0xFF7D6608), // Dark Gold
        Color(0xFF78281F), // Crimson
        Color(0xFF1F618D), // Steel Blue
        Color(0xFF5B2C6F)  // Plum Purple
    )

    val bgIndex = (name.hashCode() and Integer.MAX_VALUE) % colors.size
    val bgColor = colors[bgIndex]

    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(
                Brush.radialGradient(
                    colors = listOf(
                        bgColor.copy(alpha = 0.85f),
                        bgColor,
                        Color.Black.copy(alpha = 0.45f)
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.35f), Color.Black.copy(alpha = 0.5f))
                ),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initials.ifBlank { "?" },
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 15.sp
        )
    }
}
