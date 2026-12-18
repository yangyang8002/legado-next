package io.legado.app.feature.backup

import io.legado.app.domain.model.WebDavBackup
import io.legado.app.domain.model.settings.BackupSettings
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/** Retention choices offered by the backup center. 0 means "keep every version". */
val BackupVersionLimitValues: List<Int> = listOf(0, 3, 5, 10)

private val BackupTimestampFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

private val WebDavSchemeRegex = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://)([^/?#]*@)?(.*)$")

/**
 * Matches the engine's readiness rule: an account and password are required before any WebDAV
 * call can succeed (a blank URL falls back to the legacy default server). This keeps the hero
 * card, the version list state and the gateway's `Unconfigured` state in agreement.
 */
fun isBackupCenterConfigured(settings: BackupSettings): Boolean =
    settings.webDavAccount.isNotBlank() && settings.webDavPassword.isNotEmpty()

/**
 * Human readable server label for the summary card. Scheme, credentials, query and fragment are
 * dropped so an URL such as `https://user:secret@host/dav?token=…` never leaks a password.
 */
fun displayWebDavServer(url: String): String {
    val trimmed = url.trim()
    if (trimmed.isEmpty()) return ""
    val match = WebDavSchemeRegex.matchEntire(trimmed)
    val withoutCredentials = if (match != null) {
        match.groupValues[3]
    } else {
        // Drop an accidental `user:secret@` prefix when the URL has no scheme.
        trimmed.substringAfterLast('@')
    }
    return withoutCredentials
        .substringBefore('?')
        .substringBefore('#')
        .trimEnd('/')
}

/** Adds an https scheme when the user omitted one; keeps an explicit scheme untouched. */
fun normalizeWebDavUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return if (trimmed.contains("://")) trimmed else "https://$trimmed"
}

/** Remote folders are stored without surrounding slashes; the default remains `legado`. */
fun normalizeWebDavDirectory(raw: String): String = raw.trim().trim('/')

fun backupDirectoryLabel(directory: String): String {
    val normalized = normalizeWebDavDirectory(directory)
    return if (normalized.isEmpty()) "/" else "/$normalized"
}

/**
 * Formats a byte count for display. Returns null for 0 or negative values because WebDAV servers
 * do not always report a size; the list labels those as unknown instead of pretending they are 0.
 */
fun formatBackupBytes(bytes: Long): String? {
    if (bytes <= 0L) return null
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble() / 1024.0
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.lastIndex) {
        value /= 1024.0
        unitIndex++
    }
    return if (value >= 100.0) {
        "${value.roundToInt()} ${units[unitIndex]}"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIndex])
    }
}

/** Progress labels always show a number, including a zero-byte starting point. */
fun formatBackupProgress(bytes: Long): String = formatBackupBytes(bytes) ?: "0 B"

/** Formats epoch milliseconds in the device time zone. Missing timestamps return an empty string. */
fun formatBackupTimestamp(
    epochMillis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
): String {
    if (epochMillis <= 0L) return ""
    return BackupTimestampFormatter.format(Instant.ofEpochMilli(epochMillis).atZone(zone))
}

/** Real byte progress as an integer percentage, or null when the total size is still unknown. */
fun backupProgressPercent(bytes: Long, total: Long): Int? {
    if (total <= 0L) return null
    if (bytes <= 0L) return 0
    if (bytes >= total) return 100
    return ((bytes.toDouble() / total.toDouble()) * 100.0).roundToInt().coerceIn(0, 100)
}

/** Standard choices, plus a custom value already stored by an older build so it stays selectable. */
fun backupVersionLimitOptions(current: Int): List<Int> {
    if (current <= 0 || current in BackupVersionLimitValues) return BackupVersionLimitValues
    return (BackupVersionLimitValues + current).sorted()
}

/** The use case already returns newest first; that order is preserved and the first row is newest. */
fun List<WebDavBackup>.toBackupVersionUi(): ImmutableList<BackupVersionUi> =
    mapIndexed { index, backup ->
        BackupVersionUi(
            name = backup.name,
            displayTime = formatBackupTimestamp(backup.lastModify),
            displaySize = formatBackupBytes(backup.size).orEmpty(),
            deviceName = backup.deviceName?.trim()?.takeIf { it.isNotEmpty() },
            isLegacy = backup.isLegacy || backup.name.equals("backup.zip", ignoreCase = true),
            isLatest = index == 0,
        )
    }.toImmutableList()

fun BackupSettings.toConfigDraft(): BackupConfigDraft = BackupConfigDraft(
    url = webDavUrl,
    directory = webDavDir,
    deviceName = webDavDeviceName,
    account = webDavAccount,
    password = webDavPassword,
)

/** Trims fields and normalizes URL/directory before they are persisted. The password is untouched. */
fun BackupConfigDraft.normalized(): BackupConfigDraft = copy(
    url = normalizeWebDavUrl(url),
    directory = normalizeWebDavDirectory(directory),
    deviceName = deviceName.trim(),
    account = account.trim(),
)
