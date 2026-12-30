package jab.gitlife

data class AppEntry(
    val repoFullName: String,
    val name: String,
    val owner: String,
    val description: String,
    val repoUrl: String,
    val iconUrl: String,
    val license: String,
    val stars: Long,
    val updatedAt: String,
    val latestVersion: String = "",
    val isFavourite: Boolean = false,
    val stableOnly: Boolean = true,
    val localRating: Int = 0,
    val category: String = "",
    val packageName: String = ""
)

data class ReleaseAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val architecture: String,
    val format: String,
    val installable: Boolean,
    val score: Int
)

data class ReleaseInfo(
    val tagName: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val assets: List<ReleaseAsset>,
    val prerelease: Boolean = false
)

data class DownloadRecord(
    val id: Long,
    val repoFullName: String,
    val appName: String,
    val iconUrl: String,
    val version: String,
    val assetName: String,
    val url: String,
    val targetPath: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val status: String,
    val error: String = "",
    val packageName: String = ""
)

data class StableSelection(
    val release: ReleaseInfo?,
    val assets: List<ReleaseAsset>,
    val skippedCount: Int
)

fun isStableRelease(release: ReleaseInfo): Boolean {
    if (release.prerelease) return false
    val badTerms = listOf("beta", "nightly", "canary")
    val goodTerms = listOf("stable", "release")
    val good = listOf("this is not a beta", "this is not a canary", "this is not a pre release", "this is not a pre-release", "this is not a prerelease", "this is not a nightly", "this is a stable", "this is a release")
    val header = "${release.tagName} ${release.name}".lowercase()
    
    if (badTerms.any { header.contains(it) }) return false
    
    val full = "$header ${release.assets.joinToString(" ") { it.name }} ${release.body}".lowercase()
    
    if (full.contains("<stable>") || full.contains("<release>") || good.any { full.contains(it) }) return true
    if (badTerms.any { full.contains(it) } && !goodTerms.any { full.contains(it) }) return false
    return true
}

fun isStableAsset(release: ReleaseInfo, asset: ReleaseAsset): Boolean {
    if (release.prerelease) return false
    val badTerms = listOf("beta", "nightly", "canary")
    val goodTerms = listOf("stable", "release")
    val good = listOf("this is not a beta", "this is not a canary", "this is not a pre release", "this is not a pre-release", "this is not a prerelease", "this is not a nightly", "this is a stable", "this is a release")
    val text = "${release.tagName} ${release.name} ${asset.name}".lowercase()
    
    if (text.contains("<stable>") || text.contains("<release>") || good.any { text.contains(it) }) return true
    if (badTerms.any { text.contains(it) } && !goodTerms.any { text.contains(it) }) return false
    return true
}

fun findBestRelease(allReleases: List<ReleaseInfo>, stableOnly: Boolean): StableSelection {
    if (!stableOnly) {
        val firstWithInstallable = allReleases.firstOrNull { r -> r.assets.any { it.installable } } ?: allReleases.firstOrNull()
        val assets = firstWithInstallable?.assets?.filter { it.installable } ?: emptyList()
        return StableSelection(firstWithInstallable, assets, 0)
    }
    var skipped = 0
    for (release in allReleases) {
        if (!isStableRelease(release)) {
            skipped += 1
            continue
        }
        val stableAssets = release.assets.filter { it.installable && isStableAsset(release, it) }
        if (stableAssets.isNotEmpty()) {
            return StableSelection(release, stableAssets, skipped)
        }
        skipped += 1
    }
    return StableSelection(null, emptyList(), skipped)
}

fun normalizeVersionParts(raw: String): List<Int> {
    val match = Regex("\\d+(\\.\\d+)*").find(raw) ?: return emptyList()
    return match.value.split(".").mapNotNull { it.toIntOrNull() }
}

fun isNewerVersion(remoteTag: String, installedVersion: String): Boolean {
    val r = normalizeVersionParts(remoteTag)
    val i = normalizeVersionParts(installedVersion)
    if (r.isEmpty() || i.isEmpty()) {
        return remoteTag.trim().removePrefix("v") != installedVersion.trim().removePrefix("v") && remoteTag.isNotBlank()
    }
    val maxLen = maxOf(r.size, i.size)
    for (idx in 0 until maxLen) {
        val rv = if (idx < r.size) r[idx] else 0
        val iv = if (idx < i.size) i[idx] else 0
        if (rv > iv) return true
        if (rv < iv) return false
    }
    return false
}
