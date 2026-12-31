/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.R
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

object AppUpdateInstaller {
    data class Progress(
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) {
        val fraction: Float?
            get() =
                totalBytes
                    .takeIf { it > 0L }
                    ?.let { downloadedBytes.toFloat() / it.toFloat() }
                    ?.coerceIn(0f, 1f)
    }

    internal val client by lazy {
        re.muwmix.yuma.innertube.network.SharedHttpClient.newBuilder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .build()
    }

    suspend fun downloadAndInstall(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): Result<Unit> {
        if (BuildConfig.DISTRIBUTION != "gms" && BuildConfig.DISTRIBUTION != "foss") {
            return Result.failure(IllegalStateException("In-app updates are only available for GMS/FOSS builds"))
        }

        return try {
            val apkFile =
                withContext(Dispatchers.IO) {
                    downloadApk(context.applicationContext, url, onProgress)
                }
            if (!canRequestPackageInstalls(context)) {
                withContext(Dispatchers.Main) {
                    openInstallPermissionSettings(context)
                }
                throw SecurityException(context.getString(R.string.update_allow_install))
            }
            withContext(Dispatchers.IO) {
                installApk(context.applicationContext, apkFile)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private suspend fun downloadApk(
        context: Context,
        url: String,
        onProgress: (Progress) -> Unit,
    ): File {
        if (url.isBlank()) {
            throw IOException("Update download URL is empty")
        }
        if (!AppSecurityPolicies.isTrustedGitHubUpdateUrl(url, Updater.GITHUB_REPO)) {
            throw SecurityException("Untrusted update download URL")
        }

        val updateDir = File(context.cacheDir, UpdateDirectoryName)
        updateDir.mkdirs()
        updateDir.listFiles()?.forEach { file -> file.deleteRecursively() }

        val downloadedFile = File(updateDir, DownloadFileName)

        val request =
            Request.Builder()
                .url(url)
                .build()

        val call = client.newCall(request)
        val cancelHandle =
            currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
                if (cause is CancellationException) {
                    call.cancel()
                }
            }
        try {
            currentCoroutineContext().ensureActive()
            call.execute().use { response ->
                val finalUrl = response.request.url.toString()
                if (!AppSecurityPolicies.isTrustedGitHubUpdateUrl(finalUrl, Updater.GITHUB_REPO)) {
                    throw SecurityException("Update redirected to untrusted host")
                }
                val responseCode = response.code
                if (responseCode !in 200..299) {
                    throw IOException("Update download failed: HTTP $responseCode")
                }

                val body = response.body ?: throw IOException("Update download failed: empty body")
                val totalBytes = body.contentLength()
                if (totalBytes > MAX_APK_BYTES) {
                    throw IOException("Update file exceeds maximum allowed size")
                }
                downloadedFile.outputStream().use { output ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        var downloadedBytes = 0L
                        var lastUpdateMs = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            downloadedBytes += read.toLong()
                            if (downloadedBytes > MAX_APK_BYTES) {
                                throw IOException("Update file exceeds maximum allowed size")
                            }
                            output.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastUpdateMs >= PROGRESS_UPDATE_INTERVAL_MS) {
                                emitProgress(downloadedBytes, totalBytes, onProgress)
                                lastUpdateMs = now
                            }
                        }
                        emitProgress(downloadedBytes, totalBytes, onProgress)
                    }
                }
            }
        } catch (e: IOException) {
            if (call.isCanceled() && !currentCoroutineContext().isActive) {
                downloadedFile.delete()
                throw CancellationException("Update download cancelled", e)
            }
            throw e
        } finally {
            cancelHandle?.dispose()
        }

