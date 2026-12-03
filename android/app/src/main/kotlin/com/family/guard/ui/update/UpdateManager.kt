package com.family.guard.ui.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.FileProvider
import com.family.guard.di.ServiceLocator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val changelog: String,
    val force: Boolean,
)

/** 检查 / 下载 / 调起安装。服务端只返回相对路径，这里补全为绝对地址。 */
object UpdateManager {

    suspend fun check(context: Context, channel: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val res = ServiceLocator.repository.latestVersion(channel) ?: return@withContext null
        val currentCode = currentVersionCode(context)
        if (!res.hasUpdate || res.versionCode <= currentCode) return@withContext null
        val base = ServiceLocator.repository.currentServer().trimEnd('/')
        val url = when {
            res.url.startsWith("http") -> res.url
            res.url.startsWith("/") -> base + res.url
            else -> "$base/${res.url}"
        }
        UpdateInfo(res.versionCode, res.versionName, url, res.changelog, res.force)
    }

    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(info.url).build()
                val response = com.family.guard.data.remote.NetworkModule.client.newCall(request).execute()
                if (!response.isSuccessful) return@runCatching null
                val body = response.body ?: return@runCatching null
                val total = body.contentLength()
                val file = File(context.cacheDir, "guard-update-${info.versionCode}.apk")
                body.byteStream().use { input ->
                    file.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var read: Int
                        var written = 0L
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            written += read
                            if (total > 0) onProgress((written * 100 / total).toInt())
                        }
                    }
                }
                file
            }.getOrNull()
        }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }
    }

    private fun currentVersionCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            info.longVersionCode.toInt()
        } else {
            @Suppress("DEPRECATION")
            info.versionCode
        }
    }.getOrDefault(0)
}
