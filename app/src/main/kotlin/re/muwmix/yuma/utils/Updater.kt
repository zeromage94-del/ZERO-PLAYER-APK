/*
 * YumaPlayer (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package re.muwmix.yuma.utils

import android.os.Build
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.head
import io.ktor.client.request.headers
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import re.muwmix.yuma.App
import re.muwmix.yuma.BuildConfig
import re.muwmix.yuma.constants.GitHubReleasesEtagKey
import re.muwmix.yuma.constants.GitHubReleasesLastCheckedAtKey
import re.muwmix.yuma.innertube.network.SharedHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class GitCommit(
    val sha: String,
    val message: String,
    val author: String,
    val date: String,
    val url: String,
    val authorAvatarUrl: String? = null,
)

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String?,
    val publishedAt: String,
    val htmlUrl: String,
    val prerelease: Boolean = false,
    val imageUrl: String? = null,
    val downloadUrl: String? = null,
)

private data class ReleasesNetworkResult(
    val status: HttpStatusCode,
    val body: String?,
    val etag: String?,
)

/** A lista de versões e se ela vale como resposta ([isCurrent]) ou é só a guardada, porque o GitHub não respondeu. */
private data class ReleasesLookup(
    val releases: List<ReleaseInfo>,
    val isCurrent: Boolean,
)

object Updater {
    // Criado no primeiro uso (rede, fora da thread principal), reutilizando o pool compartilhado com timeouts explícitos.
    private val client by lazy {
        HttpClient(OkHttp) {
            engine {
                preconfigured =
                    SharedHttpClient
                        .newBuilder()
                        .connectTimeout(15, TimeUnit.SECONDS)
                        .readTimeout(20, TimeUnit.SECONDS)
                        .callTimeout(30, TimeUnit.SECONDS)
                        .build()
            }
        }
    }

    // O endereço da última versão vem no redirecionamento; segui-lo baixaria a página inteira.
    private val siteClient by lazy { client.config { followRedirects = false } }
    private const val ReleaseCacheCheckIntervalMs: Long = 6 * 60 * 60 * 1000L
    internal const val GITHUB_REPO = "zeromage94-del/ZERO-PLAYER-APK"
    internal const val StableReleaseBaseUrl = "https://github.com/$GITHUB_REPO/releases"
    private const val CanaryReleaseBaseUrl = "https://github.com/$GITHUB_REPO/releases"
    private val GitHubCanaryReleasesEtagKey = stringPreferencesKey("github_canary_releases_etag")
    private val GitHubCanaryReleasesLastCheckedAtKey = longPreferencesKey("github_canary_releases_last_checked_at")
    private val releasesCache by lazy { ReleasesCache(App.instance) }

    @Volatile
    var lastCheckTime = -1L
        private set

    @Volatile
    private var latestReleaseTag: String? = null

    @Volatile
    private var latestReleaseDownloadUrl: String? = null

    @Volatile
    private var latestCanaryReleaseTag: String? = null

    @Volatile
    private var latestCanaryReleaseDownloadUrl: String? = null

    // Sem versão Canary publicada, o canal oferece a estável, que tem outro nome de arquivo.
    @Volatile
    private var latestCanaryReleaseIsPreview = false

    private const val UNIVERSAL_ARCHITECTURE = "universal"

    private val isUpdaterDistribution: Boolean
        get() =
            BuildConfig.UPDATER_AVAILABLE &&
                when (BuildConfig.DISTRIBUTION) {
                    "gms", "foss" -> true
                    else -> false
                }

    private val canDownloadUpdatesDirectly: Boolean
        get() = BuildConfig.DISTRIBUTION == "gms" || BuildConfig.DISTRIBUTION == "foss"

    private val artifactPrefix: String
        get() =
            when (BuildConfig.DISTRIBUTION) {
                "gms" -> "gms-"
                "foss" -> "foss-"
                else -> ""
            }

    private fun releaseArtifactName(isCanary: Boolean = false): String {
        val suffix = if (isCanary) "canary.apk" else "release.apk"
        return "app-$artifactPrefix${BuildConfig.DEVICE}-${BuildConfig.ARCHITECTURE}-$suffix"
    }

