package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.data.RoamingRepository
import coil.compose.AsyncImage

@Composable
fun RoamingIqLogo(
  size: Dp = 72.dp,
  showWordmark: Boolean = true,
  textSize: androidx.compose.ui.unit.TextUnit = 28.sp,
  customLogoUrl: String? = null
) {
  val branding by RoamingRepository.brandingFlow.collectAsState()
  val effectiveLogoUrl = if (!customLogoUrl.isNullOrBlank()) customLogoUrl else branding.mainLogoUrl
  val primaryColor = Color(android.graphics.Color.parseColor(branding.primaryColorHex))
  val secondaryColor = Color(android.graphics.Color.parseColor(branding.secondaryColorHex))
  val bgColor = Color(android.graphics.Color.parseColor(branding.backgroundColorHex))

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.Center
  ) {
    Surface(
      shape = RoundedCornerShape(18.dp),
      color = Color.Transparent,
      modifier = Modifier.size(size)
    ) {
      if (effectiveLogoUrl.isNotBlank() &&
        (effectiveLogoUrl.startsWith("http") || effectiveLogoUrl.startsWith("content")) &&
        !effectiveLogoUrl.contains("diveagar") &&
        !effectiveLogoUrl.contains("github") &&
        !effectiveLogoUrl.contains("unsplash")
      ) {
        AsyncImage(
          model = effectiveLogoUrl,
          contentDescription = "RoamingIQ Logo",
          modifier = Modifier.fillMaxSize()
        )
      } else {
        androidx.compose.foundation.Image(
          painter = androidx.compose.ui.res.painterResource(id = com.example.R.drawable.roamingiq_logo_asset),
          contentDescription = "RoamingIQ Mountain Peak Logo",
          modifier = Modifier.fillMaxSize()
        )
      }
    }

    if (showWordmark) {
      Spacer(modifier = Modifier.height(10.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
          "Roaming",
          fontWeight = FontWeight.ExtraBold,
          fontSize = textSize,
          color = Color.White
        )
        Text(
          "IQ",
          fontWeight = FontWeight.ExtraBold,
          fontSize = textSize,
          color = primaryColor
        )
      }
      Text(
        branding.tagline,
        fontSize = 12.sp,
        color = Color.LightGray
      )
    }
  }
}

