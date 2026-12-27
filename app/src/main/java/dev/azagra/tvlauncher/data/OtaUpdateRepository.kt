package dev.azagra.tvlauncher.data

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import dev.azagra.tvlauncher.TvDiagLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Representación SemVer + sufijo de pre-release para el actualizador OTA.
 * Fórmula de `versionCode`: `major * 1_000_000 + minor * 10_000 + patch * 100 + suffix`
 * (`suffix = 1..98` en pre-release, `99` en estable).
 */
@Immutable
data class OtaVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preReleaseKind: String? = null,
    val preReleaseNumber: Int? = null,
    val raw: String,
) : Comparable<OtaVersion> {

    val isPreRelease: Boolean get() = preReleaseKind != null

    val versionCode: Int
        get() {
            val suffix = if (!isPreRelease) 99 else (preReleaseNumber ?: 1).coerceIn(1, 98)
            return major * 1_000_000 + minor * 10_000 + patch * 100 + suffix
        }

    val displayTag: String
        get() = if (raw.startsWith("v", ignoreCase = true)) "v${raw.drop(1)}" else "v$raw"

    override fun compareTo(other: OtaVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        if (isPreRelease != other.isPreRelease) return if (isPreRelease) -1 else 1
        if (!isPreRelease) return 0
        val nCmp = (preReleaseNumber ?: 0).compareTo(other.preReleaseNumber ?: 0)
        if (nCmp != 0) return nCmp
        return preReleaseRank(preReleaseKind).compareTo(preReleaseRank(other.preReleaseKind))
    }

    companion object {
        private val SEMVER_REGEX = Regex(
            """^[vV]?(\d+)\.(\d+)\.(\d+)(?:-(develop|testing|beta|alpha|rc)(?:[.-](\d+))?)?$""",
            RegexOption.IGNORE_CASE,
        )

        private fun preReleaseRank(kind: String?): Int = when (kind?.lowercase()) {
            "alpha" -> 1
            "beta" -> 2
            "rc" -> 3
            "testing" -> 4
            "develop" -> 5
            else -> 0
        }

        fun parse(raw: String): OtaVersion? {
            val trimmed = raw.trim()
            val match = SEMVER_REGEX.matchEntire(trimmed) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patch = match.groupValues[3].toIntOrNull() ?: return null
            val kind = match.groupValues[4].takeIf { it.isNotBlank() }?.lowercase()
            val num = match.groupValues[5].takeIf { it.isNotBlank() }?.toIntOrNull()
            return OtaVersion(
                major = major,
                minor = minor,
                patch = patch,
                preReleaseKind = kind,
                preReleaseNumber = num,
                raw = trimmed.removePrefix("v").removePrefix("V"),
            )
        }
    }
}

@Immutable
data class OtaReleaseInfo(
    val tagName: String,
    val version: OtaVersion,
    val changelog: String,
    val apkUrl: String,
    val apkName: String,
    val apkSizeBytes: Long,
    val isPrerelease: Boolean,
)

@Immutable
data class OtaCheckResult(
    val primaryUpdate: OtaReleaseInfo,
    /** Opción "Actualizar versión estable" disponible solo si instalada es Pre-release y stableVersionCode >= installedVersionCode. */
    val stableSwitchOption: OtaReleaseInfo? = null,
)

