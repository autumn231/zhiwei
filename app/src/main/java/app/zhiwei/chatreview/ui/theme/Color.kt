package app.zhiwei.chatreview.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 理性克制 · 暖纸素雅风 Design Tokens (aligned with Material 3 ColorScheme).
 */
object ZhiweiPalette {
    val PaperSurface = Color(0xFFF6F3EC)          // 暖宣纸底
    val IvoryCard = Color(0xFFFDFBF7)             // 象牙白纸
    val LinenLow = Color(0xFFEFEAE0)              // 柔麻浅灰
    val OatContainer = Color(0xFFE8E2D5)          // 暖燕麦
    val InkOutline = Color(0xFFDDD5C7)            // 细线墨痕
    val InkStrongOutline = Color(0xFFC8BFAE)      // 输入框/按钮强描边

    val CharcoalInk = Color(0xFF25231F)           // 深墨炭
    val WarmGraphite = Color(0xFF5E5A52)          // 暖石墨
    val StoneMuted = Color(0xFF8A8479)            // 淡石灰

    val SagePrimary = Color(0xFF3D6B5E)           // 鼠尾草矿物青
    val OnSagePrimary = Color(0xFFFBF9F5)         // 象牙白文字
    val CeladonContainer = Color(0xFFDCEAE4)      // 淡青瓷雾
    val OnCeladonContainer = Color(0xFF1E3E35)

    val SlateSecondary = Color(0xFF5B6B76)        // 暖岩灰蓝
    val SlateContainer = Color(0xFFE2E7EA)
    val OnSlateContainer = Color(0xFF27343D)

    val TerracottaRisk = Color(0xFFB86B35)        // 陶土琥珀
    val TerracottaContainer = Color(0xFFF6E5D4)
    val OnTerracottaContainer = Color(0xFF6B3814)

    val CinnabarError = Color(0xFFA8423B)         // 哑光朱砂
    val CinnabarContainer = Color(0xFFF7DFDC)
    val OnCinnabarContainer = Color(0xFF5E1E19)

    // Avatar warm muted palette (8 indices, no WeChat avatar stored)
    val AvatarBackgrounds: List<Color> = listOf(
        Color(0xFFDCEAE4), // 0 青瓷
        Color(0xFFE2E7EA), // 1 岩蓝
        Color(0xFFF3E2D2), // 2 陶土浅
        Color(0xFFF0DFDF), // 3 藕粉浅
        Color(0xFFE8E5D3), // 4 麦芽
        Color(0xFFE2E0EC), // 5 灰紫
        Color(0xFFDDE7E0), // 6 竹影
        Color(0xFFECE2D6), // 7 暖沙
    )

    val AvatarForegrounds: List<Color> = listOf(
        Color(0xFF274A40),
        Color(0xFF33434E),
        Color(0xFF7B441C),
        Color(0xFF6D3535),
        Color(0xFF534B24),
        Color(0xFF423D5E),
        Color(0xFF2B4A37),
        Color(0xFF5C4731),
    )

    // Trend chart subtle semantic bands
    val BandPositive = Color(0xFFEBF2EE)
    val BandNeutral = Color(0xFFF3EFE6)
    val BandLow = Color(0xFFF1E7DD)

    // Consumer temperature glow tints & low-temperature ink
    val GlowPositive = Color(0xFFE4EFEA)          // 青瓷浅晕
    val GlowNeutral = Color(0xFFE8ECEE)           // 浅雾灰
    val GlowWarmClosing = Color(0xFFF6E8DA)       // 暖杏浅晕
    val GlowLow = Color(0xFFEDE7E1)               // 浅砂底
    val CoolBoundaryInk = Color(0xFF6E5E58)       // 哑光黛灰
    val IvoryHighlight = Color(0xFFFFFEFB)        // 暖纸高光
}
