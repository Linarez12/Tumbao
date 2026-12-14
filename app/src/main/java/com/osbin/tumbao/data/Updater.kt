package com.osbin.tumbao.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/** Una versión publicada en GitHub Releases. */
data class AppRelease(
    val version: String, val name: String, val notes: String, val publishedAt: String,
    val pageUrl: String, val apkUrl: String, val apkName: String, val apkSize: Long,
)

/**
 * Actualizaciones desde GitHub: al abrir la app revisa la última Release del repositorio;
 * si es más nueva que la instalada, avisa con las novedades y deja descargar e instalar ahí mismo.
 */
object Updater {
    const val REPO = "Linarez12/Tumbao"
    const val RELEASES = "https://github.com/$REPO/releases"

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data class UpToDate(val version: String) : State
        data class Available(val release: AppRelease) : State
        data class Downloading(val release: AppRelease, val progress: Float) : State
        data class Ready(val release: AppRelease, val file: File) : State
        data class Error(val message: String, val release: AppRelease? = null) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    /** Si el aviso está abierto (al detectar una nueva se abre solo). */
    val showDialog = MutableStateFlow(false)

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("updater", Context.MODE_PRIVATE)
    fun autoCheck(ctx: Context) = prefs(ctx).getBoolean("auto", true)
    fun setAutoCheck(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("auto", v).apply()

    fun installedVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** "0.10.1" > "0.9.12": compara número por número. */
    fun isNewer(remote: String, local: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val a = parts(remote); val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** El APK que le toca a este teléfono (arm64 casi siempre). */
    fun pickAsset(names: List<String>): String? {
        val abi = runCatching { Build.SUPPORTED_ABIS.firstOrNull() }.getOrNull().orEmpty()
        val want = if (abi.contains("arm64")) "arm64" else if (abi.contains("armeabi")) "armv7" else "arm64"
        return names.firstOrNull { it.endsWith(".apk") && it.contains(want) } ?: names.firstOrNull { it.endsWith(".apk") }
    }

    fun parse(json: String): AppRelease? {
        val o = JSONObject(json)
        val tag = o.optString("tag_name").ifBlank { return null }
        val assets = o.optJSONArray("assets") ?: return null
        val list = (0 until assets.length()).map { assets.getJSONObject(it) }
        val name = pickAsset(list.map { it.optString("name") }) ?: return null
        val a = list.first { it.optString("name") == name }
        return AppRelease(
            version = tag.removePrefix("v"), name = o.optString("name").ifBlank { tag },
            notes = o.optString("body").trim(), publishedAt = o.optString("published_at").take(10),
            pageUrl = o.optString("html_url"), apkUrl = a.optString("browser_download_url"),
            apkName = name, apkSize = a.optLong("size"),
        )
    }

    /** [manual] = el usuario tocó "Buscar actualizaciones": muestra el resultado aunque no haya nada nuevo. */
    suspend fun check(ctx: Context, http: OkHttpClient, manual: Boolean = false) {
        val p = prefs(ctx)
        if (!manual) {
            if (!autoCheck(ctx)) return
            if (System.currentTimeMillis() - p.getLong("last", 0) < 6 * 60 * 60_000L) return
        }
        _state.value = State.Checking
        val r = withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(Request.Builder().url("https://api.github.com/repos/$REPO/releases/latest")
                    .header("Accept", "application/vnd.github+json").build()).execute().use { res ->
                    if (res.code == 404) null else if (!res.isSuccessful) error("GitHub respondió ${res.code}") else parse(res.body!!.string())
                }
            }
        }
        p.edit().putLong("last", System.currentTimeMillis()).apply()
        r.onFailure { _state.value = State.Error("No pude revisar actualizaciones: ${it.message}"); if (manual) showDialog.value = true }
        r.onSuccess { rel ->
            val local = installedVersion(ctx)
            when {
                rel == null || !isNewer(rel.version, local) -> { _state.value = State.UpToDate(local); if (manual) showDialog.value = true }
                // "Omitir esta versión": no vuelve a molestar sola con ésta
                !manual && p.getString("skip", null) == rel.version -> _state.value = State.Available(rel)
                else -> { _state.value = State.Available(rel); showDialog.value = true }
            }
        }
    }

    fun skip(ctx: Context, version: String) { prefs(ctx).edit().putString("skip", version).apply(); showDialog.value = false }

    private fun dir(ctx: Context) = File(ctx.cacheDir, "updates").apply { mkdirs() }

    /** Descarga el APK con progreso y lo deja listo para instalar. */
    suspend fun download(ctx: Context, http: OkHttpClient, rel: AppRelease) {
        _state.value = State.Downloading(rel, 0f)
        val r = withContext(Dispatchers.IO) {
            runCatching {
                dir(ctx).listFiles()?.forEach { it.delete() }
                val out = File(dir(ctx), rel.apkName)
                val tmp = File(dir(ctx), rel.apkName + ".part")
                http.newCall(Request.Builder().url(rel.apkUrl).build()).execute().use { res ->
                    if (!res.isSuccessful) error("Descarga falló (${res.code})")
                    val body = res.body!!
                    val total = body.contentLength().takeIf { it > 0 } ?: rel.apkSize
                    body.byteStream().use { input ->
                        tmp.outputStream().use { o ->
                            val buf = ByteArray(64 * 1024); var done = 0L; var last = 0L
                            while (true) {
                                val n = input.read(buf); if (n < 0) break
                                o.write(buf, 0, n); done += n
                                if (done - last > 256 * 1024) { last = done; _state.value = State.Downloading(rel, if (total > 0) done.toFloat() / total else 0f) }
                            }
                        }
                    }
                    if (total > 0 && tmp.length() != total) error("La descarga quedó incompleta")
                }
                tmp.renameTo(out); out
            }
        }
        r.onSuccess { _state.value = State.Ready(rel, it); install(ctx, it) }
            .onFailure { _state.value = State.Error(it.message ?: "No se pudo descargar", rel) }
    }

    /** ¿Puede Tumbao instalar apps? (Android 8+ lo pide una vez). */
    fun canInstall(ctx: Context) = Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun askInstallPermission(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun install(ctx: Context, file: File) {
        if (!canInstall(ctx)) { askInstallPermission(ctx); return }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun openInBrowser(ctx: Context, url: String) =
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
