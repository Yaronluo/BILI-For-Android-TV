package com.bili.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bili.tv.ui.theme.BiliPink
import com.bili.tv.ui.theme.BiliTextSecondary

@Composable
fun TvEmptyState(
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    com.bili.tv.diagnostics.DiagnosticVisibleState("TvEmptyState", "empty")
    val iconSize = if (compact) 56.dp else 72.dp
    val contentPadding = if (compact) 12.dp else 28.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = if (compact) Arrangement.Top else Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(iconSize)
                .clip(CircleShape)
                .background(BiliPink.copy(alpha = 0.12f))
                .border(1.dp, BiliPink.copy(alpha = 0.32f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "空",
                color = Color.White.copy(alpha = 0.9f),
                fontSize = if (compact) 20.sp else 25.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Spacer(Modifier.size(if (compact) 10.dp else 16.dp))
        Text(
            text = title,
            color = Color.White,
            fontSize = if (compact) 18.sp else 20.sp,
            fontWeight = FontWeight.Bold,
        )
        if (description.isNotBlank()) {
            Spacer(Modifier.size(if (compact) 5.dp else 8.dp))
            Text(
                text = description,
                color = BiliTextSecondary,
                fontSize = if (compact) 13.sp else 14.sp,
            )
        }
    }
}
