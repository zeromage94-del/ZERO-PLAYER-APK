package re.muwmix.yuma.ui.theme

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow

/**
 * Аккуратная и глубокая тень для текста.
 * Спасает белый текст от растворения на светлых обложках.
 */
val SoftTextShadow = Shadow(
    color = Color.Black.copy(alpha = 0.3f), // Плотность темноты за буквами
    offset = Offset(0f, 2f),               // Смещение тени чуть вниз по оси Y
    blurRadius = 5f                        // Мягкость размытия контура букв
)
