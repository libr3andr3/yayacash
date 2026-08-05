package com.yayacash.engine.updates

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.FileProvider
import com.yayacash.engine.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Official update channel: fetches https://yaya.cash/updates/latest.json,
 * compares versionCode, and (optionally) downloads + installs the signed APK
 * after verifying its SHA-256 against the manifest.
 */
@Singleton
class UpdateChecker @Inject constructor() {

    companion object {
        private const val TAG = "UpdateChecker"
        const val MANIFEST_URL = "https://yaya.cash/updates/latest.json"
        private const val APK_FILENAME = "yayacash-update.apk"
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    data class UpdateInfo(
        val available: Boolean,
        val latestVersionCode: Int,
        val latestVersionName: String,
        val url: String,
        val sha256: String,
        val notes: List<String>,
    )

    /** Fetch manifest and decide if a newer version exists. Null on network/parse error. */
    suspend fun checkForUpdate(): UpdateInfo? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(MANIFEST_URL).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(TAG, "Manifest HTTP ${resp.code}")
                    return@withContext null
                }
                val raw = resp.body?.string() ?: return@withContext null
                val manifest = UpdateManifestParser.parse(raw)
                val rel = manifest.latest
                val newer = rel.versionCode > BuildConfig.VERSION_CODE
                Log.i(
                    TAG,
                    "check: local=${BuildConfig.VERSION_CODE} " +
                        "remote=${rel.versionCode} (${rel.versionName}) newer=$newer"
                )
                UpdateInfo(
                    available = newer,
                    latestVersionCode = rel.versionCode,
                    latestVersionName = rel.versionName,
                    url = rel.url,
                    sha256 = rel.sha256,
                    notes = rel.releaseNotes,
                )
            }
        } catch (e: Exception) {
            Log.e(TAG, "check failed", e)
            null
        }
    }

    /**
     * Download the APK, verify SHA-256 from the manifest, then hand it to the
     * system installer via FileProvider. Returns the installed intent.
     */
    suspend fun downloadAndInstall(
        context: Context,
        info: UpdateInfo,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val target = File(context.cacheDir, APK_FILENAME)
            val req = Request.Builder().url(info.url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.e(TAG, "APK download HTTP ${resp.code}")
                    return@withContext false
                }
                val body = resp.body ?: return@withContext false
                val total = body.contentLength()
                val input = body.byteStream()
                val output = target.outputStream()
                val buffer = ByteArray(64 * 1024)
                var read: Int
                var done = 0L
                while (input.read(buffer).also { read = it } != -1) {
                    output.write(buffer, 0, read)
                    done += read
                    if (total > 0 && done % (1024 * 256) == 0L) {
                        onProgress(done, total)
                    }
                }
                output.flush()
                output.close()
                input.close()
            }

            // Verify integrity before install.
            val digest = target.inputStream().use { ins ->
                val md = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(64 * 1024)
                var n: Int
                while (ins.read(buf).also { n = it } != -1) md.update(buf, 0, n)
                md.digest().joinToString("") { "%02x".format(it) }
            }
            if (!digest.equals(info.sha256, ignoreCase = true)) {
                Log.e(TAG, "SHA-256 MISMATCH: got=$digest expected=${info.sha256}")
                target.delete()
                return@withContext false
            }
            Log.i(TAG, "SHA-256 verified, launching installer")

            val uri = FileProvider.getUriForFile(context, "${BuildConfig.APPLICATION_ID}.fileprovider", target)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.e(TAG, "install flow failed", e)
            false
        }
    }

    /** Direct link for "open in browser" fallback. */
    fun apkUri(): Uri = Uri.parse(MANIFEST_URL.replace("latest.json", "yayacash-1.1.0.apk"))
}
