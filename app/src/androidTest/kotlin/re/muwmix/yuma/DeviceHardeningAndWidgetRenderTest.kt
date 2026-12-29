package re.muwmix.yuma

import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.security.NetworkSecurityPolicy
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.glance.appwidget.ExperimentalGlanceRemoteViewsApi
import androidx.glance.appwidget.GlanceRemoteViews
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import re.muwmix.yuma.lossless.MonochromeWebCheckActivity
import re.muwmix.yuma.ui.component.quality.QualityTier
import re.muwmix.yuma.utils.Updater
import re.muwmix.yuma.widget.AlbumArtWidgetContent
import re.muwmix.yuma.widget.ListeningInsightsContent
import re.muwmix.yuma.widget.MusicWidgetContent
import re.muwmix.yuma.widget.MusicWidgetKeys
import re.muwmix.yuma.widget.NowPlayingCardContent
import re.muwmix.yuma.widget.PlaybackCapsuleContent
import re.muwmix.yuma.widget.PlaybackCommandContent
import re.muwmix.yuma.widget.PlaybackDeckContent
import re.muwmix.yuma.widget.PlaybackSpotlightContent
import java.io.File

class DeviceHardeningAndWidgetRenderTest {
    private val context: android.content.Context
        get() = ApplicationProvider.getApplicationContext()

