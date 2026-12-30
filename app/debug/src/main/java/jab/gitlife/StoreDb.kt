package jab.gitlife

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class StoreDb(context: Context) : SQLiteOpenHelper(context, "gitlife_store.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE apps (" +
                "repo TEXT PRIMARY KEY, name TEXT, owner TEXT, description TEXT, " +
                "repo_url TEXT, icon_url TEXT, license TEXT, stars INTEGER, updated_at TEXT, " +
                "latest_version TEXT, category TEXT DEFAULT '', package_name TEXT DEFAULT '')"
        )
        db.execSQL("CREATE TABLE favourites (repo TEXT PRIMARY KEY, added_at INTEGER)")
        db.execSQL("CREATE TABLE app_prefs (repo TEXT PRIMARY KEY, stable_only INTEGER DEFAULT 1)")
        db.execSQL("CREATE TABLE ratings (repo TEXT PRIMARY KEY, rating INTEGER)")
        db.execSQL(
            "CREATE TABLE downloads (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, repo TEXT, app_name TEXT, icon_url TEXT, version TEXT, " +
                "asset_name TEXT, url TEXT, target_path TEXT, downloaded INTEGER, total INTEGER, " +
                "status TEXT, error TEXT, package_name TEXT DEFAULT '')"
        )
        db.execSQL("CREATE TABLE release_cache (repo TEXT PRIMARY KEY, json TEXT, updated_at INTEGER)")
        db.execSQL("CREATE TABLE settings (key TEXT PRIMARY KEY, value TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS apps")
        db.execSQL("DROP TABLE IF EXISTS favourites")
        db.execSQL("DROP TABLE IF EXISTS app_prefs")
        db.execSQL("DROP TABLE IF EXISTS ratings")
        db.execSQL("DROP TABLE IF EXISTS downloads")
        db.execSQL("DROP TABLE IF EXISTS release_cache")
        db.execSQL("DROP TABLE IF EXISTS settings")
        onCreate(db)
    }

    fun upsertApps(apps: List<AppEntry>, categoryOverride: String = "") {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (app in apps) {
                val existingPkg = getPackageNameForRepo(db, app.repoFullName)
                val cat = if (categoryOverride.isNotEmpty()) categoryOverride else app.category
                val cv = ContentValues().apply {
                    put("repo", app.repoFullName)
                    put("name", app.name)
                    put("owner", app.owner)
                    put("description", app.description)
                    put("repo_url", app.repoUrl)
                    put("icon_url", app.iconUrl)
                    put("license", app.license)
                    put("stars", app.stars)
                    put("updated_at", app.updatedAt)
                    put("latest_version", app.latestVersion)
                    put("category", cat)
                    put("package_name", if (app.packageName.isNotEmpty()) app.packageName else existingPkg)
                }
                db.insertWithOnConflict("apps", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun getPackageNameForRepo(db: SQLiteDatabase, repo: String): String {
        db.rawQuery("SELECT package_name FROM apps WHERE repo=?", arrayOf(repo)).use {
            return if (it.moveToFirst()) it.getString(0) ?: "" else ""
        }
    }

    fun setPackageName(repo: String, packageName: String) {
        if (packageName.isBlank()) return
        val cv = ContentValues().apply { put("package_name", packageName) }
        writableDatabase.update("apps", cv, "repo=?", arrayOf(repo))
        writableDatabase.update("downloads", cv, "repo=?", arrayOf(repo))
    }

    fun getPackageName(repo: String): String {
        readableDatabase.rawQuery("SELECT package_name FROM apps WHERE repo=?", arrayOf(repo)).use {
            if (it.moveToFirst()) {
                val p = it.getString(0) ?: ""
                if (p.isNotEmpty()) return p
            }
        }
        readableDatabase.rawQuery("SELECT package_name FROM downloads WHERE repo=? AND package_name != '' ORDER BY id DESC LIMIT 1", arrayOf(repo)).use {
            if (it.moveToFirst()) return it.getString(0) ?: ""
        }
        return ""
    }

    fun loadAllPackageMappings(): Map<String, String> {
        val out = mutableMapOf<String, String>()
        readableDatabase.rawQuery("SELECT repo, package_name FROM apps WHERE package_name != ''", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1) ?: ""
        }
        readableDatabase.rawQuery("SELECT repo, package_name FROM downloads WHERE package_name != '' ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) out[c.getString(0)] = c.getString(1) ?: ""
        }
        return out
    }

    fun loadApps(onlyFavourites: Boolean = false, query: String = "", category: String = ""): List<AppEntry> {
        val out = mutableListOf<AppEntry>()
        val sql = buildString {
            append(
                "SELECT a.repo, a.name, a.owner, a.description, a.repo_url, a.icon_url, a.license, " +
                    "a.stars, a.updated_at, a.latest_version, " +
                    "CASE WHEN f.repo IS NOT NULL THEN 1 ELSE 0 END, " +
                    "COALESCE(p.stable_only, 1), COALESCE(r.rating, 0), COALESCE(a.category, ''), COALESCE(a.package_name, '') " +
                    "FROM apps a LEFT JOIN favourites f ON f.repo = a.repo " +
                    "LEFT JOIN app_prefs p ON p.repo = a.repo " +
                    "LEFT JOIN ratings r ON r.repo = a.repo WHERE 1=1 "
            )
            if (onlyFavourites) append("AND f.repo IS NOT NULL ")
            if (category.isNotBlank()) append("AND a.category = ? ")
            if (query.isNotBlank()) append("AND (a.name LIKE ? OR a.repo LIKE ? OR a.description LIKE ?) ")
            append("ORDER BY a.stars DESC LIMIT 120")
        }
        val argsList = mutableListOf<String>()
        if (category.isNotBlank()) argsList.add(category)
        if (query.isNotBlank()) {
            val p = "%${query.trim()}%"
            argsList.add(p)
            argsList.add(p)
            argsList.add(p)
        }
        readableDatabase.rawQuery(sql, argsList.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                out.add(
                    AppEntry(
                        repoFullName = c.getString(0),
                        name = c.getString(1),
                        owner = c.getString(2),
                        description = c.getString(3) ?: "",
                        repoUrl = c.getString(4) ?: "",
                        iconUrl = c.getString(5) ?: "",
                        license = c.getString(6) ?: "",
                        stars = c.getLong(7),
                        updatedAt = c.getString(8) ?: "",
                        latestVersion = c.getString(9) ?: "",
                        isFavourite = c.getInt(10) != 0,
                        stableOnly = c.getInt(11) != 0,
                        localRating = c.getInt(12),
                        category = c.getString(13) ?: "",
                        packageName = c.getString(14) ?: ""
                    )
                )
            }
        }
        return out
    }

    fun isStableOnly(repo: String): Boolean {
        readableDatabase.rawQuery("SELECT stable_only FROM app_prefs WHERE repo=?", arrayOf(repo)).use {
            return if (it.moveToFirst()) it.getInt(0) != 0 else true
        }
    }

    fun setStableOnly(repo: String, stableOnly: Boolean) {
        val cv = ContentValues().apply {
            put("repo", repo)
            put("stable_only", if (stableOnly) 1 else 0)
        }
        writableDatabase.insertWithOnConflict("app_prefs", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun toggleFavourite(repo: String): Boolean {
        val isFav = isFavourite(repo)
        if (isFav) {
            writableDatabase.delete("favourites", "repo=?", arrayOf(repo))
            return false
        }
        val cv = ContentValues().apply {
            put("repo", repo)
            put("added_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("favourites", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        return true
    }

    fun isFavourite(repo: String): Boolean {
        readableDatabase.rawQuery("SELECT 1 FROM favourites WHERE repo=?", arrayOf(repo)).use {
            return it.moveToFirst()
        }
    }

    fun setRating(repo: String, rating: Int) {
        val cv = ContentValues().apply {
            put("repo", repo)
            put("rating", rating.coerceIn(0, 5))
        }
        writableDatabase.insertWithOnConflict("ratings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getRating(repo: String): Int {
        readableDatabase.rawQuery("SELECT rating FROM ratings WHERE repo=?", arrayOf(repo)).use {
            return if (it.moveToFirst()) it.getInt(0) else 0
        }
    }

    fun saveReleasesCache(repo: String, rawJson: String) {
        val cv = ContentValues().apply {
            put("repo", repo)
            put("json", rawJson)
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.insertWithOnConflict("release_cache", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadReleasesCache(repo: String): String {
        readableDatabase.rawQuery("SELECT json FROM release_cache WHERE repo=?", arrayOf(repo)).use {
            return if (it.moveToFirst()) it.getString(0) ?: "" else ""
        }
    }

    fun insertDownload(record: DownloadRecord): Long {
        val cv = ContentValues().apply {
            put("repo", record.repoFullName)
            put("app_name", record.appName)
            put("icon_url", record.iconUrl)
            put("version", record.version)
            put("asset_name", record.assetName)
            put("url", record.url)
            put("target_path", record.targetPath)
            put("downloaded", record.downloadedBytes)
            put("total", record.totalBytes)
            put("status", record.status)
            put("error", record.error)
            put("package_name", record.packageName)
        }
        return writableDatabase.insert("downloads", null, cv)
    }

    fun updateDownload(id: Long, downloaded: Long, total: Long, status: String, error: String = "", packageName: String = "") {
        val cv = ContentValues().apply {
            put("downloaded", downloaded)
            put("total", total)
            put("status", status)
            put("error", error)
            if (packageName.isNotEmpty()) put("package_name", packageName)
        }
        writableDatabase.update("downloads", cv, "id=?", arrayOf(id.toString()))
    }

    fun loadDownloadsDeduplicated(query: String = "", statusFilter: String = "all"): List<DownloadRecord> {
        val all = mutableListOf<DownloadRecord>()
        val sql = buildString {
            append("SELECT id, repo, app_name, icon_url, version, asset_name, url, target_path, downloaded, total, status, error, COALESCE(package_name, '') FROM downloads WHERE 1=1 ")
            if (query.isNotBlank()) append("AND (app_name LIKE ? OR repo LIKE ? OR asset_name LIKE ?) ")
            append("ORDER BY id DESC")
        }
        val args = if (query.isNotBlank()) {
            val p = "%${query.trim()}%"
            arrayOf(p, p, p)
        } else {
            emptyArray()
        }
        readableDatabase.rawQuery(sql, args).use { c ->
            while (c.moveToNext()) {
                all.add(
                    DownloadRecord(
                        id = c.getLong(0),
                        repoFullName = c.getString(1),
                        appName = c.getString(2),
                        iconUrl = c.getString(3) ?: "",
                        version = c.getString(4),
                        assetName = c.getString(5),
                        url = c.getString(6),
                        targetPath = c.getString(7),
                        downloadedBytes = c.getLong(8),
                        totalBytes = c.getLong(9),
                        status = c.getString(10),
                        error = c.getString(11) ?: "",
                        packageName = c.getString(12) ?: ""
                    )
                )
            }
        }
        val byRepo = LinkedHashMap<String, DownloadRecord>()
        fun priority(status: String): Int = when (status) {
            "downloading" -> 4
            "completed" -> 3
            "installed" -> 2
            "failed" -> 1
            else -> 0
        }
        for (rec in all) {
            val prev = byRepo[rec.repoFullName]
            if (prev == null || priority(rec.status) > priority(prev.status)) {
                byRepo[rec.repoFullName] = rec
            }
        }
        return byRepo.values.filter {
            when (statusFilter) {
                "all" -> it.status != "failed"
                "completed" -> it.status == "completed" || it.status == "installed"
                else -> it.status == statusFilter
            }
        }
    }

    fun findDownloadForRepo(repo: String): DownloadRecord? {
        readableDatabase.rawQuery(
            "SELECT id, repo, app_name, icon_url, version, asset_name, url, target_path, downloaded, total, status, error, COALESCE(package_name, '') FROM downloads WHERE repo=? ORDER BY id DESC LIMIT 10",
            arrayOf(repo)
        ).use { c ->
            var best: DownloadRecord? = null
            while (c.moveToNext()) {
                val rec = DownloadRecord(
                    id = c.getLong(0),
                    repoFullName = c.getString(1),
                    appName = c.getString(2),
                    iconUrl = c.getString(3) ?: "",
                    version = c.getString(4),
                    assetName = c.getString(5),
                    url = c.getString(6),
                    targetPath = c.getString(7),
                    downloadedBytes = c.getLong(8),
                    totalBytes = c.getLong(9),
                    status = c.getString(10),
                    error = c.getString(11) ?: "",
                    packageName = c.getString(12) ?: ""
                )
                if (best == null) {
                    best = rec
                } else if (rec.status == "downloading" && best.status != "downloading") {
                    best = rec
                } else if (rec.status == "completed" && best.status !in listOf("downloading", "completed")) {
                    best = rec
                }
            }
            return best
        }
    }

    fun getSetting(key: String, fallback: String): String {
        readableDatabase.rawQuery("SELECT value FROM settings WHERE key=?", arrayOf(key)).use {
            return if (it.moveToFirst()) it.getString(0) ?: fallback else fallback
        }
    }

    fun setSetting(key: String, value: String) {
        val cv = ContentValues().apply {
            put("key", key)
            put("value", value)
        }
        writableDatabase.insertWithOnConflict("settings", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun addGitStarred(apps: List<AppEntry>) {
        val db = writableDatabase
        db.beginTransaction()
        
        try {
            val now = System.currentTimeMillis()
            
            for (app in apps) {
                val appCv = ContentValues().apply {
                    put("repo", app.repoFullName)
                    put("name", app.name)
                    put("owner", app.owner)
                    put("description", app.description)
                    put("repo_url", app.repoUrl)
                    put("icon_url", app.iconUrl)
                    put("license", app.license)
                    put("stars", app.stars)
                    put("updated_at", app.updatedAt)
                    put("latest_version", app.latestVersion)
                    put("category", app.category)
                    put("package_name", app.packageName)
                }
                db.insertWithOnConflict("apps", null, appCv, SQLiteDatabase.CONFLICT_IGNORE)
                
                val favCv = ContentValues().apply {
                    put("repo", app.repoFullName)
                    put("added_at", now)
                }
                db.insertWithOnConflict("favourites", null, favCv, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
