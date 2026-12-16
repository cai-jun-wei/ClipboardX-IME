package com.kingzcheung.xime.clipboardx

import android.content.ClipboardManager as AndroidClipboardManager
import android.content.ContentProviderClient
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.kingzcheung.xime.BuildConfig
import com.kingzcheung.xime.clipboard.ClipboardManager
import com.kingzcheung.xime.clipboard.VerificationCodeSmsReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the bridge to the ClipboardX app stands; shown in 剪贴板同步 settings. */
enum class ClipboardXBridgeState {
    /** Not checked yet (keyboard not opened since start). */
    UNKNOWN,
    /** ClipboardX is not installed (or too old to have the bridge). */
    NOT_INSTALLED,
    /** Installed but this keyboard may not use the bridge: the two APKs are signed with different keys. */
    SIGNATURE_MISMATCH,
    /** Connected, but this keyboard is not the default input method, so ClipboardX refuses it. */
    NOT_DEFAULT_IME,
    /** Connected; ClipboardX is not paired with other devices yet. */
    CONNECTED_UNPAIRED,
    CONNECTED,
}

data class ClipboardXStatus(val state: ClipboardXBridgeState = ClipboardXBridgeState.UNKNOWN, val deviceName: String? = null,
    val appVersion: String? = null, val lastSyncAt: Long = 0)

/**
 * ClipboardX-IME fork: forwards this phone's clipboard to the ClipboardX app and mirrors ClipboardX's
 * recent history into the keyboard (the 「ClipboardX」 tab of the clipboard panel).
 *
 *  - Local copies: the default input method may read the clipboard in the background on Android 10+,
 *    so every copy is handed to ClipboardX (`push_local`), which saves and uploads it end-to-end encrypted.
 *  - Remote items: ClipboardX notifies [ClipboardXContract.RECENT_URI]; new items from other devices are
 *    added to the keyboard's history as received records (never written to the system clipboard).
 *
 * Everything fails silently: without ClipboardX, or with a different signing key, the tab stays hidden
 * and settings show why. No clipboard text is logged.
 */
object ClipboardXBridge {
    private const val TAG = "ClipboardXBridge"
    private const val PREFS = "clipboardx_bridge"
    private const val KEY_WATERMARK = "watermark"

    private val _status = MutableStateFlow(ClipboardXStatus())
    val status: StateFlow<ClipboardXStatus> = _status

    /** Texts of ClipboardX's recent history; the 「ClipboardX」 tab shows the keyboard's records among them. */
    @Volatile var texts: Set<String> = emptySet()
        private set

    /** Whether the 「ClipboardX」 tab is shown. */
    val available: Boolean get() = _status.value.state.let {
        it == ClipboardXBridgeState.CONNECTED || it == ClipboardXBridgeState.CONNECTED_UNPAIRED
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val refreshLock = Mutex()
    private val guard = ClipboardXEchoGuard()
    private lateinit var app: Context
    private var systemClipboard: AndroidClipboardManager? = null
    private var observer: ContentObserver? = null
    private var started = false
    private var refreshJob: Job? = null
    private var lastClipStamp = 0L

    private val clipListener = AndroidClipboardManager.OnPrimaryClipChangedListener { readAndForward() }

    fun start(context: Context) {
        if (started) return
        started = true
        app = context.applicationContext
        systemClipboard = (app.getSystemService(Context.CLIPBOARD_SERVICE) as? AndroidClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipListener)
        }
        registerObserver()
        scheduleRefresh(0)
    }

    fun stop() {
        if (!started) return
        started = false
        systemClipboard?.removePrimaryClipChangedListener(clipListener)
        systemClipboard = null
        observer?.let { runCatching { app.contentResolver.unregisterContentObserver(it) } }
        observer = null
        refreshJob?.cancel()
    }

    /** Keyboard shown: catch a copy the frozen process missed, retry the handshake, pull new items. */
    fun onKeyboardShown() {
        if (!started) return
        if (observer == null) registerObserver()
        readAndForward()
        scheduleRefresh(0)
    }

