package jab.gitlife

import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

class GitHubApi(context: Context, private val tokenProvider: () -> String) {
    private val ctx = context.applicationContext
    private val deviceAbi: String
        get() = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"

    fun isOnline(): Boolean {
        val connManager = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val net = connManager.activeNetwork ?: return false
        val caps = connManager.getNetworkCapabilities(net) ?: return false

        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
    
    private fun request(method: String, url: String): Pair<Int, String> {
        if (!isOnline()) return Pair(-1, "No Internet")
        
        var conn: HttpURLConnection? = null
        
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 12000
                readTimeout = 20000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "GitLife")
                
                val token = tokenProvider().trim()
            
                if (token.isNotEmpty()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }

                if (method == "PUT") {
                    doOutput = true
                    setFixedLengthStreamingMode(0)
                }
            }
            
            val code = conn.responseCode
            val stream = if (code in 200..299 || code == 304) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
                
            Pair(code, body)
        } catch (e: Exception) {
            Pair(-1, e.message ?: "Network Error")
        } finally {
            conn?.disconnect()
        }
    }

    private fun getJson(url: String): String {
        val (code, body) = request("GET", url)
        if (code !in 200..299) {
            throw RuntimeException("GitHub HTTP $code")
        }
        return body
    }

    

    fun discoverCategory(category: String): List<AppEntry> {
        val (query, sort) = when (category) {
            "Trending" -> "topic:android apk stars:>200" to "stars"
            "New" -> "topic:android-app apk pushed:>2025-01-01" to "updated"
            "Tech" -> "android developer tool terminal git apk stars:>30" to "stars"
            "Gaming" -> "android game emulator apk stars:>30" to "stars"
            else -> "topic:android apk stars:>50" to "updated"
        }
        val enc = URLEncoder.encode(query, "UTF-8")
        val body = getJson("https://api.github.com/search/repositories?q=$enc&sort=$sort&order=desc&per_page=14")
        return parseRepos(JSONObject(body).optJSONArray("items") ?: JSONArray(), category)
    }

    fun search(query: String): List<AppEntry> {
        val enc = URLEncoder.encode("${query.trim()} android", "UTF-8")
        val body = getJson("https://api.github.com/search/repositories?q=$enc&sort=stars&order=desc&per_page=30")
        return parseRepos(JSONObject(body).optJSONArray("items") ?: JSONArray(), "")
    }

    fun releasesWithRaw(repoFullName: String): Pair<List<ReleaseInfo>, String> {
        val body = getJson("https://api.github.com/repos/$repoFullName/releases?per_page=30")
        return Pair(parseReleases(body), body)
    }

    fun parseReleases(body: String): List<ReleaseInfo> {
        if (body.isBlank()) return emptyList()
        val arr = JSONArray(body)
        val out = mutableListOf<ReleaseInfo>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            if (obj.optBoolean("draft", false)) continue
            val prerelease = obj.optBoolean("prerelease", false)
            val assetsArr = obj.optJSONArray("assets") ?: JSONArray()
            val assets = mutableListOf<ReleaseAsset>()
            for (j in 0 until assetsArr.length()) {
                val a = assetsArr.getJSONObject(j)
                val name = a.optString("name")
                val lower = name.lowercase()
                val format = when {
                    lower.endsWith(".xapk") -> "XAPK"
                    lower.endsWith(".apks") || lower.endsWith(".apkm") -> "APKS"
                    lower.endsWith(".aab") -> "AAB"
                    lower.endsWith(".apk") -> "APK"
                    else -> "OTHER"
                }
                val arch = when {
                    lower.contains("arm64") || lower.contains("aarch64") -> "arm64-v8a"
                    lower.contains("armeabi") || lower.contains("armv7") -> "armeabi-v7a"
                    lower.contains("x86_64") -> "x86_64"
                    lower.contains("x86") -> "x86"
                    else -> "universal"
                }
                val installable = format == "APK" || format == "XAPK" || format == "APKS"
                val score = when {
                    !installable -> 0
                    format == "APK" && arch == "universal" -> 100
                    format == "APK" && arch == deviceAbi -> 95
                    (format == "XAPK" || format == "APKS") && (arch == "universal" || arch == deviceAbi) -> 80
                    else -> 25
                }
                assets.add(
                    ReleaseAsset(
                        name = name,
                        downloadUrl = a.optString("browser_download_url"),
                        sizeBytes = a.optLong("size", 0L),
                        architecture = arch,
                        format = format,
                        installable = installable,
                        score = score
                    )
                )
            }
            out.add(
                ReleaseInfo(
                    tagName = obj.optString("tag_name"),
                    name = obj.optString("name"),
                    body = obj.optString("body"),
                    publishedAt = obj.optString("published_at"),
                    assets = assets.sortedByDescending { it.score },
                    prerelease = prerelease
                )
            )
        }
        return out
    }

    fun starRepo(repoFullName: String): Int {
        if (!isOnline()) return -1
        
        val (code, _) = request("PUT", "https://api.github.com/user/starred/$repoFullName")
        
        return code
    }

    fun unstarRepo(repoFullName: String): Int {
        if (!isOnline()) return -1
        
        val (code, _) = request("DELETE", "https://api.github.com/user/starred/$repoFullName")
        
        return code
    }

    fun getStarred(): List<AppEntry> {
        if (!isOnline()) return emptyList()

        val (code, body) = request("GET", "https://api.github.com/user/starred?per_page=100")

        if (code !in 200..299) return emptyList()

        val starred = runCatching { JSONArray(body) }.getOrNull() ?: return emptyList()
        val apps = JSONArray()
  
        for (i in 0 until starred.length()) {
            val obj = starred.getJSONObject(i)
            val topics = obj.optJSONArray("topics")?.toString()?.lowercase() ?: ""
            val desc = obj.optString("description", "").lowercase()
            val name = obj.optString("name", "").lowercase()
            val lang = obj.optString("language", "").lowercase()

            val isApk = "android" in topics ||
                "apk" in topics ||
                "android" in desc ||
                "apk" in desc ||
                "android" in name ||
                lang == "kotlin" ||
                lang == "java"

            if (isApk) {
                apps.put(obj)
            }
        }

         return parseRepos(apps, "")
    }


    fun validateToken(token: String): String {
        val conn = URL("https://api.github.com/user").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("Authorization", "Bearer ${token.trim()}")
        val code = conn.responseCode
        val body = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        conn.disconnect()
        if (code !in 200..299) throw RuntimeException("Invalid token (HTTP $code)")
        return JSONObject(body).optString("login")
    }

    private fun parseRepos(arr: JSONArray, category: String): List<AppEntry> {
        val out = mutableListOf<AppEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val fullName = obj.optString("full_name")
            if (fullName.isEmpty()) continue
            val ownerObj = obj.optJSONObject("owner")
            val owner = ownerObj?.optString("login") ?: ""
            val iconUrl = ownerObj?.optString("avatar_url") ?: ""
            val licenseObj = obj.optJSONObject("license")
            val license = licenseObj?.optString("spdx_id") ?: ""
            out.add(
                AppEntry(
                    repoFullName = fullName,
                    name = obj.optString("name", fullName),
                    owner = owner,
                    description = obj.optString("description", ""),
                    repoUrl = obj.optString("html_url", ""),
                    iconUrl = iconUrl,
                    license = if (license == "NOASSERTION") "" else license,
                    stars = obj.optLong("stargazers_count", 0L),
                    updatedAt = obj.optString("updated_at", "").take(10),
                    category = category
                )
            )
        }
        return out
    }   
}
