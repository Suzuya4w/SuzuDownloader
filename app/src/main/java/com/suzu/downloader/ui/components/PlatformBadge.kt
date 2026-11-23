package com.suzu.downloader.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.suzu.downloader.data.model.SupportedPlatform
import com.suzu.downloader.ui.theme.SuzuDownloaderTheme

@Composable
fun PlatformBadge(
    platform: SupportedPlatform,
    modifier: Modifier = Modifier,
) {
    val (backgroundColor, textColor, label) = when (platform) {
        SupportedPlatform.INSTAGRAM -> Triple(
            Color(0xFFE1306C),
            Color.White,
            "IG",
        )
        SupportedPlatform.FACEBOOK -> Triple(
            Color(0xFF1877F2),
            Color.White,
            "FB",
        )
        SupportedPlatform.TIKTOK -> Triple(
            Color(0xFF010101),
            Color(0xFF00F2FE),
            "TikTok",
        )
        SupportedPlatform.X -> Triple(
            Color(0xFF14171A),
            Color.White,
            "X",
        )
        SupportedPlatform.YOUTUBE -> Triple(
            Color(0xFFFF0000),
            Color.White,
            "YouTube",
        )
        SupportedPlatform.REDDIT -> Triple(
            Color(0xFFFF4500),
            Color.White,
            "Reddit",
        )
        SupportedPlatform.PINTEREST -> Triple(
            Color(0xFFE60023),
            Color.White,
            "Pinterest",
        )
        SupportedPlatform.THREADS -> Triple(
            Color(0xFF101010),
            Color.White,
            "Threads",
        )
        SupportedPlatform.BLUESKY -> Triple(
            Color(0xFF0085FF),
            Color.White,
            "Bluesky",
        )
        SupportedPlatform.SOUNDCLOUD -> Triple(
            Color(0xFFFF5500),
            Color.White,
            "SoundCloud",
        )
        SupportedPlatform.BANDCAMP -> Triple(
            Color(0xFF1DA0C3),
            Color.White,
            "Bandcamp",
        )
        SupportedPlatform.TWITCH -> Triple(
            Color(0xFF9146FF),
            Color.White,
            "Twitch",
        )
        SupportedPlatform.DAILYMOTION -> Triple(
            Color(0xFF0066DC),
            Color.White,
            "Dailymotion",
        )
        SupportedPlatform.VIMEO -> Triple(
            Color(0xFF1AB7EA),
            Color.White,
            "Vimeo",
        )
        SupportedPlatform.DIRECT_LINK -> Triple(
            Color(0xFF2563EB),
            Color.White,
            "Direct",
        )
        SupportedPlatform.UNKNOWN -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            "Media",
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(backgroundColor.copy(alpha = 0.9f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun PlatformBadgePreview() {
    SuzuDownloaderTheme {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PlatformBadge(platform = SupportedPlatform.INSTAGRAM)
            PlatformBadge(platform = SupportedPlatform.TIKTOK)
            PlatformBadge(platform = SupportedPlatform.X)
            PlatformBadge(platform = SupportedPlatform.UNKNOWN)
        }
    }
}