    private fun registerObserver() {
        if (!isInstalled()) return
        val o = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { scheduleRefresh(300) }
        }
        observer = runCatching {
            app.contentResolver.registerContentObserver(Uri.parse(ClipboardXContract.RECENT_URI), true, o); o
        }.getOrNull()
    }

    private fun isInstalled(): Boolean = runCatching {
        app.packageManager.getPackageInfo(ClipboardXContract.APP_PACKAGE, 0); true
    }.getOrDefault(false)

    private fun hasPermission(): Boolean =
        app.checkSelfPermission(ClipboardXContract.PERMISSION) == PackageManager.PERMISSION_GRANTED

    // ---------------- local → ClipboardX ----------------

    private fun readAndForward() {
        val cm = systemClipboard ?: return
        val text = try {
            val desc = cm.primaryClipDescription ?: return
            // Only look at the content when the copy is new (Android reports one copy several times).
            val stamp = desc.timestamp
            if (stamp != 0L && stamp == lastClipStamp) return
            if (isPrivate(desc)) { lastClipStamp = stamp; return }
            val clip = cm.primaryClip ?: return
            lastClipStamp = stamp
            if (clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        } catch (_: SecurityException) { return } // Not the default input method any more.
        if (!ClipboardXContract.bridgeable(text) || isPrivateText(text!!)) return
        val hash = ClipboardXContract.sha256Hex(text)
        if (!guard.shouldForward(hash, System.currentTimeMillis())) return
        scope.launch { push(text) }
    }

    /** The same privacy rules as CyIME's own clipboard sync: these copies stay on this phone. */
    private fun isPrivate(desc: android.content.ClipDescription): Boolean =
        desc.extras?.getBoolean("android.content.extra.IS_SENSITIVE", false) == true ||
            desc.label == VerificationCodeSmsReceiver.CLIP_LABEL ||
            // Received from a CyIME-paired device through CyIME's own sync: not this phone's copy.
            desc.label == ClipboardManager.RECEIVED_CLIP_LABEL ||
            // Written by ClipboardX itself (an item it received, or a copy from its history): it already has it.
            desc.label == ClipboardXContract.APP_CLIP_LABEL ||
            com.kingzcheung.xime.settings.IncognitoState.active ||
            com.kingzcheung.xime.settings.SettingsPreferences.isIncognito(app)

    private fun isPrivateText(text: String): Boolean = com.kingzcheung.xime.contacts.ContactSuggestions.isContactText(text)

    private suspend fun push(text: String) {
        val result = withClient { client ->
            client.call(ClipboardXContract.METHOD_PUSH_LOCAL, text, Bundle().apply {
                putLong(ClipboardXContract.EXTRA_TIMESTAMP, System.currentTimeMillis())
                putInt(ClipboardXContract.EXTRA_PROTOCOL, ClipboardXContract.PROTOCOL)
            })?.getString(ClipboardXContract.EXTRA_RESULT)
        }
        when (ClipboardXContract.parsePushResult(result)) {
            PushResult.NOT_DEFAULT_IME -> setState(ClipboardXBridgeState.NOT_DEFAULT_IME)
            else -> Unit
        }
    }

    // ---------------- ClipboardX → keyboard ----------------

    private fun scheduleRefresh(delayMs: Long) {
        if (!started) return
        refreshJob?.cancel()
        refreshJob = scope.launch {
            if (delayMs > 0) delay(delayMs)
            refreshLock.withLock { refresh() }
        }
    }

    /** Settings screen: work out the bridge state now, even if the keyboard has not run in this process. */
    suspend fun probe(context: Context): ClipboardXStatus {
        if (!::app.isInitialized) app = context.applicationContext
        refreshLock.withLock { handshake() }
        return _status.value
    }

    /** Checks install, permission and the handshake; false when the bridge cannot be used now. */
    private fun handshake(): Boolean {
        if (!isInstalled()) { texts = emptySet(); setState(ClipboardXBridgeState.NOT_INSTALLED); return false }
        if (!hasPermission()) { texts = emptySet(); setState(ClipboardXBridgeState.SIGNATURE_MISMATCH); return false }
        val hello = withClient { client ->
            client.call(ClipboardXContract.METHOD_HELLO, null, Bundle().apply {
                putInt(ClipboardXContract.EXTRA_PROTOCOL, ClipboardXContract.PROTOCOL)
                putString(ClipboardXContract.EXTRA_CLIENT_VERSION, BuildConfig.VERSION_NAME)
            })
        } ?: return false
        if (hello.getString(ClipboardXContract.EXTRA_RESULT) == PushResult.NOT_DEFAULT_IME.wire) {
            texts = emptySet(); setState(ClipboardXBridgeState.NOT_DEFAULT_IME); return false
        }
        val paired = hello.getBoolean(ClipboardXContract.EXTRA_PAIRED, false)
        _status.value = ClipboardXStatus(if (paired) ClipboardXBridgeState.CONNECTED else ClipboardXBridgeState.CONNECTED_UNPAIRED,
            hello.getString(ClipboardXContract.EXTRA_DEVICE_NAME), hello.getString(ClipboardXContract.EXTRA_APP_VERSION),
            _status.value.lastSyncAt)
        return true
    }

    private fun refresh() {
        if (!handshake()) return
        if (observer == null) registerObserver()
        val items = withClient { client -> queryRecent(client) } ?: return
        texts = items.mapTo(HashSet()) { it.text }
        val now = System.currentTimeMillis()
        items.filter { it.remote }.forEach { guard.noteReceived(it.hash, it.timestamp.coerceAtMost(now)) }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val plan = planClipboardXImport(items, prefs.getLong(KEY_WATERMARK, -1L), now)
        if (plan.items.isNotEmpty()) {
            val manager = ClipboardManager.getInstance(app)
            // Mark first, so the keyboard's own clipboard listener never forwards these back.
            plan.items.forEach { guard.noteReceived(it.hash, now) }
            plan.items.forEach { manager.addItem(it.text, fromDevice = true, at = it.timestamp.coerceAtMost(now)) }
        }
        prefs.edit().putLong(KEY_WATERMARK, plan.watermark).apply()
        _status.value = _status.value.copy(lastSyncAt = now)
    }

    private fun queryRecent(client: ContentProviderClient): List<ClipboardXItem> {
        val cursor = client.query(Uri.parse(ClipboardXContract.recentUri()), ClipboardXContract.COLUMNS, null, null, null)
            ?: return emptyList()
        return cursor.use { c ->
            val index = ClipboardXContract.COLUMNS.associateWith { c.getColumnIndex(it) }
            buildList {
                while (c.moveToNext()) {
                    ClipboardXContract.parseRow { name ->
                        val i = index[name] ?: -1
                        when {
                            i < 0 || c.isNull(i) -> null
                            name == ClipboardXContract.COL_TEXT || name == ClipboardXContract.COL_SOURCE ||
                                name == ClipboardXContract.COL_HASH -> c.getString(i)
                            else -> c.getLong(i)
                        }
                    }?.let(::add)
                }
            }.let(ClipboardXContract::normalize)
        }
    }

    /** Runs [block] against ClipboardX's provider; null (and the state updated) when it cannot be reached. */
    private inline fun <T> withClient(block: (ContentProviderClient) -> T?): T? {
        val client = try {
            app.contentResolver.acquireUnstableContentProviderClient(ClipboardXContract.AUTHORITY)
        } catch (_: SecurityException) {
            setState(ClipboardXBridgeState.SIGNATURE_MISMATCH); return null
        } ?: run { setState(ClipboardXBridgeState.NOT_INSTALLED); return null }
        return try {
            block(client)
        } catch (_: SecurityException) {
            setState(ClipboardXBridgeState.SIGNATURE_MISMATCH); null
        } catch (e: Exception) {
            // The ClipboardX process died or was updated mid-call; the next keyboard open retries.
            Log.w(TAG, "ClipboardX call failed (${e.javaClass.simpleName})"); null
        } finally {
            client.close()
        }
    }

    private fun setState(state: ClipboardXBridgeState) {
        if (_status.value.state != state) _status.value = _status.value.copy(state = state)
    }
}
