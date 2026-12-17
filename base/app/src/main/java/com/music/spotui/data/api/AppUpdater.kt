package com.music.spotui.data.api

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.format.Formatter
import app.myspoti.engine.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Downloads a release's APK and installs it over this app with Android's package
 * installer: the system asks the user to confirm, nothing opens in a browser.
 * The APK is signed with the same key as the installed app, or Android refuses it.
 */
object AppUpdater {
    enum class Problem { NETWORK, STORAGE, INTEGRITY, INSTALLER, UNKNOWN }
    sealed interface State {
        data object Idle : State
        data object Connecting : State
        data object ConnectingFull : State
        /** The smaller route failed; a metered full APK needs a deliberate choice. */
        data class ConfirmFull(val bytes: Long, val spaceWasShort: Boolean) : State
        data class Downloading(val downloaded: Long, val total: Long, val fullFallback: Boolean = false) : State {
            val progress: Float get() = if (total > 0) (downloaded.toDouble() / total).toFloat().coerceIn(0f, 1f) else -1f
        }
        data object Verifying : State
        /** Handed to the system installer, waiting for the user's confirmation. */
        data object Installing : State
        /** Android needs "Install unknown apps" allowed for Myspoti first. */
        data object NeedsPermission : State
        data object Pausing : State
        data object Paused : State
        data object Ready : State
        // Preserve the old constructor without ever rendering a platform exception or URL.
        data class Failed(val message: String = "", val problem: Problem = Problem.UNKNOWN) : State

        val transferring: Boolean get() = this is Downloading || this == Connecting || this == ConnectingFull
        val canHide: Boolean get() = transferring || this == Verifying

        val busy: Boolean get() = canHide || this == Pausing || this == Installing
        val indicator: Float? get() = when (this) {
            is Downloading -> progress
            Connecting, ConnectingFull, Verifying -> -1f
            else -> null
        }
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state

