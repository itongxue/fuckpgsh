package cn.dmtx.fuckpgsh

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

internal const val REPOSITORY = "maobenda/fuckpgsh"
internal const val PROJECT_URL = "https://github.com/$REPOSITORY"
internal const val LATEST_PAGE = "$PROJECT_URL/releases/latest"

internal fun Activity.openPage(url: String) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, "未找到可打开链接的浏览器", Toast.LENGTH_LONG).show()
    } catch (_: SecurityException) {
        Toast.makeText(this, "系统阻止了打开链接", Toast.LENGTH_LONG).show()
    }
}

internal data class ReleaseAsset(val name: String, val url: String, val state: String)

internal class Release(val tag: String, assets: List<ReleaseAsset>) {
    private val version = parseVersion(tag)
    val page = "$PROJECT_URL/releases/tag/$tag"
    private val apk = "fuckpgsh-${tag.removePrefix("v")}.apk"
    // Never open an arbitrary URL from a remote response.
    val download = "$PROJECT_URL/releases/download/$tag/$apk".takeIf { expected ->
        assets.any { it.name == apk && it.url == expected && it.state == "uploaded" }
    }

    fun newerThan(installed: String): Boolean {
        val local = parseVersion(installed)
        val index = version.indices.firstOrNull { version[it] != local[it] } ?: return false
        return version[index] > local[index]
    }

    private fun parseVersion(value: String): List<Int> {
        require(Regex("""v?[0-9]+\.[0-9]+\.[0-9]+""").matches(value))
        return value.removePrefix("v").split('.').map { it.toInt() }
    }
}

internal fun latestRelease(): Release {
    val connection = URL("https://api.github.com/repos/$REPOSITORY/releases/latest")
        .openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 6000
        connection.readTimeout = 8000
        connection.instanceFollowRedirects = false
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "FuckPGSH/${BuildConfig.VERSION_NAME}")
        check(connection.responseCode == 200)
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        check(!release.getBoolean("draft") && !release.getBoolean("prerelease"))
        val assets = release.getJSONArray("assets").objects().map {
            ReleaseAsset(it.field("name"), it.field("browser_download_url"), it.field("state"))
        }
        return Release(release.getString("tag_name"), assets)
    } finally {
        connection.disconnect()
    }
}
