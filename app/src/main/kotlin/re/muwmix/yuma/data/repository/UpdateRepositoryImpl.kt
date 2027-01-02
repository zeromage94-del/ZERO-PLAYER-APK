package re.muwmix.yuma.data.repository

import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.constants.UpdateChannel
import re.muwmix.yuma.domain.repository.UpdateRepository
import re.muwmix.yuma.models.AppUpdateInfo
import re.muwmix.yuma.utils.MarkdownCleaner
import re.muwmix.yuma.utils.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class UpdateRepositoryImpl @Inject constructor() : UpdateRepository {

    override fun checkForUpdates(channel: UpdateChannel): Flow<AppUpdateInfo?> = flow {
        if (!BuildConfig.UPDATER_AVAILABLE) {
            emit(null)
            return@flow
        }

        val result = when (channel) {
            UpdateChannel.DAILY_NIGHTLY -> Updater.getLatestCanaryReleaseInfo()
            else -> Updater.getLatestReleaseInfo()
        }

        result.onSuccess { release ->
            val versionName =
                if (channel == UpdateChannel.DAILY_NIGHTLY) {
                    Updater.getCanaryReleaseVersionName(release)
                } else {
                    Updater.getReleaseVersionName(release)
                }
            val currentVersion = BuildConfig.VERSION_NAME
            if (Updater.isUpdateAvailable(versionName, currentVersion)) {
                val downloadUrl = Updater.getDownloadUrlFor(
                    release = release,
                    isCanary = channel == UpdateChannel.DAILY_NIGHTLY,
                )

                val isCritical = release.body?.contains("[CRITICAL]", ignoreCase = true) == true

                emit(
                    AppUpdateInfo(
                        versionCode = 0,
                        versionName = versionName,
                        updateUrl = downloadUrl,
                        isCritical = isCritical,
                        changelog = MarkdownCleaner.clean(release.body),
                        imageUrl = release.imageUrl
                    )
                )
            } else {
                emit(null)
            }
        }.onFailure {
            emit(null)
        }
    }.flowOn(Dispatchers.IO)
}