/*
 * Zero Player (2026)
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.download

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.media3.common.C
import androidx.media3.exoplayer.scheduler.Requirements
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import re.muwmix.yuma.auth.YouTubeLoginRepository
import re.muwmix.yuma.db.MusicDatabase
import re.muwmix.yuma.innertube.YouTube
import re.muwmix.yuma.innertube.network.PlaybackAuthState
import re.muwmix.yuma.lrclib.LrcLib
import re.muwmix.yuma.playback.audio.pass.PassPcm
import re.muwmix.yuma.storage.BackupCategory
import re.muwmix.yuma.storage.detectBackupCategories
import re.muwmix.yuma.storage.hasSavedAccountData
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class Phase1And3EngineTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun flacLyricsSidecarAvoidsDuplicateLrcLibCallWhenAlreadyAttempted() = runBlocking {
        mockkObject(LrcLib)
        val db = mockk<MusicDatabase>(relaxed = true)
        val folder = AlbumFolder.FileFolder(context = mockk(relaxed = true), dir = tempFolder.root, writable = true)

        FlacLyricsSidecar.fetchAndSave(
            database = db,
            target = folder,
            songId = "song_no_lyrics",
            title = "Instrumental Track",
            artist = "Artist",
            durationSeconds = 210,
            baseName = "Instrumental Track",
            enabled = true,
            resolvedLyrics = null,
            alreadyAttempted = true,
        )

        coVerify(exactly = 0) { LrcLib.getLyrics(any(), any(), any()) }
        assertFalse(File(tempFolder.root, "Instrumental Track.lrc").exists())
    }

    @Test
    fun flacLyricsSidecarWritesResolvedLyricsDirectlyWithoutNetwork() {
        mockkObject(LrcLib)
        val folder = AlbumFolder.FileFolder(context = mockk(relaxed = true), dir = tempFolder.root, writable = true)
        val synced = "[00:01.00] First line of synced lyrics\n[00:05.00] Second line"

        val saved =
            FlacLyricsSidecar.saveResolvedSidecar(
                target = folder,
                baseName = "Track01",
                resolvedLyrics = synced,
                enabled = true,
            )

        assertTrue(saved)
        assertEquals(synced, File(tempFolder.root, "Track01.lrc").readText(Charsets.UTF_8))
        coVerify(exactly = 0) { LrcLib.getLyrics(any(), any(), any()) }
    }

    @Test
    fun bidirectionalFallbackGuardPreventsLoopBetweenQobuzAndYouTube() {
        DownloadFallbackGuard.clear("yt_loop_test")
        DownloadFallbackGuard.clearBadge("yt_loop_test")
        assertFalse(DownloadFallbackGuard.consumeFallbackFromQobuz("yt_loop_test"))
        DownloadFallbackGuard.markFallbackToYouTube("yt_loop_test", context = null, nowMs = 1_000L)
        assertTrue(DownloadFallbackGuard.hasFallbackBadge("yt_loop_test"))
        assertTrue(DownloadFallbackGuard.consumeFallbackFromQobuz("yt_loop_test", nowMs = 2_000L))
        // Consumir uma vez remove a marca temporária, evitando reentrância/loop.
        assertFalse(DownloadFallbackGuard.consumeFallbackFromQobuz("yt_loop_test", nowMs = 3_000L))
        DownloadFallbackGuard.clear("yt_loop_test")
        DownloadFallbackGuard.clearBadge("yt_loop_test")
    }

    @Test
    fun buildDownloadRequirementsMapsWifiAndChargingParity() {
        val defaultReq = buildDownloadRequirements(wifiOnly = false, chargingOnly = false)
        assertTrue(defaultReq.isNetworkRequired)
        assertFalse(defaultReq.isUnmeteredNetworkRequired)
        assertFalse(defaultReq.isChargingRequired)

        val wifiReq = buildDownloadRequirements(wifiOnly = true, chargingOnly = false)
        assertTrue(wifiReq.isUnmeteredNetworkRequired)
        assertFalse(wifiReq.isChargingRequired)

        val bothReq = buildDownloadRequirements(wifiOnly = true, chargingOnly = true)
        assertTrue(bothReq.isUnmeteredNetworkRequired)
        assertTrue(bothReq.isChargingRequired)
        assertEquals(
            Requirements.NETWORK or Requirements.NETWORK_UNMETERED or Requirements.DEVICE_CHARGING,
            bothReq.requirements,
        )
    }

    @Test
    fun passPcmGainOneIsBitCleanAndFractionalGainAttenuatesForUsbSleepFade() {
        val sampleIn: Short = 20_000
        fun runConvert(gain: Float, muted: Boolean = false): Pair<Short, Boolean> {
            val input = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN).putShort(sampleIn).apply { flip() }
            val output = ByteBuffer.allocate(2).order(ByteOrder.LITTLE_ENDIAN)
            val exact =
                PassPcm.convert(
                    input = input,
                    encoding = C.ENCODING_PCM_16BIT,
                    channels = 1,
                    sourceBits = 16,
                    outBits = 16,
                    output = output,
                    muted = muted,
                    outChannels = 1,
                    gain = gain,
                )
            output.flip()
            return output.short to exact
        }

        // Pure Audio 1.0f: bit-clean sem nenhuma alteração nem perda de exact.
        val (fullSample, fullExact) = runConvert(gain = 1f)
        assertEquals(sampleIn, fullSample)
        assertTrue(fullExact)

        // Fade gradual (0.5f): amostra atenuada para ~50%.
        val (halfSample, halfExact) = runConvert(gain = 0.5f)
        assertEquals(10_000.toShort(), halfSample)
        assertFalse(halfExact)

        // Fim do fade (0f): silêncio completo.
        val (zeroSample, _) = runConvert(gain = 0f)
        assertEquals(0.toShort(), zeroSample)
    }

    @Test
    fun backupO1OnlyOffersAccountCategoryWhenAccountPreferencesHaveData() {
        val settingsOnly: Map<Preferences.Key<*>, Any> =
            mapOf(
                Pair(booleanPreferencesKey("pureBlack"), true),
                Pair(stringPreferencesKey("innerTubeCookie"), "   "),
            )
        assertFalse(hasSavedAccountData(settingsOnly))
        assertEquals(
            setOf(BackupCategory.LIBRARY, BackupCategory.SETTINGS),
            detectBackupCategories(
                entryNames = setOf("song.db", "settings.xml"),
                settingsEntries = settingsOnly,
                dbPrefix = "song.db",
            ),
        )

        val withAccount: Map<Preferences.Key<*>, Any> =
            mapOf(
                Pair(booleanPreferencesKey("pureBlack"), true),
                Pair(stringPreferencesKey("innerTubeCookie"), "SAPISID=abc123"),
            )
        assertTrue(hasSavedAccountData(withAccount))
        assertEquals(
            setOf(BackupCategory.LIBRARY, BackupCategory.SETTINGS, BackupCategory.ACCOUNT),
            detectBackupCategories(
                entryNames = setOf("song.db", "settings.xml"),
                settingsEntries = withAccount,
                dbPrefix = "song.db",
            ),
        )
    }

    @Test
    fun youtubeLoginRepositoryRollsBackInMemoryAuthStateOnPartialFailure() = runBlocking {
        val previous =
            PlaybackAuthState(
                cookie = "SAPISID=previous_valid_cookie",
                visitorData = "prev_visitor",
                dataSyncId = "prev_sync_id",
            ).normalized()
        YouTube.authState = previous
        mockkObject(YouTube)
        coEvery { YouTube.accountDataSyncId() } returns Result.success("new_sync_id")
        coEvery { YouTube.accountInfo() } returns Result.failure(IllegalStateException("Network failed mid-login"))

        val repo = YouTubeLoginRepository(mockk<Context>(relaxed = true))
        val result =
            repo.completeLogin(
                cookie = "SAPISID=new_candidate_cookie",
                visitorData = "new_visitor",
                dataSyncId = "new_sync_id",
            )

        assertTrue(result.isFailure)
        assertEquals(previous, YouTube.currentPlaybackAuthState())
    }
}
