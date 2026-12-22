/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.ui.car

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import re.muwmix.yuma.ui.main.LocalPlayerConnection
import re.muwmix.yuma.R
import re.muwmix.yuma.car.CarConnectionReceiver
import re.muwmix.yuma.car.CarMode
import re.muwmix.yuma.constants.CarAutoplayKey
import re.muwmix.yuma.extensions.togglePlayPause
import re.muwmix.yuma.playback.PlayerConnection
import re.muwmix.yuma.utils.rememberPreference

/** Mostra o modo carro por cima do app inteiro e mantém o aviso de conexão do carro igual à opção salva. */
@Composable
fun CarModeHost() {
    val context = LocalContext.current
    val (autoplay) = rememberPreference(CarAutoplayKey, false)
    LaunchedEffect(autoplay) { CarConnectionReceiver.setEnabled(context, autoplay) }

    val isOpen by CarMode.isOpen.collectAsStateWithLifecycle()
    val playerConnection = LocalPlayerConnection.current ?: return
    val voiceLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
            result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull { it.isNotBlank() }
                ?.let(playerConnection::playFromVoiceSearch)
        }
    if (!isOpen) return

    val voicePrompt = stringResource(R.string.car_voice_prompt)
    val voiceUnavailable = stringResource(R.string.car_voice_unavailable)
    Dialog(
        onDismissRequest = CarMode::close,
        properties =
            DialogProperties(
                dismissOnClickOutside = false,
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window ?: return@SideEffect
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            WindowCompat.getInsetsController(window, window.decorView).run {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        CarModeScreen(
            playerConnection = playerConnection,
            onVoice = {
                val intent =
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_PROMPT, voicePrompt)
                try {
                    voiceLauncher.launch(intent)
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(context, voiceUnavailable, Toast.LENGTH_LONG).show()
                }
            },
        )
    }
}

@Composable
private fun CarModeScreen(
    playerConnection: PlayerConnection,
    onVoice: () -> Unit,
) {
    val metadata by playerConnection.mediaMetadata.collectAsStateWithLifecycle()
    val noMusic = stringResource(R.string.car_nothing_playing)

    BoxWithConstraints(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
                .padding(24.dp),
    ) {
        val cover: @Composable (Modifier) -> Unit = { modifier ->
            AsyncImage(
                model = metadata?.thumbnailUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier =
                    modifier
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color.White.copy(alpha = 0.08f)),
            )
        }
        val details: @Composable () -> Unit = {
            CarText(metadata?.title ?: noMusic, metadata?.artists?.joinToString { it.name }.orEmpty())
        }

        if (maxWidth > maxHeight) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(32.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                cover(Modifier.fillMaxHeight().aspectRatio(1f, matchHeightConstraintsFirst = true))
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceEvenly,
                ) {
                    details()
                    CarProgress(playerConnection)
                    CarTransport(playerConnection, sideSize = 80.dp, playSize = 104.dp)
                    CarExtras(playerConnection, onVoice, size = 64.dp)
                }
            }
        } else {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    cover(Modifier.aspectRatio(1f))
                }
                details()
                CarProgress(playerConnection)
                CarTransport(playerConnection, sideSize = 96.dp, playSize = 128.dp)
                CarExtras(playerConnection, onVoice, size = 76.dp)
            }
        }
    }
}

@Composable
private fun CarText(
    title: String,
    artist: String,
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 32.sp,
            lineHeight = 38.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = artist,
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 22.sp,
            lineHeight = 28.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Só mostra o andamento: arrastar uma barra fina não é coisa para fazer dirigindo. */
@Composable
private fun CarProgress(playerConnection: PlayerConnection) {
    var fraction by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playerConnection) {
        while (true) {
            val player = playerConnection.player
            fraction =
                if (player.duration > 0) (player.currentPosition.toFloat() / player.duration).coerceIn(0f, 1f) else 0f
            delay(1_000)
        }
    }
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(shape)
                .background(Color.White.copy(alpha = 0.2f)),
    ) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
    }
}

@Composable
private fun CarTransport(
    playerConnection: PlayerConnection,
    sideSize: Dp,
    playSize: Dp,
) {
    val isPlaying by playerConnection.isPlaying.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarButton(R.drawable.skip_previous, stringResource(R.string.previous_track), sideSize) {
            playerConnection.seekToPrevious()
        }
        CarButton(
            icon = if (isPlaying) R.drawable.pause else R.drawable.play,
            label = stringResource(R.string.play_pause),
            size = playSize,
            background = MaterialTheme.colorScheme.primary,
            tint = MaterialTheme.colorScheme.onPrimary,
        ) {
            playerConnection.player.togglePlayPause()
        }
        CarButton(R.drawable.skip_next, stringResource(R.string.next), sideSize) {
            playerConnection.seekToNext()
        }
    }
}

@Composable
private fun CarExtras(
    playerConnection: PlayerConnection,
    onVoice: () -> Unit,
    size: Dp,
) {
    val song by playerConnection.currentSong.collectAsStateWithLifecycle(initialValue = null)
    val isShuffled by playerConnection.shuffleModeEnabled.collectAsStateWithLifecycle()
    val isLiked = song?.song?.liked == true
    val active = MaterialTheme.colorScheme.primary
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CarButton(
            icon = if (isLiked) R.drawable.favorite else R.drawable.favorite_border,
            label = stringResource(R.string.action_like),
            size = size,
            tint = if (isLiked) active else Color.White,
            onClick = playerConnection::toggleLike,
        )
        CarButton(
            icon = R.drawable.shuffle,
            label = stringResource(R.string.shuffle),
            size = size,
            tint = if (isShuffled) active else Color.White,
        ) {
            playerConnection.player.shuffleModeEnabled = !isShuffled
        }
        CarButton(R.drawable.mic, stringResource(R.string.voice_search), size, onClick = onVoice)
        CarButton(R.drawable.close, stringResource(R.string.car_mode_close), size, onClick = CarMode::close)
    }
}

@Composable
private fun CarButton(
    icon: Int,
    label: String,
    size: Dp,
    background: Color = Color.White.copy(alpha = 0.12f),
    tint: Color = Color.White,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(background)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), contentDescription = label, tint = tint, modifier = Modifier.size(size / 2))
    }
}
