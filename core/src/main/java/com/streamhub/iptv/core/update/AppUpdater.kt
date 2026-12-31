package com.streamhub.iptv.core.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import com.streamhub.iptv.core.BuildConfig
import com.streamhub.iptv.core.data.Graph
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Versão publicada numa Release do GitHub com o APK deste aparelho (TV ou celular). */
data class AppRelease(val version: String, val notes: String, val apkUrl: String, val size: Long)

/**
 * Atualização do próprio app: ao abrir, procura nas Releases do GitHub uma versão mais nova que tenha o APK deste
 * aparelho, baixa em segundo plano e pergunta se instala. Só aceita APK do mesmo app, mais novo e com a mesma assinatura.
 */
class AppUpdater(private val context: Context, private val http: OkHttpClient, private val scope: CoroutineScope) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Downloading(val release: AppRelease, val progress: Float) : State
        /** Baixada e conferida: falta a pessoa confirmar. */
        data class Ready(val release: AppRelease, val file: File, val asked: Boolean = false) : State
        /** Falta permitir "instalar apps desconhecidos" para este app. */
        data class NeedsPermission(val ready: Ready) : State
        data class Installing(val ready: Ready) : State
        data class Failed(val message: String) : State
    }

    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val dir = File(context.cacheDir, "updates")
    private val flavor = if (context.packageName.endsWith(".tv")) "TV" else "Celular"
    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state
    val version: String = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    private val busy get() = _state.value.let { it is State.Checking || it is State.Downloading || it is State.Ready || it is State.Installing || it is State.NeedsPermission }

    /** Ao abrir o app: no máximo uma consulta por hora. */
    fun checkOnStart() {
        if (System.currentTimeMillis() - prefs.getLong("last_check", 0) >= 3_600_000L) check(manual = false)
    }

    fun check(manual: Boolean = true) {
        if (busy) return
        _state.value = State.Checking
        scope.launch {
            try {
                dir.mkdirs()
                val release = latest()
                prefs.edit().putLong("last_check", System.currentTimeMillis()).apply()
                if (release == null || !isNewer(release.version, version)) {
                    dir.listFiles()?.forEach { it.delete() }
                    _state.value = State.UpToDate
                    return@launch
                }
                val file = File(dir, "${release.version}.apk")
                dir.listFiles()?.filter { it != file }?.forEach { it.delete() }
                if (!file.isFile || (release.size > 0 && file.length() != release.size)) download(release, file)
                try { verify(file) } catch (e: Exception) { file.delete(); throw e }
                _state.value = State.Ready(release, file)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w(TAG, "Falha ao procurar atualização", e)
                _state.value = if (manual) State.Failed("Não foi possível atualizar: ${e.message ?: e.javaClass.simpleName}") else State.Idle
            }
        }
    }

    /** "Depois": não pergunta de novo até o app ser reaberto (continua disponível nos ajustes). */
    fun later() {
        val s = _state.value
        val ready = s as? State.Ready ?: (s as? State.NeedsPermission)?.ready ?: return
        _state.value = ready.copy(asked = true)
    }

    fun install() {
        val s = _state.value
        val ready = s as? State.Ready ?: (s as? State.NeedsPermission)?.ready ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = State.NeedsPermission(ready)
            return
        }
        _state.value = State.Installing(ready)
        scope.launch {
            try { commit(ready.file) } catch (e: Exception) {
                Log.w(TAG, "Falha ao instalar", e)
                _state.value = State.Failed("A instalação falhou: ${e.message ?: e.javaClass.simpleName}")
            }
        }
    }

    /** Voltou da tela de permissão do sistema: se foi liberada, segue com a instalação. */
    fun onResume() {
        if (_state.value is State.NeedsPermission && (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls())) install()
    }

    /** Tela do sistema que libera a instalação (algumas TVs não têm a do app: abre a geral). */
    fun openPermission() {
        val tries = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) add(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            add(Intent(Settings.ACTION_SECURITY_SETTINGS))
            add(Intent(Settings.ACTION_SETTINGS))
        }
        for (i in tries) if (runCatching { context.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return
    }

    // ---------- GitHub ----------

    private fun get(url: String, accept: String): Response {
        val res = http.newCall(Request.Builder().url(url).header("Accept", accept).cacheControl(CacheControl.FORCE_NETWORK).build()).execute()
        if (!res.isSuccessful) { res.close(); throw IOException("o GitHub respondeu ${res.code}") }
        return res
    }

    /** A API limita 60 consultas por hora por rede; se recusar, o feed público de releases serve. */
    private fun latest(): AppRelease? = try {
        fromApi(get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases?per_page=15", "application/vnd.github+json").use { it.body!!.string() }, flavor)
    } catch (e: Exception) {
        Log.w(TAG, "API do GitHub falhou; usando o feed", e)
        fromFeed(get("https://github.com/${BuildConfig.UPDATE_REPO}/releases.atom", "application/atom+xml").use { it.body!!.string() }, BuildConfig.UPDATE_REPO, flavor)
    }

    private fun download(release: AppRelease, file: File) {
        val tmp = File(dir, file.name + ".part")
        _state.value = State.Downloading(release, 0f)
        get(release.apkUrl, "*/*").use { res ->
            val total = res.body!!.contentLength().takeIf { it > 0 } ?: release.size
            var done = 0L
            res.body!!.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) _state.value = State.Downloading(release, (done.toFloat() / total).coerceIn(0f, 1f))
                    }
                }
            }
        }
        if (!tmp.renameTo(file)) throw IOException("não foi possível salvar o arquivo baixado")
    }

    // ---------- conferência e instalação ----------

    private fun verify(file: File) {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.absolutePath, signingFlags()) ?: throw IOException("o arquivo baixado não é um APK válido")
        val current = pm.getPackageInfo(context.packageName, signingFlags())
        if (info.packageName != context.packageName) throw IOException("o APK da release é de outro app")
        if (code(info) <= code(current)) throw IOException("o APK da release não é mais novo que o instalado")
        val mine = signatures(current)
        if (signatures(info).none { it in mine }) throw IOException("o APK da release foi assinado com outra chave")
    }

    private fun commit(file: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            file.inputStream().use { input -> session.openWrite("app.apk", 0, file.length()).use { out -> input.copyTo(out); session.fsync(out) } }
            val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            session.commit(PendingIntent.getBroadcast(context, id, intent, flags).intentSender)
        }
    }

    internal fun onStatus(status: Int, message: String?, confirm: Intent?) {
        val ready = (_state.value as? State.Installing)?.ready
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> confirm?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> _state.value = State.Idle
            PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = ready?.copy(asked = true) ?: State.Idle
            else -> _state.value = State.Failed("A instalação falhou: ${message ?: "erro $status"}")
        }
    }

    @Suppress("DEPRECATION")
    private fun signingFlags() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun code(i: PackageInfo) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) i.longVersionCode else i.versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun signatures(i: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) i.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory } else i.signatures
        return sigs.orEmpty().map { s -> MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
    }

    companion object {
        private const val TAG = "AppUpdater"

        /** "v1.3", "android-v1.3.1" → "1.3" / "1.3.1". */
        internal fun versionOf(text: String) = Regex("\\d+(?:\\.\\d+)+").find(text)?.value ?: Regex("\\d+").find(text)?.value ?: ""

        internal fun compare(a: String, b: String): Int {
            val x = a.split('.').map { it.toIntOrNull() ?: 0 }
            val y = b.split('.').map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 }).let { if (it != 0) return it }
            return 0
        }

        internal fun isNewer(candidate: String, current: String) = candidate.isNotBlank() && compare(versionOf(candidate), versionOf(current)) > 0

        /** A release mais nova (sem rascunhos nem pré-lançamentos) com o APK do aparelho: "StreamHubIPTV-TV-1.3.apk" ou "StreamHubIPTV-Celular-1.3.apk". */
        internal fun fromApi(json: String, flavor: String): AppRelease? {
            val arr = JSONArray(json)
            return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }.mapNotNull { r ->
                val assets = r.optJSONArray("assets") ?: return@mapNotNull null
                val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                    .firstOrNull { a -> a.optString("name").let { it.endsWith(".apk", true) && it.contains("-$flavor", true) } } ?: return@mapNotNull null
                val v = versionOf(r.optString("tag_name")).ifBlank { return@mapNotNull null }
                AppRelease(v, r.optString("body").trim(), apk.optString("browser_download_url"), apk.optLong("size"))
            }.maxWithOrNull { a, b -> compare(a.version, b.version) }
        }

        /** O feed não lista os arquivos: usa o nome padrão do APK. */
        internal fun fromFeed(xml: String, repo: String, flavor: String): AppRelease? =
            Regex("/releases/tag/([^\"<&]+)\"").findAll(xml).map { it.groupValues[1] }.distinct().mapNotNull { tag ->
                versionOf(tag).ifBlank { null }?.let { AppRelease(it, "", "https://github.com/$repo/releases/download/$tag/StreamHubIPTV-$flavor-$it.apk", 0) }
            }.maxWithOrNull { a, b -> compare(a.version, b.version) }
    }
}

/** Resultado da sessão do instalador do sistema. */
class InstallReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java) else intent.getParcelableExtra(Intent.EXTRA_INTENT)
        Graph.repo(context).updater.onStatus(intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE), intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm)
    }
}
