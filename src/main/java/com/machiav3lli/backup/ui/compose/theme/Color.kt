package com.machiav3lli.backup.ui.compose.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.machiav3lli.backup.R

val ColorNotInstalled @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
val ColorDisabled = Color(0xFF888888)
val ColorSystem = Color(0xFF4590FE)
val ColorUser = Color(0xFFFE9045)
val ColorSpecial = Color(0xFF9045FE)
val ColorAPK = Color(0xFF3AEA85)
val ColorData = Color(0xFFF445B0)
val ColorDeData = Color(0xFFFADB18)
val ColorExtDATA = Color(0xFFB3CDFF)
val ColorOBB = Color(0xFFCAFB68)
val ColorMedia = Color(0xFFFF8098)
val ColorUpdated = Color(0xFFFF0000)
val ColorExodus = Color(0xFFAB47BC)

val presetColors = mapOf(
    // Solina brand purple first: it is the default seed colour.
    0xFF7C3AED to R.string.color_brand_purple,
    0xFF336644 to R.string.color_green,
    0xFF2266BB to R.string.color_blue,
    0xFFBBAADD to R.string.color_purple,
    0xFF4499AA to R.string.color_teal,
    0xFFEE9955 to R.string.color_orange,
    0xFFCCAABB to R.string.color_pink,
    0xFFCC3344 to R.string.color_red,
)


val RedComet = Color(0xFFEE2255)
val FinePurple = Color(0xFF7B1FA2)
val CalmIndigo = Color(0xFF303F9F)
val Turquoise = Color(0xFF00E5FF)
val BoldGreen = Color(0xFF00E676)
val ChartreuseLime = Color(0xFFB1E401)
val ThunderYellow = Color(0xFFF3DF00)
val ApricotOrange = Color(0xFFFF9100)
val PumpkinPerano = Color(0xFFAAAAFF)

val ArcticCyan = Color(0xFF26C6DA)
val OceanTeal = Color(0xFF4DB6AC)
val Limette = Color(0xFFAEEA00)
val TigerAmber = Color(0xFFEEAA33)
val LavaOrange = Color(0xFFFF3D00)
val FlamingoPink = Color(0xFFFF8098)
val Slate = Color(0xFF37474F)
val AzureBlue = Color(0xFF163DE0)
val Mint = Color(0xFF7FFFCC)