        val apkFile =
            if (url.lowercase(Locale.US).substringBefore('?').endsWith(".apk")) {
                downloadedFile.renameAsApk()
            } else {
                extractApkForCurrentDistribution(downloadedFile, File(updateDir, ApkFileName))
                    ?: if (downloadedFile.containsApkManifest()) {
                        downloadedFile.renameAsApk()
                    } else {
                        throw IOException("No matching ${BuildConfig.DISTRIBUTION} APK found in update artifact")
                    }
            }
        try {
            verifyDownloadedApk(context, apkFile)
        } catch (e: Throwable) {
            apkFile.delete()
            throw e
        }
        return apkFile
    }

    private suspend fun emitProgress(
        downloadedBytes: Long,
        totalBytes: Long,
        onProgress: (Progress) -> Unit,
    ) {
        withContext(Dispatchers.Main.immediate) {
            onProgress(Progress(downloadedBytes, totalBytes))
        }
    }

    private fun extractApkForCurrentDistribution(
        sourceFile: File,
        targetFile: File,
    ): File? =
        runCatching {
            val isFoss = BuildConfig.DISTRIBUTION == "foss"
            val distPrefix = if (isFoss) "foss" else "gms"
            ZipFile(sourceFile).use { zip ->
                val entries =
                    zip.entries().asSequence().filter { entry ->
                        val fileName = entry.name.substringAfterLast('/')
                        !entry.isDirectory &&
                            entry.name.endsWith(".apk", ignoreCase = true) &&
                            !fileName.contains("izzy-", ignoreCase = true) &&
                            if (isFoss) {
                                !fileName.contains("gms-", ignoreCase = true)
                            } else {
                                !fileName.contains("foss-", ignoreCase = true)
                            }
                    }
                val preferredArtifactNames =
                    listOf(
                        "app-$distPrefix-${BuildConfig.DEVICE}-${BuildConfig.ARCHITECTURE}-",
                        "app-${BuildConfig.DEVICE}-${BuildConfig.ARCHITECTURE}-",
                    )
                val selectedEntry =
                    entries
                        .sortedBy { entry ->
                            val fileName = entry.name.substringAfterLast('/')
                            val preferredIndex =
                                preferredArtifactNames.indexOfFirst { preferredArtifactName ->
                                    fileName.contains(preferredArtifactName, ignoreCase = true)
                                }
                            if (preferredIndex >= 0) preferredIndex else preferredArtifactNames.size
                        }.firstOrNull()
                        ?: return@runCatching null

                zip.getInputStream(selectedEntry).use { input ->
                    targetFile.outputStream().use { output ->
                        val buffer = ByteArray(STREAM_BUFFER_SIZE)
                        var copied = 0L
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            copied += read.toLong()
                            if (copied > MAX_APK_BYTES) {
                                throw IOException("Extracted update APK exceeds maximum allowed size")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                targetFile
            }
        }.getOrNull()

    private fun File.containsApkManifest(): Boolean =
        runCatching {
            ZipFile(this).use { zip -> zip.getEntry("AndroidManifest.xml") != null }
        }.getOrDefault(false)

    private fun File.renameAsApk(): File {
        val apkFile = File(parentFile, ApkFileName)
        if (this == apkFile) return this
        if (!renameTo(apkFile)) {
            copyTo(apkFile, overwrite = true)
            delete()
        }
        return apkFile
    }

    fun canRequestPackageInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val intent =
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                        .setData(Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }
        }
    }

    /**
     * Instala pelo PackageInstaller do próprio Android, sem abrir navegador nem outro app: o sistema só
     * mostra a confirmação "Atualizar este app?". O resultado chega em [AppUpdateInstallReceiver].
     */
    private fun installApk(
        context: Context,
        apkFile: File,
    ) {
        val installer = context.packageManager.packageInstaller
        val params =
            PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(context.packageName)
                setSize(apkFile.length())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    setPackageSource(PackageInstaller.PACKAGE_SOURCE_DOWNLOADED_FILE)
                }
            }
        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                session.openWrite(ApkFileName, 0, apkFile.length()).use { output ->
                    apkFile.inputStream().use { input -> input.copyTo(output, STREAM_BUFFER_SIZE) }
                    session.fsync(output)
                }
                val status =
                    Intent(context, AppUpdateInstallReceiver::class.java)
                        .setAction(AppUpdateInstallReceiver.ACTION_INSTALL_STATUS)
                        .setPackage(context.packageName)
                // MUTABLE: o sistema preenche o status e a tela de confirmação nesta intent (explícita).
                val flags =
                    PendingIntent.FLAG_UPDATE_CURRENT or
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, sessionId, status, flags).intentSender)
            }
        } catch (e: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw e
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
    ) {
        val pm = context.packageManager
        val flags =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
        val archiveInfo =
            pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                ?: throw SecurityException("Downloaded file is not a valid Android APK")
        if (archiveInfo.packageName != context.packageName) {
            throw SecurityException("Update APK package name mismatch")
        }
        val installedInfo = pm.getPackageInfo(context.packageName, flags)
        val installedDigests = extractSignerSha256Digests(installedInfo)
        val archiveDigests = extractSignerSha256Digests(archiveInfo)
        if (installedDigests.isEmpty() || archiveDigests.isEmpty() || installedDigests.intersect(archiveDigests).isEmpty()) {
            throw SecurityException("Update APK signature does not match installed application")
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSignerSha256Digests(info: android.content.pm.PackageInfo): Set<String> {
        val signatures =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.signingInfo?.apkContentsSigners?.toList().orEmpty()
            } else {
                info.signatures?.toList().orEmpty()
            }
        val digest = MessageDigest.getInstance("SHA-256")
        return signatures
            .map { sig ->
                digest.reset()
                digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.toSet()
    }

    private const val UpdateDirectoryName = "app_update"
    private const val DownloadFileName = "archive-tune-update.download"
    private const val ApkFileName = "archive-tune-update.apk"
    private const val STREAM_BUFFER_SIZE = 256 * 1024
    private const val MAX_APK_BYTES = 250L * 1024 * 1024
    private const val PROGRESS_UPDATE_INTERVAL_MS = 200L
}