    private const val ACTION = "app.myspoti.UPDATE_STATUS"
    private val http by lazy {
        app.myspoti.host.android.SharedHttp.base.newBuilder().followSslRedirects(false)
            .connectTimeout(20, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    }

    /** Android lets this app install packages (the "Install unknown apps" switch). */
    fun canInstall(context: Context): Boolean = context.packageManager.canRequestPackageInstalls()

    /** The system page with Myspoti's "Install unknown apps" switch. */
    fun openInstallSettings(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { _state.value = State.Failed(problem = Problem.INSTALLER) }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val downloads by lazy { UpdateDownload(http) }
    private val transfer by lazy { UpdateTransfer(downloads) }

    private fun baseOf(context: Context): File? = context.applicationInfo.let { info ->
        info.sourceDir?.takeIf { info.splitSourceDirs.isNullOrEmpty() }?.let(::File)
    }

    internal suspend fun preview(context: Context, release: UpdateChecker.Release): UpdateTransfer.Plan =
        withContext(Dispatchers.IO) {
            transfer.plan(File(context.cacheDir, "updates"), release, baseOf(context),
                forceFull = approvedFull == release, check = { coroutineContext.ensureActive() })
        }

    internal fun metered(context: Context): Boolean = runCatching {
        context.getSystemService(android.net.ConnectivityManager::class.java)?.isActiveNetworkMetered != false
    }.getOrDefault(true)

    internal fun planText(context: Context, plan: UpdateTransfer.Plan, metered: Boolean): List<String> {
        val estimated = if (plan.bytes > 0) context.getString(when (plan.route) {
            UpdateTransfer.Route.PATCH -> R.string.update_plan_patch
            UpdateTransfer.Route.COMPRESSED -> R.string.update_plan_compressed
            UpdateTransfer.Route.FULL -> R.string.update_plan_full
        }, Formatter.formatShortFileSize(context, plan.bytes)) else context.getString(R.string.update_plan_unknown)
        return buildList {
            add(if (plan.resumed) context.getString(R.string.update_plan_resume_hint, estimated) else estimated)
            if (plan.neededSpace > 0L) add(context.getString(
                if (plan.available != null && plan.neededSpace > plan.available) R.string.update_plan_space_short else R.string.update_plan_space,
                Formatter.formatShortFileSize(context, plan.neededSpace),
            ))
            if (plan.route != UpdateTransfer.Route.FULL) add(context.getString(
                if (metered) R.string.update_plan_fallback_metered else R.string.update_plan_fallback,
                Formatter.formatShortFileSize(context, plan.fullBytes),
            ))
            else if (metered) add(context.getString(R.string.update_plan_metered))
        }
    }

    /** Consent is bound to the exact asset requested, including across install permission settings. */
    @Volatile private var approvedFull: UpdateChecker.Release? = null

    // One transfer at a time. Keep Pausing busy until the old call has closed its file:
    // a quick resume must never create a second writer to the same partial.
    @Volatile private var pauseRequested = false
    private var activeCall: Call? = null
    @Volatile var hidden = false
        private set
    private var resumable = false
    @Volatile var currentRelease: UpdateChecker.Release? = null
        private set

    @Synchronized fun hide(): Boolean {
        if (!_state.value.canHide) return false
        hidden = true
        return true
    }

    @Synchronized fun pause() {
        if (!_state.value.transferring || !resumable) return
        pauseRequested = true
        _state.value = State.Pausing
        activeCall?.cancel()
    }

    @Synchronized private fun progress(next: State) {
        if (pauseRequested) throw java.io.InterruptedIOException("Paused")
        _state.value = next
    }

    @Synchronized private fun watch(call: Call) {
        if (pauseRequested) throw java.io.InterruptedIOException("Paused")
        activeCall = call
    }

    /** Hiding the transfer is not permission to launch an installer from the background. */
    @Synchronized private fun beginInstall(): Boolean {
        if (hidden) return false
        _state.value = State.Installing
        return true
    }

    /** The update lives outside the prompt's composition, so rotation or closing About won't cancel it. */
    @Synchronized
    fun update(context: Context, release: UpdateChecker.Release) {
        if (_state.value.busy) return
        val app = context.applicationContext
        if (_state.value is State.ConfirmFull && currentRelease == release) approvedFull = release
        val forceFull = approvedFull == release
        if (!forceFull) approvedFull = null
        currentRelease = release
        if (!canInstall(app)) { _state.value = State.NeedsPermission; return }
        resumable = UpdateDownload.resumable(release)
        hidden = false
        pauseRequested = false
        _state.value = if (forceFull) State.ConnectingFull else State.Connecting
        scope.launch {
            val directory = File(app.cacheDir, "updates")
            val apk = downloads.fileFor(directory, release)
            var verifiedTransfer = false
            var outcome: State? = null
            try {
                withContext(Dispatchers.IO) {
                    // The OS accepted this package/signature at install; only the byte-exact
                    // monolithic APK can be a patch base, never another package or a split.
                    var usingFallback = forceFull
                    transfer.prepare(
                        directory, release, baseOf(app),
                        connecting = { progress(if (usingFallback) State.ConnectingFull else State.Connecting) },
                        downloading = { bytes, total -> progress(State.Downloading(bytes, total, usingFallback)) },
                        verifying = { progress(State.Verifying) },
                        onCall = ::watch,
                        check = {
                            coroutineContext.ensureActive()
                            if (pauseRequested) throw java.io.InterruptedIOException("Paused")
                        },
                        forceFull = forceFull,
                        beforeFallback = { reason ->
                            if (metered(app)) throw UpdateTransfer.FullDownloadApproval(reason)
                            usingFallback = true
                            progress(State.ConnectingFull)
                        },
                    )
                }
                verifiedTransfer = true
                verify(app, apk, release.version.takeIf { UpdatePayloads.usable(release).isNotEmpty() })
                if (beginInstall()) install(app, apk)
                else outcome = State.Ready
            } catch (e: kotlinx.coroutines.CancellationException) {
                outcome = State.Idle
                throw e
            } catch (e: UpdateTransfer.FullDownloadApproval) {
                outcome = if (pauseRequested) State.Paused else State.ConfirmFull(
                    release.apkBytes, e.reason == UpdateTransfer.Fallback.STORAGE,
                )
            } catch (e: Exception) {
                outcome = if (pauseRequested) State.Paused else State.Failed(problem = when {
                    e is UpdateDownload.InvalidDownload -> Problem.INTEGRITY
                    e is UpdateTransfer.NotEnoughStorage || e is java.io.IOException && e.message?.contains("ENOSPC") == true -> Problem.STORAGE
                    _state.value == State.Installing -> Problem.INSTALLER
                    verifiedTransfer -> Problem.INTEGRITY
                    e is java.io.IOException -> Problem.NETWORK
                    else -> Problem.UNKNOWN
                })
            } finally {
                // PackageInstaller holds its own copy, and rejected complete files must not
                // be resumed. An interrupted transfer can keep only its digest-bound partial.
                if (verifiedTransfer && outcome != State.Ready) withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                    downloads.forget(apk)
                }
                synchronized(AppUpdater) {
                    activeCall = null
                    outcome?.let { _state.value = it }
                }
            }
        }
    }

    @Synchronized fun reset() {
        if (!_state.value.busy) {
            hidden = false
            currentRelease = null
            approvedFull = null
            _state.value = State.Idle
        }
    }

    fun statusText(context: Context, state: State): String? = when (state) {
        State.Idle -> null
        State.Connecting -> context.getString(R.string.update_connecting)
        State.ConnectingFull -> context.getString(R.string.update_connecting_full)
        is State.ConfirmFull -> context.getString(
            if (state.spaceWasShort) R.string.update_full_approval_space else R.string.update_full_approval,
            Formatter.formatShortFileSize(context, state.bytes),
        )
        is State.Downloading -> {
            val downloaded = Formatter.formatShortFileSize(context, state.downloaded)
            val count = if (state.total > 0) context.getString(R.string.update_download_amount,
                downloaded, Formatter.formatShortFileSize(context, state.total))
            else context.getString(R.string.update_download_unknown, downloaded)
            if (state.fullFallback) context.getString(R.string.update_download_full_amount, count) else count
        }
        State.Verifying -> context.getString(R.string.update_verifying)
        State.Installing -> context.getString(R.string.update_installing)
        State.NeedsPermission -> context.getString(R.string.update_needs_permission)
        State.Pausing -> context.getString(R.string.updater_pausing)
        State.Paused -> context.getString(R.string.updater_paused)
        State.Ready -> context.getString(R.string.updater_ready)
        is State.Failed -> context.getString(when (state.problem) {
            Problem.NETWORK -> R.string.updater_network
            Problem.STORAGE -> R.string.updater_storage
            Problem.INTEGRITY -> R.string.updater_integrity
            Problem.INSTALLER -> R.string.updater_installer
            Problem.UNKNOWN -> R.string.spotless_update_failed
        })
    }

    /**
     * The downloaded APK is this app, newer, and signed with the same key as the installed copy. Android checks the
     * key too, but only after the user confirms; this stops a wrong file before the install dialog appears.
     */
    private suspend fun verify(context: Context, apk: File, expectedVersion: String?) = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(apk.path, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw java.io.IOException("the download is not an app")
        if (info.packageName != context.packageName) throw java.io.IOException("the download is another app (${info.packageName})")
        val installed = pm.getPackageInfo(context.packageName, 0)
        if (expectedVersion != null && info.versionName != expectedVersion)
            throw java.io.IOException("The download is not the offered version")
        if (info.longVersionCode <= installed.longVersionCode) throw java.io.IOException("the download is not newer than this version")
        val signers = info.signingInfo?.apkContentsSigners.orEmpty()
        if (signers.isEmpty() || signers.any { !pm.hasSigningCertificate(context.packageName, it.toByteArray(), android.content.pm.PackageManager.CERT_INPUT_RAW_X509) })
            throw java.io.IOException("the download is not signed with this app's key")
    }

    /** Streams the APK into an installer session; [StatusReceiver] gets the outcome. */
    private suspend fun install(context: Context, apk: File) = withContext(Dispatchers.IO) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // A smaller network transfer never gives permission to install automatically.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        var committed = false
        try {
            installer.openSession(id).use { session ->
                session.openWrite("myspoti.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val callback = PendingIntent.getBroadcast(
                    context, id,
                    Intent(ACTION).setPackage(context.packageName).setClass(context, StatusReceiver::class.java),
                    // Mutable: the installer adds the status extras.
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
                )
                session.commit(callback.intentSender)
                committed = true
            }
        } finally {
            // A session that never reached the commit would stay open, holding a copy of the APK.
            if (!committed) runCatching { installer.abandonSession(id) }
        }
    }

    /** The installer's answer: ask the user to confirm, or report the failure. */
    class StatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                        else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                    if (confirm == null || runCatching {
                        context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.isFailure) _state.value = State.Failed(problem = Problem.INSTALLER)
                }
                // On success this process is replaced by the new version.
                PackageInstaller.STATUS_SUCCESS -> _state.value = State.Idle
                PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = State.Idle
                else -> _state.value = State.Failed(problem = when (status) {
                    PackageInstaller.STATUS_FAILURE_STORAGE -> Problem.STORAGE
                    PackageInstaller.STATUS_FAILURE_INVALID, PackageInstaller.STATUS_FAILURE_CONFLICT,
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> Problem.INTEGRITY
                    else -> Problem.INSTALLER
                })
            }
        }
    }
}