    private data class SemVer(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val preRelease: List<PreReleaseIdentifier>,
        val canaryDate: Long? = null,
    ) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (canaryDate != null && other.canaryDate != null) {
                return canaryDate.compareTo(other.canaryDate)
            }
            if (canaryDate != null) return -1
            if (other.canaryDate != null) return 1

            val majorCompare = major.compareTo(other.major)
            if (majorCompare != 0) return majorCompare
            val minorCompare = minor.compareTo(other.minor)
            if (minorCompare != 0) return minorCompare
            val patchCompare = patch.compareTo(other.patch)
            if (patchCompare != 0) return patchCompare

            val thisIsStable = preRelease.isEmpty()
            val otherIsStable = other.preRelease.isEmpty()
            if (thisIsStable && !otherIsStable) return 1
            if (!thisIsStable && otherIsStable) return -1

            val maxIndex = minOf(preRelease.size, other.preRelease.size)
            for (i in 0 until maxIndex) {
                val c = preRelease[i].compareTo(other.preRelease[i])
                if (c != 0) return c
            }
            return preRelease.size.compareTo(other.preRelease.size)
        }

        fun normalizedName(): String =
            if (canaryDate != null) {
                "canary.$canaryDate"
            } else if (preRelease.isEmpty()) {
                "$major.$minor.$patch"
            } else {
                "$major.$minor.$patch-" + preRelease.joinToString(".") { it.raw }
            }
    }

    private sealed interface PreReleaseIdentifier : Comparable<PreReleaseIdentifier> {
        val raw: String
    }

    private data class NumericIdentifier(
        override val raw: String,
        val value: Long,
    ) : PreReleaseIdentifier {
        override fun compareTo(other: PreReleaseIdentifier): Int =
            when (other) {
                is NumericIdentifier -> value.compareTo(other.value)
                is AlphaIdentifier -> -1
            }
    }

    private data class AlphaIdentifier(
        override val raw: String,
    ) : PreReleaseIdentifier {
        override fun compareTo(other: PreReleaseIdentifier): Int =
            when (other) {
                is NumericIdentifier -> 1
                is AlphaIdentifier -> raw.compareTo(other.raw)
            }
    }

    private val canaryRegex =
        Regex("""(?i)\bv?canary[-.\s]?(\d{4})[-.]?(\d{2})[-.]?(\d{2})\b""")
    private val semVerRegex =
        Regex("""(?i)\bv?(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+[0-9A-Za-z.-]+)?\b""")

    private fun parseSemVerOrNull(text: String): SemVer? {
        val canaryMatch = canaryRegex.find(text)
        if (canaryMatch != null) {
            val date =
                "${canaryMatch.groupValues[1]}${canaryMatch.groupValues[2]}${canaryMatch.groupValues[3]}".toLongOrNull()
            if (date != null) {
                return SemVer(
                    major = 0,
                    minor = 0,
                    patch = 0,
                    preRelease =
                        listOf(
                            AlphaIdentifier("canary"),
                            NumericIdentifier(raw = date.toString(), value = date),
                        ),
                    canaryDate = date,
                )
            }
        }
        val match = semVerRegex.find(text) ?: return null
        val major = match.groupValues.getOrNull(1)?.toIntOrNull() ?: return null
        val minor = match.groupValues.getOrNull(2)?.toIntOrNull() ?: return null
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: return null
        val preReleaseText = match.groupValues.getOrNull(4)?.takeIf { it.isNotBlank() }
        val preRelease =
            preReleaseText
                ?.split('.')
                ?.filter { it.isNotBlank() }
                ?.map { identifier ->
                    val numeric = if (identifier.all { it.isDigit() }) identifier.toLongOrNull() else null
                    if (numeric != null) {
                        NumericIdentifier(raw = identifier, value = numeric)
                    } else {
                        AlphaIdentifier(raw = identifier)
                    }
                }
                ?: emptyList()
        return SemVer(
            major = major,
            minor = minor,
            patch = patch,
            preRelease = preRelease,
        )
    }

    private fun parseReleaseSemVerOrNull(release: ReleaseInfo): SemVer? =
        parseSemVerOrNull(release.tagName) ?: parseSemVerOrNull(release.name)

    internal fun isSameVersion(
        a: String,
        b: String,
    ): Boolean {
        val aSemVer = parseSemVerOrNull(a)
        val bSemVer = parseSemVerOrNull(b)
        return if (aSemVer != null && bSemVer != null) {
            if (aSemVer.canaryDate != null || bSemVer.canaryDate != null) {
                aSemVer.canaryDate != null && aSemVer.canaryDate == bSemVer.canaryDate
            } else {
                aSemVer.major == bSemVer.major &&
                    aSemVer.minor == bSemVer.minor &&
                    aSemVer.patch == bSemVer.patch &&
                    aSemVer.preRelease == bSemVer.preRelease
            }
        } else {
            a.trim() == b.trim()
        }
    }

    internal fun isUpdateAvailable(
        latestVersion: String,
        currentVersion: String,
    ): Boolean {
        val latestSemVer = parseSemVerOrNull(latestVersion)
        val currentSemVer = parseSemVerOrNull(currentVersion)
        return if (latestSemVer != null && currentSemVer != null) {
            if (latestSemVer.canaryDate != null && currentSemVer.canaryDate != null) {
                latestSemVer.canaryDate > currentSemVer.canaryDate
            } else if (latestSemVer.canaryDate != null || currentSemVer.canaryDate != null) {
                !isSameVersion(latestVersion, currentVersion)
            } else {
                latestSemVer > currentSemVer
            }
        } else {
            !isSameVersion(latestVersion, currentVersion)
        }
    }

    internal fun findLatestRelease(releases: List<ReleaseInfo>): ReleaseInfo? {
        if (releases.isEmpty()) return null
        val stableReleases = releases.filter { !it.prerelease }
        val target = stableReleases.ifEmpty { return null }
        val parsed =
            target.mapNotNull { release ->
                parseReleaseSemVerOrNull(release)?.let { version -> version to release }
            }

        if (parsed.isEmpty()) return target.firstOrNull()

        val stable = parsed.filter { it.first.preRelease.isEmpty() }
        val candidates = stable.ifEmpty { parsed }
        return candidates.maxWithOrNull(compareBy({ it.first }, { it.second.publishedAt }))?.second
    }

    internal fun findLatestCanaryRelease(releases: List<ReleaseInfo>): ReleaseInfo? {
        if (releases.isEmpty()) return null
        val parsed =
            releases.mapNotNull { release ->
                parseReleaseSemVerOrNull(release)?.let { version -> version to release }
            }
        if (parsed.isEmpty()) return releases.firstOrNull { it.prerelease } ?: releases.firstOrNull()
        val canary = parsed.filter { it.second.prerelease || it.first.canaryDate != null }
        val candidates = canary.ifEmpty { parsed }
        return candidates.maxWithOrNull(compareBy({ it.first }, { it.second.publishedAt }))?.second
    }

    internal fun preferredReleaseVersionNameOrNull(release: ReleaseInfo): String? =
        parseReleaseSemVerOrNull(release)?.normalizedName()

    private val markdownImageRegex = Regex("""!\[.*?]\((https?://[^)]+)\)""")
    private val directImageUrlRegex = Regex("""https?://\S+\.(gif|png|jpg|jpeg|webp)(\?\S*)?""", RegexOption.IGNORE_CASE)

    internal fun parseImageUrlOrNull(body: String?): String? {
        if (body.isNullOrBlank()) return null
        markdownImageRegex.find(body)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        directImageUrlRegex.find(body)?.value?.takeIf { it.isNotBlank() }?.let { return it.trim() }
        return null
    }

    /**
     * Arquiteturas do APK a baixar, da preferida para a reserva. O universal leva as bibliotecas de quatro
     * arquiteturas: quem o instalou passa a receber só a do próprio aparelho, quando ela estiver publicada.
     */
    internal fun updateArchitectures(
        installed: String,
        supportedAbis: List<String>,
    ): List<String> {
        val device =
            when (supportedAbis.firstOrNull()) {
                "arm64-v8a" -> "arm64"
                "armeabi-v7a" -> "armeabi"
                "x86" -> "x86"
                "x86_64" -> "x86_64"
                else -> null
            }
        val preferred = if (installed == UNIVERSAL_ARCHITECTURE) device else installed
        return listOfNotNull(preferred, UNIVERSAL_ARCHITECTURE).distinct()
    }

    internal fun findMatchingAssetDownloadUrl(
        assets: JSONArray?,
        isCanary: Boolean = false,
        architectures: List<String> = updateArchitectures(BuildConfig.ARCHITECTURE, Build.SUPPORTED_ABIS.orEmpty().toList()),
    ): String? {
        if (assets == null || assets.length() == 0) return null
        val targetType = if (isCanary) "canary" else "release"
        val assetList = (0 until assets.length()).mapNotNull(assets::optJSONObject)

        val preferred = architectures.firstNotNullOfOrNull { architecture ->
            val prefix = "app-$artifactPrefix${BuildConfig.DEVICE}-$architecture-"
            assetList.firstOrNull { asset ->
                val name = asset.optString("name", "")
                name.startsWith(prefix) &&
                    name.contains(targetType, ignoreCase = true) &&
                    name.endsWith(".apk", ignoreCase = true)
            }
        }

        return preferred?.optString("browser_download_url")?.takeIf { it.isNotBlank() }
    }

    private fun parseReleasesJson(
        json: String,
        isCanary: Boolean = false,
    ): List<ReleaseInfo> {
        val jsonArray = JSONArray(json)
        val releases = ArrayList<ReleaseInfo>(jsonArray.length())
        for (i in 0 until jsonArray.length()) {
            val item = jsonArray.getJSONObject(i)
            val assets = item.optJSONArray("assets")
            val assetDownloadUrl = findMatchingAssetDownloadUrl(assets, isCanary = isCanary)
            val body = if (item.has("body") && !item.isNull("body")) item.optString("body") else null
            val downloadUrl =
                if (item.isNull("download_url")) {
                    null
                } else {
                    item.optString("download_url").takeIf { it.isNotBlank() }
                } ?: assetDownloadUrl
            val imageUrl =
                if (item.has("image_url") && !item.isNull("image_url")) {
                    item.optString("image_url").takeIf { it.isNotBlank() }
                } else {
                    parseImageUrlOrNull(body)
                }
            releases.add(
                ReleaseInfo(
                    tagName = item.optString("tag_name", ""),
                    name = item.optString("name", ""),
                    body = body,
                    publishedAt = item.optString("published_at", ""),
                    htmlUrl = item.optString("html_url", ""),
                    prerelease = item.optBoolean("prerelease", false),
                    imageUrl = imageUrl,
                    downloadUrl = downloadUrl,
                ),
            )
        }
        return releases
    }

    private fun encodeReleasesJson(releases: List<ReleaseInfo>): String =
        JSONArray().apply {
            releases.forEach { release ->
                put(
                    JSONObject().apply {
                        put("tag_name", release.tagName)
                        put("name", release.name)
                        put("body", release.body ?: JSONObject.NULL)
                        put("published_at", release.publishedAt)
                        put("html_url", release.htmlUrl)
                        put("prerelease", release.prerelease)
                        put("image_url", release.imageUrl ?: JSONObject.NULL)
                        put("download_url", release.downloadUrl ?: JSONObject.NULL)
                    },
                )
            }
        }.toString()

    private suspend fun fetchReleasesNetwork(
        perPage: Int,
        cachedEtag: String?,
        isCanary: Boolean = false,
    ): ReleasesNetworkResult {
        val repo = GITHUB_REPO
        val response: HttpResponse =
            client.get("https://api.github.com/repos/$repo/releases?per_page=$perPage") {
                headers {
                    append("Accept", "application/vnd.github+json")
                    append("User-Agent", "ZeroPlayerApp")
                    if (!cachedEtag.isNullOrBlank()) {
                        append("If-None-Match", cachedEtag)
                    }
                }
            }
        val etag = response.headers["ETag"]
        return when (response.status) {
            HttpStatusCode.NotModified -> {
                ReleasesNetworkResult(
                    status = response.status,
                    body = null,
                    etag = cachedEtag ?: etag,
                )
            }

            else -> {
                ReleasesNetworkResult(
                    status = response.status,
                    body = response.bodyAsText(),
                    etag = etag,
                )
            }
        }
    }

    /**
     * A API do GitHub aceita 60 consultas por hora de toda a rede e, passado isso, responde 403. O site não tem esse
     * limite: `releases/latest` redireciona para a última versão.
     */
    private suspend fun fetchLatestTagFromSite(): String? =
        runCatchingCancellable {
            siteClient
                .head("$StableReleaseBaseUrl/latest") {
                    headers { append("User-Agent", "ZeroPlayerApp") }
                }.headers[HttpHeaders.Location]
        }.getOrNull()?.let(::tagFromReleaseUrl)

    internal fun tagFromReleaseUrl(url: String): String? =
        url.substringAfter("/releases/tag/", "").substringBefore('?').takeIf { it.isNotBlank() }

    /**
     * A última versão quando a API não respondeu: a que o site informou, com as notas se já estavam guardadas, ou
     * [fallback]. Quem pediu uma consulta agora não passa [fallback]: a lista guardada, tratada como resposta, dizia
     * "versão mais recente" com uma versão antiga.
     */
    internal fun latestWithoutApi(
        siteTag: String?,
        known: List<ReleaseInfo>,
        fallback: ReleaseInfo?,
    ): ReleaseInfo? {
        if (siteTag == null) return fallback
        return known.firstOrNull { it.tagName == siteTag }
            ?: ReleaseInfo(
                tagName = siteTag,
                name = siteTag,
                body = null,
                publishedAt = "",
                htmlUrl = "$StableReleaseBaseUrl/tag/$siteTag",
            )
    }

    suspend fun getCachedReleases(): List<ReleaseInfo> {
        if (!isUpdaterDistribution) {
            return emptyList()
        }

        val cachedJson = releasesCache.read(isPreview = false)
        return cachedJson
            ?.takeIf { it.isNotBlank() }
            ?.let { runCatching { parseReleasesJson(it) }.getOrNull() }
            ?: emptyList()
    }

    suspend fun getCachedCanaryReleases(): List<ReleaseInfo> {
        if (!isUpdaterDistribution) {
            return emptyList()
        }

        val cachedJson = releasesCache.read(isPreview = true)
        return cachedJson
            ?.takeIf { it.isNotBlank() }
            ?.let {
                runCatching {
                    parseReleasesJson(it, isCanary = true)
                }.getOrNull()
            }
            ?: emptyList()
    }

    fun getReleaseVersionName(release: ReleaseInfo): String =
        preferredReleaseVersionNameOrNull(release) ?: release.name.ifBlank { release.tagName }

    fun getCanaryReleaseVersionName(release: ReleaseInfo): String =
        preferredReleaseVersionNameOrNull(release) ?: release.tagName.ifBlank { release.name }

    suspend fun getLatestVersionName(forceRefresh: Boolean = false): Result<String> =
        getLatestReleaseInfo(forceRefresh = forceRefresh).map(::getReleaseVersionName)

    suspend fun getLatestReleaseNotes(forceRefresh: Boolean = false): Result<String?> =
        getLatestReleaseInfo(forceRefresh = forceRefresh).map { it.body }

    suspend fun getLatestReleaseInfo(forceRefresh: Boolean = false): Result<ReleaseInfo> =
        runCatchingCancellable {
            if (!isUpdaterDistribution) {
                throw IllegalStateException("Updater is not available for this distribution")
            }

            val lookup = lookUpReleases(perPage = 30, forceRefresh = forceRefresh).getOrThrow()
            val known = findLatestRelease(lookup.releases)
            val latest =
                (if (lookup.isCurrent) known else latestWithoutApi(fetchLatestTagFromSite(), lookup.releases, known.takeUnless { forceRefresh }))
                    ?: throw IllegalStateException("No releases found")
            lastCheckTime = System.currentTimeMillis()
            latestReleaseTag = latest.tagName
            latestReleaseDownloadUrl = latest.downloadUrl
            latest
        }

    suspend fun getLatestCanaryVersionName(forceRefresh: Boolean = false): Result<String> =
        getLatestCanaryReleaseInfo(forceRefresh = forceRefresh).map { latest ->
            preferredReleaseVersionNameOrNull(latest) ?: latest.tagName.ifBlank { latest.name }
        }

    suspend fun getLatestCanaryReleaseNotes(forceRefresh: Boolean = false): Result<String?> =
        getLatestCanaryReleaseInfo(forceRefresh = forceRefresh).map { it.body }

    suspend fun getAllCanaryReleases(
        perPage: Int = 10,
        forceRefresh: Boolean = false,
    ): Result<List<ReleaseInfo>> = lookUpCanaryReleases(perPage, forceRefresh).map { it.releases }

    private suspend fun lookUpCanaryReleases(
        perPage: Int,
        forceRefresh: Boolean,
    ): Result<ReleasesLookup> =
        runCatchingCancellable {
            if (!isUpdaterDistribution) {
                return Result.success(ReleasesLookup(emptyList(), isCurrent = true))
            }

            val now = System.currentTimeMillis()
            val cachedJson = releasesCache.read(isPreview = true)
            val cachedEtag = App.instance.dataStore.getAsync(GitHubCanaryReleasesEtagKey)
            val lastCheckedAt = App.instance.dataStore.getAsync(GitHubCanaryReleasesLastCheckedAtKey, 0L)

            val cachedReleases =
                cachedJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let {
                        runCatching {
                            parseReleasesJson(it, isCanary = true)
                        }.getOrNull()
                    }

            val shouldCheckNetwork =
                forceRefresh || cachedReleases.isNullOrEmpty() || (now - lastCheckedAt) >= ReleaseCacheCheckIntervalMs

            if (!shouldCheckNetwork) {
                lastCheckTime = now
                return@runCatchingCancellable ReleasesLookup(cachedReleases, isCurrent = true)
            }

            val networkResult =
                runCatchingCancellable {
                    fetchReleasesNetwork(
                        perPage = perPage,
                        // Sem a lista guardada, "não mudou" deixaria a tela vazia.
                        cachedEtag = cachedEtag.takeUnless { cachedReleases.isNullOrEmpty() },
                        isCanary = true,
                    )
                }.getOrNull()

            if (networkResult == null) {
                lastCheckTime = now
                return@runCatchingCancellable ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
            }

            when {
                networkResult.status == HttpStatusCode.NotModified -> {
                    val fallback = cachedReleases
                    if (!fallback.isNullOrEmpty()) {
                        App.instance.dataStore.edit { settings ->
                            settings[GitHubCanaryReleasesLastCheckedAtKey] = now
                            networkResult.etag?.let { settings[GitHubCanaryReleasesEtagKey] = it }
                        }
                        lastCheckTime = now
                        return@runCatchingCancellable ReleasesLookup(fallback, isCurrent = true)
                    }
                    return@runCatchingCancellable ReleasesLookup(emptyList(), isCurrent = false)
                }

                networkResult.status.value in 200..299 && !networkResult.body.isNullOrBlank() -> {
                    val networkBody = networkResult.body
                    val releases =
                        runCatching {
                            parseReleasesJson(networkBody, isCanary = true)
                        }.getOrNull().orEmpty()

                    if (releases.isNotEmpty()) {
                        if (cachedJson != networkBody) releasesCache.write(isPreview = true, json = networkBody)
                        App.instance.dataStore.edit { settings ->
                            settings[GitHubCanaryReleasesLastCheckedAtKey] = now
                            networkResult.etag?.let { settings[GitHubCanaryReleasesEtagKey] = it }
                        }
                        lastCheckTime = now
                        ReleasesLookup(releases, isCurrent = true)
                    } else {
                        ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
                    }
                }

                else -> {
                    ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
                }
            }
        }

    suspend fun getLatestCanaryReleaseInfo(forceRefresh: Boolean = false): Result<ReleaseInfo> =
        runCatchingCancellable {
            if (!isUpdaterDistribution) {
                throw IllegalStateException("Updater is not available for this distribution")
            }
            val lookup = lookUpCanaryReleases(perPage = 10, forceRefresh = forceRefresh).getOrThrow()
            val known = findLatestCanaryRelease(lookup.releases)
            val latest =
                (if (lookup.isCurrent) known else latestWithoutApi(fetchLatestTagFromSite(), lookup.releases, known.takeUnless { forceRefresh }))
                    ?: throw IllegalStateException("No canary releases found")
            lastCheckTime = System.currentTimeMillis()
            latestCanaryReleaseTag = latest.tagName
            latestCanaryReleaseDownloadUrl = latest.downloadUrl
            latestCanaryReleaseIsPreview = latest.prerelease || parseReleaseSemVerOrNull(latest)?.canaryDate != null
            latest
        }

    suspend fun getCommitHistory(
        count: Int = 30,
        branch: String = "",
    ): Result<List<GitCommit>> =
        runCatchingCancellable {
            val url = if (branch.isNotBlank()) {
                "https://api.github.com/repos/$GITHUB_REPO/commits?sha=$branch&per_page=$count"
            } else {
                "https://api.github.com/repos/$GITHUB_REPO/commits?per_page=$count"
            }
            val response = client.get(url) {
                headers {
                    append("User-Agent", "ZeroPlayerApp")
                    append("Accept", "application/vnd.github+json")
                }
            }.bodyAsText()
            if (response.startsWith("[")) {
                val jsonArray = JSONArray(response)
                val commits = mutableListOf<GitCommit>()
                for (i in 0 until jsonArray.length()) {
                    val commitObj = jsonArray.getJSONObject(i)
                    val commit = commitObj.getJSONObject("commit")
                    val authorObj = commit.optJSONObject("author")
                    val githubAuthorObj = commitObj.optJSONObject("author")
                    commits.add(
                        GitCommit(
                            sha = commitObj.optString("sha", "").take(7),
                            message = commit.optString("message", "").lines().firstOrNull() ?: "",
                            author = authorObj?.optString("name", "")?.takeIf { it.isNotBlank() } ?: "",
                            date = authorObj?.optString("date", "") ?: "",
                            url = commitObj.optString("html_url", ""),
                            authorAvatarUrl = githubAuthorObj?.optString("avatar_url")?.takeIf { it.isNotBlank() },
                        ),
                    )
                }
                commits
            } else {
                emptyList()
            }
        }

    fun getDownloadUrlFor(
        release: ReleaseInfo,
        isCanary: Boolean = false,
    ): String {
        if (!isUpdaterDistribution) return ""
        if (!canDownloadUpdatesDirectly) {
            return if (isCanary) "$CanaryReleaseBaseUrl/latest" else "$StableReleaseBaseUrl/latest"
        }
        release.downloadUrl?.takeIf { it.isNotBlank() }?.let { return it }
        val isPreview = isCanary && (release.prerelease || parseReleaseSemVerOrNull(release)?.canaryDate != null)
        val artifactName = releaseArtifactName(isCanary = isPreview)
        val tag = release.tagName.takeIf { it.isNotBlank() }
        val base = if (isCanary) CanaryReleaseBaseUrl else StableReleaseBaseUrl
        return if (tag != null) {
            "$base/download/$tag/$artifactName"
        } else {
            "$base/latest/download/$artifactName"
        }
    }

    fun getLatestDownloadUrl(): String {
        if (!isUpdaterDistribution) {
            return ""
        }

        if (!canDownloadUpdatesDirectly) {
            return "$StableReleaseBaseUrl/latest"
        }

        latestReleaseDownloadUrl?.let { return it }
        val artifactName = releaseArtifactName()
        val tag = latestReleaseTag
        if (tag != null) {
            return "$StableReleaseBaseUrl/download/$tag/$artifactName"
        }
        return "$StableReleaseBaseUrl/latest/download/$artifactName"
    }

    fun getLatestCanaryDownloadUrl(): String {
        if (!isUpdaterDistribution) {
            return ""
        }

        if (!canDownloadUpdatesDirectly) {
            return "$CanaryReleaseBaseUrl/latest"
        }

        latestCanaryReleaseDownloadUrl?.let { return it }
        val artifactName = releaseArtifactName(isCanary = latestCanaryReleaseIsPreview)
        val tag = latestCanaryReleaseTag
        if (tag != null) {
            return "$CanaryReleaseBaseUrl/download/$tag/$artifactName"
        }
        return "$CanaryReleaseBaseUrl/latest/download/$artifactName"
    }

    suspend fun getAllReleases(
        perPage: Int = 30,
        forceRefresh: Boolean = false,
    ): Result<List<ReleaseInfo>> = lookUpReleases(perPage, forceRefresh).map { it.releases }

    private suspend fun lookUpReleases(
        perPage: Int,
        forceRefresh: Boolean,
    ): Result<ReleasesLookup> {
        if (!isUpdaterDistribution) {
            return Result.success(ReleasesLookup(emptyList(), isCurrent = true))
        }

        return runCatchingCancellable {
            val now = System.currentTimeMillis()
            val cachedJson = releasesCache.read(isPreview = false)
            val cachedEtag = App.instance.dataStore.getAsync(GitHubReleasesEtagKey)
            val lastCheckedAt = App.instance.dataStore.getAsync(GitHubReleasesLastCheckedAtKey, 0L)

            val cachedReleases =
                cachedJson
                    ?.takeIf { it.isNotBlank() }
                    ?.let { runCatching { parseReleasesJson(it) }.getOrNull() }

            val shouldCheckNetwork =
                forceRefresh || cachedReleases.isNullOrEmpty() || (now - lastCheckedAt) >= ReleaseCacheCheckIntervalMs

            if (!shouldCheckNetwork) {
                lastCheckTime = now
                return@runCatchingCancellable ReleasesLookup(cachedReleases, isCurrent = true)
            }

            val networkResult =
                runCatchingCancellable {
                    fetchReleasesNetwork(
                        perPage = perPage,
                        // Sem a lista guardada, "não mudou" deixaria a tela vazia.
                        cachedEtag = cachedEtag.takeUnless { cachedReleases.isNullOrEmpty() },
                    )
                }.getOrNull()

            if (networkResult == null) {
                // no-cache-on-failure: preserve previous cache without overwriting stored state
                lastCheckTime = now
                return@runCatchingCancellable ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
            }

            when {
                networkResult.status == HttpStatusCode.NotModified -> {
                    val fallback = cachedReleases
                    if (!fallback.isNullOrEmpty()) {
                        App.instance.dataStore.edit { settings ->
                            settings[GitHubReleasesLastCheckedAtKey] = now
                            networkResult.etag?.let { settings[GitHubReleasesEtagKey] = it }
                        }
                        lastCheckTime = now
                        return@runCatchingCancellable ReleasesLookup(fallback, isCurrent = true)
                    }
                    return@runCatchingCancellable ReleasesLookup(emptyList(), isCurrent = false)
                }

                networkResult.status.value in 200..299 && !networkResult.body.isNullOrBlank() -> {
                    val networkBody = networkResult.body
                    val releases = runCatching { parseReleasesJson(networkBody) }.getOrNull().orEmpty()
                    if (releases.isNotEmpty()) {
                        if (cachedJson != networkBody) releasesCache.write(isPreview = false, json = networkBody)
                        App.instance.dataStore.edit { settings ->
                            settings[GitHubReleasesLastCheckedAtKey] = now
                            networkResult.etag?.let { settings[GitHubReleasesEtagKey] = it }
                        }
                        lastCheckTime = now
                        ReleasesLookup(releases, isCurrent = true)
                    } else {
                        ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
                    }
                }

                else -> {
                    ReleasesLookup(cachedReleases.orEmpty(), isCurrent = false)
                }
            }
        }
    }
}