    @Test
    fun playProtectHardeningIsActiveOnDevice() {
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS)
        val permissions = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            "REQUEST_INSTALL_PACKAGES must be declared for in-app updates",
            permissions.contains("android.permission.REQUEST_INSTALL_PACKAGES"),
        )
        val receiverNames = pkgInfo.receivers?.map { it.name }.orEmpty()
        assertTrue(
            "AppUpdateInstallReceiver must be registered for PackageInstaller updates",
            receiverNames.any { it.endsWith("AppUpdateInstallReceiver") },
        )

        val policy = NetworkSecurityPolicy.getInstance()
        assertFalse("Global cleartext must be disabled", policy.isCleartextTrafficPermitted)
        assertFalse("youtube.com must block cleartext", policy.isCleartextTrafficPermitted("youtube.com"))
        assertFalse("github.com must block cleartext", policy.isCleartextTrafficPermitted("github.com"))
        assertFalse("qobuz.com must block cleartext", policy.isCleartextTrafficPermitted("qobuz.com"))
        assertTrue("localhost loopback must allow cleartext", policy.isCleartextTrafficPermitted("localhost"))
        assertTrue("127.0.0.1 loopback must allow cleartext", policy.isCleartextTrafficPermitted("127.0.0.1"))

        val webCheckInfo = pm.getActivityInfo(ComponentName(context, MonochromeWebCheckActivity::class.java), 0)
        assertEquals(
            "MonochromeWebCheckActivity must use Theme.ArchiveTune",
            R.style.Theme_ArchiveTune,
            webCheckInfo.theme,
        )
        assertEquals(
            "MonochromeWebCheckActivity must not excludeFromRecents",
            0,
            webCheckInfo.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS,
        )

        val downloadUrl = Updater.getLatestDownloadUrl()
        assertTrue(
            "Update URL must point to official GitHub Releases HTTPS: $downloadUrl",
            downloadUrl.startsWith("https://github.com/zeromage94-del/ZERO-PLAYER-APK/releases/"),
        )
        val viewIntent = Intent(Intent.ACTION_VIEW, downloadUrl.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        assertEquals("https", viewIntent.data?.scheme)
    }

    @OptIn(ExperimentalGlanceRemoteViewsApi::class)
    @Test
    fun allEightZeroWidgetsComposeInflateAndRenderCleanly() {
        runBlocking {
            val coverFile = createTestCoverFile()
            val outDir = File(context.externalCacheDir ?: context.cacheDir, "widget_previews").apply { mkdirs() }

            val hiResPlaying =
                mutablePreferencesOf(
                    MusicWidgetKeys.TRACK_TITLE to "Get Lucky (feat. Pharrell Williams)",
                    MusicWidgetKeys.TRACK_ARTIST to "Daft Punk",
                    MusicWidgetKeys.IS_PLAYING to true,
                    MusicWidgetKeys.IS_AVAILABLE to true,
                    MusicWidgetKeys.ART_PATH to coverFile.absolutePath,
                    MusicWidgetKeys.DOMINANT_COLOR to Color.rgb(168, 74, 38),
                    MusicWidgetKeys.PLAYBACK_POSITION to 0.58f,
                    MusicWidgetKeys.QUALITY_LABEL to "FLAC 24-bit",
                    MusicWidgetKeys.QUALITY_TIER to QualityTier.HIGH_RES.name,
                    MusicWidgetKeys.LISTENING_TIME to "14 h 32 min",
                    MusicWidgetKeys.TOTAL_PLAYS to "284 reproduções",
                    MusicWidgetKeys.TOP_SONG_SUMMARY to "Mais ouvida ultimamente: Instant Crush",
                    MusicWidgetKeys.RECENT_SONGS to "Get Lucky\nSafe and Sound\nInstant Crush",
                    MusicWidgetKeys.GENRES to "Electronic\nIndie Pop\nFunk",
                    MusicWidgetKeys.RECOMMENDATIONS to "Lose Yourself to Dance\nSomething About Us\nDigital Love",
                )

            val pausedLossless =
                mutablePreferencesOf(
                    MusicWidgetKeys.TRACK_TITLE to "Safe and Sound",
                    MusicWidgetKeys.TRACK_ARTIST to "Capital Cities",
                    MusicWidgetKeys.IS_PLAYING to false,
                    MusicWidgetKeys.IS_AVAILABLE to true,
                    MusicWidgetKeys.ART_PATH to coverFile.absolutePath,
                    MusicWidgetKeys.DOMINANT_COLOR to Color.rgb(34, 88, 140),
                    MusicWidgetKeys.PLAYBACK_POSITION to 0.35f,
                    MusicWidgetKeys.QUALITY_LABEL to "FLAC 16-bit",
                    MusicWidgetKeys.QUALITY_TIER to QualityTier.LOSSLESS.name,
                )

            val emptyIdle =
                mutablePreferencesOf(
                    MusicWidgetKeys.IS_AVAILABLE to false,
                    MusicWidgetKeys.IS_PLAYING to false,
                )

            val cases =
                listOf(
                    Triple("01_music_bar", DpSize(340.dp, 84.dp), hiResPlaying to @Composable { MusicWidgetContent(context) }),
                    Triple("02_music_panel", DpSize(340.dp, 180.dp), hiResPlaying to @Composable { MusicWidgetContent(context) }),
                    Triple("03_now_playing_card", DpSize(340.dp, 176.dp), hiResPlaying to @Composable { NowPlayingCardContent(context) }),
                    Triple("04_playback_command_playing", DpSize(268.dp, 222.dp), hiResPlaying to @Composable { PlaybackCommandContent(context) }),
                    Triple("05_playback_command_paused", DpSize(300.dp, 196.dp), pausedLossless to @Composable { PlaybackCommandContent(context) }),
                    Triple("06_playback_deck", DpSize(300.dp, 310.dp), hiResPlaying to @Composable { PlaybackDeckContent(context) }),
                    Triple("07_playback_capsule", DpSize(340.dp, 88.dp), hiResPlaying to @Composable { PlaybackCapsuleContent(context) }),
                    Triple("08_album_art", DpSize(210.dp, 210.dp), hiResPlaying to @Composable { AlbumArtWidgetContent(context) }),
                    Triple("09_playback_spotlight", DpSize(210.dp, 210.dp), hiResPlaying to @Composable { PlaybackSpotlightContent(context) }),
                    Triple("10_listening_insights", DpSize(340.dp, 290.dp), hiResPlaying to @Composable { ListeningInsightsContent(context) }),
                    Triple("11_empty_idle", DpSize(300.dp, 176.dp), emptyIdle to @Composable { PlaybackCommandContent(context) }),
                )

            val glanceRemoteViews = GlanceRemoteViews()
            val density = context.resources.displayMetrics.density

            for ((name, dpSize, spec) in cases) {
                val (prefs, content) = spec
                val result =
                    glanceRemoteViews.compose(
                        context = context,
                        size = dpSize,
                        state = prefs,
                        content = content,
                    )
                val bitmap =
                    withContext(Dispatchers.Main) {
                        val parent = FrameLayout(context)
                        val view = result.remoteViews.apply(context, parent)
                        val widthPx = (dpSize.width.value * density).toInt().coerceAtLeast(1)
                        val heightPx = (dpSize.height.value * density).toInt().coerceAtLeast(1)
                        view.measure(
                            View.MeasureSpec.makeMeasureSpec(widthPx, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(heightPx, View.MeasureSpec.EXACTLY),
                        )
                        view.layout(0, 0, widthPx, heightPx)
                        assertTrue("$name rendered width must be > 0", view.width > 0)
                        assertTrue("$name rendered height must be > 0", view.height > 0)
                        val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(bmp)
                        canvas.drawColor(Color.rgb(18, 18, 20))
                        view.draw(canvas)
                        bmp
                    }
                val file = File(outDir, "$name.png")
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 95, it) }
                assertTrue("$name PNG must exist and be non-empty", file.length() > 1024L)
                bitmap.recycle()
                file.delete()
            }
            coverFile.delete()
        }
    }

    private fun createTestCoverFile(): File {
        val file = File(context.cacheDir, "test_widget_cover.jpg")
        val bmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader =
                    LinearGradient(
                        0f,
                        0f,
                        512f,
                        512f,
                        intArrayOf(Color.rgb(218, 126, 48), Color.rgb(142, 44, 34), Color.rgb(32, 18, 28)),
                        null,
                        Shader.TileMode.CLAMP,
                    )
            }
        canvas.drawRect(0f, 0f, 512f, 512f, paint)
        val accentPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(238, 217, 163)
                style = Paint.Style.STROKE
                strokeWidth = 14f
            }
        canvas.drawCircle(256f, 256f, 140f, accentPaint)
        canvas.drawCircle(256f, 256f, 38f, accentPaint)
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()
        return file
    }
}