/** Estado plano persistido en `filesDir/.version` para evitar escrituras innecesarias en NAND. */
data class OtaVersionFileState(
    val installedVersion: String,
    val checkedAtMs: Long,
    val updateAvailable: Boolean,
    val remoteVersion: String,
    val dismissed: Boolean,
    val dismissedAtMs: Long,
) {
    fun serialize(): String = buildString {
        append("installed_version=").append(installedVersion).append('\n')
        append("checked_at_ms=").append(checkedAtMs).append('\n')
        append("update_available=").append(updateAvailable).append('\n')
        append("remote_version=").append(remoteVersion).append('\n')
        append("dismissed=").append(dismissed).append('\n')
        append("dismissed_at_ms=").append(dismissedAtMs).append('\n')
    }

    companion object {
        const val DISMISS_DURATION_MS = 48 * 60 * 60 * 1000L

        fun parse(text: String): OtaVersionFileState? {
            val map = HashMap<String, String>()
            text.lineSequence().forEach { line ->
                val idx = line.indexOf('=')
                if (idx > 0) {
                    map[line.substring(0, idx).trim()] = line.substring(idx + 1).trim()
                }
            }
            val installed = map["installed_version"] ?: return null
            return OtaVersionFileState(
                installedVersion = installed,
                checkedAtMs = map["checked_at_ms"]?.toLongOrNull() ?: 0L,
                updateAvailable = map["update_available"].equals("true", ignoreCase = true),
                remoteVersion = map["remote_version"].orEmpty(),
                dismissed = map["dismissed"].equals("true", ignoreCase = true),
                dismissedAtMs = map["dismissed_at_ms"]?.toLongOrNull() ?: 0L,
            )
        }

        /**
         * Determina si debe mostrarse el diálogo OTA según `.version`:
         * suprime el aviso durante 48 h únicamente si `dismissed=true` para la misma `remote_version`
         * y la misma `installed_version`.
         */
        fun shouldShowDialog(
            existing: OtaVersionFileState?,
            installedVersion: String,
            remoteVersion: String,
            nowMs: Long,
            dismissDurationMs: Long = DISMISS_DURATION_MS,
        ): Boolean {
            if (existing == null) return true
            if (existing.installedVersion != installedVersion) return true
            if (!existing.dismissed) return true
            if (existing.remoteVersion != remoteVersion) return true
            val elapsed = nowMs - existing.dismissedAtMs
            return elapsed < 0L || elapsed >= dismissDurationMs
        }

        /**
         * Protección NAND: devuelve `true` SOLO si cambia algún campo significativo
         * (`installed_version`, `update_available`, `remote_version` o `dismissed`),
         * ignorando `checked_at_ms`.
         */
        fun hasSignificantChange(
            previous: OtaVersionFileState?,
            next: OtaVersionFileState,
        ): Boolean {
            if (previous == null) return true
            return previous.installedVersion != next.installedVersion ||
                previous.updateAvailable != next.updateAvailable ||
                previous.remoteVersion != next.remoteVersion ||
                previous.dismissed != next.dismissed
        }
    }
}

/** Selector puro de releases OTA (`latest` vs `Pre-release`) con protección anti-downgrade. */
object OtaReleaseSelector {

    fun select(
        installed: OtaVersion,
        installedVersionCode: Int,
        releases: List<OtaReleaseInfo>,
    ): OtaCheckResult? {
        val valid = releases.filter { it.apkUrl.isNotBlank() }
        if (valid.isEmpty()) return null

        val latestStable = valid
            .filter { !it.isPrerelease && !it.version.isPreRelease }
            .maxByOrNull { it.version }

        if (!installed.isPreRelease) {
            val candidate = latestStable ?: return null
            return if (candidate.version > installed && candidate.version.versionCode >= installedVersionCode) {
                OtaCheckResult(primaryUpdate = candidate, stableSwitchOption = null)
            } else {
                null
            }
        }

        // Rama Pre-release: busca la siguiente pre-release superior y, si no hace downgrade, la última estable.
        val nextPreRelease = valid
            .filter { it.isPrerelease || it.version.isPreRelease }
            .filter { it.version > installed && it.version.versionCode >= installedVersionCode }
            .maxByOrNull { it.version }

        val nonDowngradeStable = latestStable?.takeIf { it.version.versionCode >= installedVersionCode }

        return when {
            nextPreRelease != null -> OtaCheckResult(
                primaryUpdate = nextPreRelease,
                stableSwitchOption = nonDowngradeStable,
            )
            nonDowngradeStable != null && nonDowngradeStable.version > installed -> OtaCheckResult(
                primaryUpdate = nonDowngradeStable,
                stableSwitchOption = null,
            )
            else -> null
        }
    }

    fun parseReleaseObject(obj: JSONObject): OtaReleaseInfo? {
        if (obj.optBoolean("draft", false)) return null
        val tag = obj.optString("tag_name").trim()
        if (tag.isBlank()) return null
        val version = OtaVersion.parse(tag) ?: return null
        val assets = obj.optJSONArray("assets") ?: return null
        val apk = pickApkAsset(assets) ?: return null
        val prerelease = obj.optBoolean("prerelease", version.isPreRelease) || version.isPreRelease
        return OtaReleaseInfo(
            tagName = tag,
            version = version,
            changelog = obj.optString("body").trim(),
            apkUrl = apk.url,
            apkName = apk.name,
            apkSizeBytes = apk.sizeBytes,
            isPrerelease = prerelease,
        )
    }

