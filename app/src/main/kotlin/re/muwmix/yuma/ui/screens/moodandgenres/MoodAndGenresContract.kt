package re.muwmix.yuma.ui.screens.moodandgenres

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import re.muwmix.yuma.ui.theme.zeroShape

internal val MoodAndGenresButtonShape: CornerBasedShape @Composable get() = zeroShape(24.dp)
internal val MoodAndGenresCoverShape: CornerBasedShape @Composable get() = zeroShape(16.dp)
internal val MoodAndGenresCoverSize = 80.dp
internal val MoodAndGenresArtworkRequestSize = 80.dp

val MoodAndGenresButtonHeight = 100.dp

internal const val CONTENT_TYPE_MOOD_GENRES_SHIMMER = "mood_genres_shimmer"
internal const val CONTENT_TYPE_MOOD_GENRES_ITEM = "mood_genres_item"