    private data class ApkAsset(val name: String, val url: String, val sizeBytes: Long)

    private fun pickApkAsset(assets: JSONArray): ApkAsset? {
        var fallback: ApkAsset? = null
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (!name.endsWith(".apk", ignoreCase = true)) continue
            val url = a.optString("browser_download_url")
            if (url.isBlank()) continue
            val asset = ApkAsset(name, url, a.optLong("size", 0L))
            if (!name.contains("debug", ignoreCase = true)) return asset
            if (fallback == null) fallback = asset
        }
        return fallback
    }
}

sealed interface OtaInstallResult {
    data object Launched : OtaInstallResult
    data object PermissionRequired : OtaInstallResult
    data class Failed(val reason: String) : OtaInstallResult
}

@Immutable
sealed interface ManualOtaCheckOutcome {
    data class UpdateAvailable(val result: OtaCheckResult) : ManualOtaCheckOutcome
    data object UpToDate : ManualOtaCheckOutcome
    data object Error : ManualOtaCheckOutcome
}

/**
 * Repositorio OTA sobre GitHub Releases (`azagramac/androidtv-launcher`):
 *  - Comprobación única por reinicio (`checkedThisBoot` en RAM) a los 5 min de encendido.
 *  - Estado en fichero plano `filesDir/.version` con cero escrituras si no cambia el estado significativo.
 *  - Limpieza automática de `cacheDir/ota_updates/` en cada arranque tras el primer frame y antes de descargar.
 */
class OtaUpdateRepository(
    context: Context,
    private val owner: String = DEFAULT_OWNER,
    private val repo: String = DEFAULT_REPO,
) {
    private val appContext = context.applicationContext
    private val versionFile = File(appContext.filesDir, VERSION_STATE_FILENAME)
    private val updatesDir = File(appContext.cacheDir, OTA_CACHE_DIR)

    @Volatile
    private var checkedThisBoot = false

    fun hasCheckedThisBoot(): Boolean = checkedThisBoot

    /** Elimina cualquier `.apk` o `.tmp` residual en `cacheDir/ota_updates/` sin tocar el hilo UI. */
    suspend fun cleanupResidualApks() = withContext(Dispatchers.IO) {
        runCatching {
            if (updatesDir.exists()) {
                updatesDir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
        }
    }

    /**
     * Ejecuta la comprobación OTA una sola vez por reinicio.
     * Devuelve `OtaCheckResult` únicamente si hay actualización elegible y no está omitida en las últimas 48 h.
     */
    suspend fun checkOncePerBoot(
        installedVersionName: String,
        installedVersionCode: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): OtaCheckResult? = withContext(Dispatchers.IO) {
        if (checkedThisBoot) return@withContext null
        val installed = OtaVersion.parse(installedVersionName) ?: run {
            TvDiagLog.action("otaSkip", "unparseableVersion=$installedVersionName")
            checkedThisBoot = true
            return@withContext null
        }

        val releases = fetchReleases(installed.isPreRelease)
        if (releases == null) {
            // Fallo de red transitorio: no marcar checkedThisBoot si queremos permitir reintento o marcar para no insistir.
            checkedThisBoot = true
            return@withContext null
        }
        checkedThisBoot = true

        val existing = readVersionState()
        val result = OtaReleaseSelector.select(
            installed = installed,
            installedVersionCode = installedVersionCode,
            releases = releases,
        )

        if (result == null) {
            val nextState = OtaVersionFileState(
                installedVersion = installedVersionName,
                checkedAtMs = nowMs,
                updateAvailable = false,
                remoteVersion = "",
                dismissed = false,
                dismissedAtMs = 0L,
            )
            writeVersionStateIfChanged(existing, nextState)
            TvDiagLog.action("otaUpToDate", "installed=$installedVersionName")
            return@withContext null
        }

        val remoteTag = result.primaryUpdate.tagName
        val show = OtaVersionFileState.shouldShowDialog(
            existing = existing,
            installedVersion = installedVersionName,
            remoteVersion = remoteTag,
            nowMs = nowMs,
        )

        val nextState = OtaVersionFileState(
            installedVersion = installedVersionName,
            checkedAtMs = nowMs,
            updateAvailable = true,
            remoteVersion = remoteTag,
            dismissed = !show && existing?.dismissed == true && existing.remoteVersion == remoteTag,
            dismissedAtMs = if (!show && existing?.remoteVersion == remoteTag) existing.dismissedAtMs else 0L,
        )
        writeVersionStateIfChanged(existing, nextState)

        TvDiagLog.action(
            "otaChecked",
            "installed=$installedVersionName remote=$remoteTag stableOpt=${result.stableSwitchOption?.tagName ?: "none"} show=$show",
        )
        if (show) result else null
    }

    /**
     * Comprobación manual bajo demanda desde "Ajustes rápidos -> Acerca de":
     * ignora la ventana de omisión de 48 h y `checkedThisBoot`, manteniendo intacta la protección NAND de `.version`.
     */
    suspend fun checkNow(
        installedVersionName: String,
        installedVersionCode: Int,
        nowMs: Long = System.currentTimeMillis(),
    ): ManualOtaCheckOutcome = withContext(Dispatchers.IO) {
        val installed = OtaVersion.parse(installedVersionName) ?: return@withContext ManualOtaCheckOutcome.Error
        val releases = fetchReleases(installed.isPreRelease) ?: return@withContext ManualOtaCheckOutcome.Error
        checkedThisBoot = true

        val existing = readVersionState()
        val result = OtaReleaseSelector.select(
            installed = installed,
            installedVersionCode = installedVersionCode,
            releases = releases,
        )
        if (result == null) {
            val nextState = OtaVersionFileState(
                installedVersion = installedVersionName,
                checkedAtMs = nowMs,
                updateAvailable = false,
                remoteVersion = "",
                dismissed = false,
                dismissedAtMs = 0L,
            )
            writeVersionStateIfChanged(existing, nextState)
            TvDiagLog.action("otaManualUpToDate", "installed=$installedVersionName")
            return@withContext ManualOtaCheckOutcome.UpToDate
        }

        val remoteTag = result.primaryUpdate.tagName
        val nextState = OtaVersionFileState(
            installedVersion = installedVersionName,
            checkedAtMs = nowMs,
            updateAvailable = true,
            remoteVersion = remoteTag,
            dismissed = false,
            dismissedAtMs = 0L,
        )
        writeVersionStateIfChanged(existing, nextState)
        TvDiagLog.action("otaManualUpdateFound", "installed=$installedVersionName remote=$remoteTag")
        ManualOtaCheckOutcome.UpdateAvailable(result)
    }

    /** Registra la omisión de 48 h en `filesDir/.version` al pulsar "Omitir". */
    suspend fun markDismissed(
        installedVersionName: String,
        remoteVersionTag: String,
        nowMs: Long = System.currentTimeMillis(),
    ) = withContext(Dispatchers.IO) {
        val existing = readVersionState()
        val next = OtaVersionFileState(
            installedVersion = installedVersionName,
            checkedAtMs = nowMs,
            updateAvailable = true,
            remoteVersion = remoteVersionTag,
            dismissed = true,
            dismissedAtMs = nowMs,
        )
        writeVersionStateIfChanged(existing, next)
        TvDiagLog.action("otaDismissed", "remote=$remoteVersionTag for=48h")
    }

    /** Descarga el `.apk` en `cacheDir/ota_updates/` reportando progreso en streaming. */
    suspend fun downloadApk(
        release: OtaReleaseInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        cleanupResidualApks()
        if (!updatesDir.exists() && !updatesDir.mkdirs()) return@withContext null

        val safeName = release.apkName.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val tmpFile = File(updatesDir, "$safeName.tmp")
        val finalFile = File(updatesDir, safeName)

        var conn: HttpURLConnection? = null
        try {
            conn = (URL(release.apkUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = DOWNLOAD_READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
            }
            if (conn.responseCode !in 200..299) {
                TvDiagLog.action("otaDownloadError", "http=${conn.responseCode}")
                return@withContext null
            }

            val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.apkSizeBytes
            var downloaded = 0L
            var lastReported = 0L
            val buffer = ByteArray(16 * 1024)

            conn.inputStream.use { input ->
                FileOutputStream(tmpFile).use { output ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (downloaded - lastReported >= 64 * 1024L || (total > 0L && downloaded >= total)) {
                            lastReported = downloaded
                            onProgress(downloaded, total)
                        }
                    }
                    output.flush()
                }
            }
            onProgress(downloaded, total.coerceAtLeast(downloaded))

            if (finalFile.exists()) finalFile.delete()
            if (!tmpFile.renameTo(finalFile)) {
                tmpFile.delete()
                return@withContext null
            }
            TvDiagLog.action("otaDownloaded", "file=${finalFile.name} bytes=$downloaded")
            finalFile
        } catch (err: Exception) {
            tmpFile.delete()
            TvDiagLog.action("otaDownloadError", "${err.javaClass.simpleName}: ${err.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Comprueba `canRequestPackageInstalls()` en Android TV 14:
     * - Si falta permiso: abre `ACTION_MANAGE_UNKNOWN_APP_SOURCES` (verificando `resolveActivity`)
     *   con fallback seguro a `ACTION_APPLICATION_DETAILS_SETTINGS`.
     * - Si tiene permiso: lanza el instalador del sistema vía `FileProvider`.
     */
    fun launchInstaller(context: Context, apkFile: File): OtaInstallResult {
        val pm = context.packageManager
        if (!pm.canRequestPackageInstalls()) {
            val pkgUri = "package:${context.packageName}".toUri()
            val opened = runCatching {
                val unknownSources = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, pkgUri)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (unknownSources.resolveActivity(pm) != null) {
                    context.startActivity(unknownSources)
                    true
                } else {
                    false
                }
            }.getOrDefault(false)

            if (!opened) {
                runCatching {
                    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(details)
                }
            }
            TvDiagLog.action("otaPermissionRequired", "unknownSourcesOpened=$opened")
            return OtaInstallResult.PermissionRequired
        }

        return runCatching {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.ota.fileprovider",
                apkFile,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            TvDiagLog.action("otaInstallLaunched", "file=${apkFile.name}")
            OtaInstallResult.Launched
        }.getOrElse { err ->
            TvDiagLog.action("otaInstallError", "${err.javaClass.simpleName}: ${err.message}")
            OtaInstallResult.Failed(err.message ?: err.javaClass.simpleName)
        }
    }

    private fun fetchReleases(includePreReleases: Boolean): List<OtaReleaseInfo>? {
        val endpoint = if (includePreReleases) {
            "https://api.github.com/repos/$owner/$repo/releases?per_page=10"
        } else {
            "https://api.github.com/repos/$owner/$repo/releases/latest"
        }
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = API_READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code == 404) return emptyList()
            if (code !in 200..299) {
                TvDiagLog.action("otaApiError", "http=$code")
                return null
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            if (includePreReleases) {
                val arr = JSONArray(body)
                buildList {
                    for (i in 0 until arr.length()) {
                        arr.optJSONObject(i)?.let { OtaReleaseSelector.parseReleaseObject(it) }?.let(::add)
                    }
                }
            } else {
                listOfNotNull(OtaReleaseSelector.parseReleaseObject(JSONObject(body)))
            }
        } catch (err: Exception) {
            TvDiagLog.action("otaApiError", "${err.javaClass.simpleName}: ${err.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun readVersionState(): OtaVersionFileState? = runCatching {
        if (!versionFile.exists()) return null
        OtaVersionFileState.parse(versionFile.readText())
    }.getOrNull()

    private fun writeVersionStateIfChanged(
        previous: OtaVersionFileState?,
        next: OtaVersionFileState,
    ) {
        if (!OtaVersionFileState.hasSignificantChange(previous, next)) return
        runCatching {
            val tmp = File(versionFile.parentFile, "$VERSION_STATE_FILENAME.tmp")
            tmp.writeText(next.serialize())
            if (!tmp.renameTo(versionFile)) {
                versionFile.writeText(next.serialize())
                tmp.delete()
            }
        }
    }

    companion object {
        const val BOOT_DELAY_MS = 5 * 60 * 1000L
        private const val DEFAULT_OWNER = "azagramac"
        private const val DEFAULT_REPO = "androidtv-launcher"
        private const val VERSION_STATE_FILENAME = ".version"
        private const val OTA_CACHE_DIR = "ota_updates"
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
        private const val USER_AGENT = "AndroidTvLauncher-OTA"
        private const val CONNECT_TIMEOUT_MS = 5_000
        private const val API_READ_TIMEOUT_MS = 8_000
        private const val DOWNLOAD_READ_TIMEOUT_MS = 15_000
    }
}
