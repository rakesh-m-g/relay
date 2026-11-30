package com.dote.relay.data

import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.AuthorizationState
import dev.g000sha256.tdl.dto.AuthorizationStateClosed
import dev.g000sha256.tdl.dto.AuthorizationStateClosing
import dev.g000sha256.tdl.dto.AuthorizationStateLoggingOut
import dev.g000sha256.tdl.dto.AuthorizationStateReady
import dev.g000sha256.tdl.dto.AuthorizationStateWaitCode
import dev.g000sha256.tdl.dto.AuthorizationStateWaitEmailAddress
import dev.g000sha256.tdl.dto.AuthorizationStateWaitEmailCode
import dev.g000sha256.tdl.dto.AuthorizationStateWaitOtherDeviceConfirmation
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPassword
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPhoneNumber
import dev.g000sha256.tdl.dto.AuthorizationStateWaitPremiumPurchase
import dev.g000sha256.tdl.dto.AuthorizationStateWaitRegistration
import dev.g000sha256.tdl.dto.AuthorizationStateWaitTdlibParameters
import kotlin.concurrent.atomics.AtomicBoolean
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.concurrent.Volatile
import kotlinx.coroutines.IO
import kotlinx.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Where the sign in stands. Each state maps to one screen. */
sealed interface Auth {
    data object NeedKeys : Auth
    data object Starting : Auth
    data object Phone : Auth
    data class Code(val phone: String) : Auth
    data class Qr(val link: String) : Auth
    data class Password(val hint: String) : Auth
    data class UseOfficialApp(val reason: String) : Auth
    data object Ready : Auth
}

data class TgFolder(val id: Int, val name: String)

/** The one TDLib connection for the whole process. */
@OptIn(ExperimentalAtomicApi::class)
object Telegram {
    private const val PREFS = "relay.telegram"
    private const val STARTUP_TIMEOUT_MS = 20_000L
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs by lazy { Platform.store(PREFS) }

    @Volatile
    private var current: TdlClient? = null
    private var updatesJob: Job? = null

    private val _auth = MutableStateFlow<Auth>(Auth.Starting)
    val auth: StateFlow<Auth> = _auth.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    private val _folders = MutableStateFlow<List<TgFolder>>(emptyList())
    /** The user's Telegram chat folders, such as "Music" or "Channels". */
    val folders: StateFlow<List<TgFolder>> = _folders.asStateFlow()

    /** Throws if TDLib is not running. Called only after sign in. */
    val client: TdlClient
        get() = current ?: throw IOException("Telegram is not connected")

    fun init() {
        if (keys() == null) _auth.value = Auth.NeedKeys else startClient()
    }

    /**
     * Keys the user typed in win, so anyone can still use their own if the built-in ones are
     * rejected. Otherwise the keys built into this copy, so most people never see the keys screen.
     */
    private fun keys(): Pair<Int, String>? {
        val id = prefs.getInt("api_id", 0)
        val hash = prefs.getString("api_hash", null)
        if (id != 0 && !hash.isNullOrBlank()) return id to hash
        return Platform.builtInKeys?.takeIf { it.first != 0 && it.second.isNotBlank() }
    }

    /** Stores keys in this app's private storage and starts TDLib. */
    fun saveKeys(id: Int, hash: String) {
        prefs.edit()
            .putInt("api_id", id)
            .putString("api_hash", hash.trim())
            .apply()
        clearError()
        _auth.value = Auth.Starting
        startClient()
    }

    /** Forgets the keys, used when Telegram rejects them. */
    fun resetKeys() {
        prefs.edit().clear().apply()
        updatesJob?.cancel()
        current = null
        _auth.value = Auth.NeedKeys
    }

    private fun startClient() {
        updatesJob?.cancel()
        val td = TdlClient.create()
        current = td
        val parametersSent = AtomicBoolean(false)
        updatesJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            launch(start = CoroutineStart.UNDISPATCHED) {
                td.authorizationStateUpdates.collect { handle(td, it.authorizationState, parametersSent) }
            }
            // Telegram sends the folder list once at start and again whenever it changes.
            launch(start = CoroutineStart.UNDISPATCHED) {
                td.chatFoldersUpdates.collect { update ->
                    _folders.value = update.chatFolders.map { TgFolder(it.id, it.name.text.text) }
                }
            }
            // The first update can be missed, and TDLib may not start until it gets a request,
            // so ask for the state directly as well.
            when (val result = td.getAuthorizationState()) {
                is TdlResult.Success -> handle(td, result.result, parametersSent)
                is TdlResult.Failure -> _error.value = readable(result.message)
            }
            delay(STARTUP_TIMEOUT_MS)
            if (current === td && _auth.value == Auth.Starting && _error.value == null) {
                _error.value = "Telegram is not responding. Check your internet connection, or re-enter the API ID and hash."
            }
        }
    }

    private suspend fun handle(td: TdlClient, state: AuthorizationState, parametersSent: AtomicBoolean) {
        when (state) {
            is AuthorizationStateWaitTdlibParameters -> if (parametersSent.compareAndSet(false, true)) sendParameters(td)
            is AuthorizationStateWaitPhoneNumber -> _auth.value = Auth.Phone
            is AuthorizationStateWaitCode -> _auth.value = Auth.Code(state.codeInfo.phoneNumber)
            is AuthorizationStateWaitOtherDeviceConfirmation -> _auth.value = Auth.Qr(state.link)
            is AuthorizationStateWaitPassword -> _auth.value = Auth.Password(state.passwordHint)
            is AuthorizationStateWaitEmailAddress,
            is AuthorizationStateWaitEmailCode -> _auth.value =
                Auth.UseOfficialApp("Telegram wants an email for this account. Sign in with the QR code instead.")
            is AuthorizationStateWaitRegistration -> _auth.value =
                Auth.UseOfficialApp("This number has no Telegram account yet. Create one in the Telegram app, then come back.")
            is AuthorizationStateWaitPremiumPurchase -> _auth.value =
                Auth.UseOfficialApp("Telegram needs a Premium purchase for this sign in. Sign in with the QR code instead.")
            is AuthorizationStateReady -> {
                clearError()
                _auth.value = Auth.Ready
            }
            is AuthorizationStateLoggingOut, is AuthorizationStateClosing -> _auth.value = Auth.Starting
            // A closed client cannot be reused. A new one is the only way to sign in again.
            is AuthorizationStateClosed -> if (current === td) {
                Library.clear()
                _auth.value = Auth.Starting
                startClient()
            }
            else -> Unit
        }
    }

    private suspend fun sendParameters(td: TdlClient) {
        val (id, hash) = keys() ?: run {
            _auth.value = Auth.NeedKeys
            return
        }
        val root = Files.dir(Files.join(Platform.filesDir, "tdlib"))
        val files = Files.dir(Files.join(Platform.cacheDir, "tdlib-files"))
        val result = td.setTdlibParameters(
            useTestDc = false,
            databaseDirectory = Files.absolute(root),
            filesDirectory = Files.absolute(files),
            databaseEncryptionKey = ByteArray(0),
            useFileDatabase = true,
            useChatInfoDatabase = true,
            useMessageDatabase = true,
            useSecretChats = false,
            apiId = id,
            apiHash = hash,
            systemLanguageCode = "en",
            deviceModel = Platform.deviceModel,
            systemVersion = Platform.systemVersion,
            applicationVersion = Platform.appVersion,
        )
        if (result is TdlResult.Failure) _error.value = readable(result.message)
    }

    fun clearError() {
        _error.value = null
    }

    private fun call(block: suspend (TdlClient) -> TdlResult<*>) {
        val td = current ?: return
        clearError()
        scope.launch {
            val result = block(td)
            if (result is TdlResult.Failure) _error.value = readable(result.message)
        }
    }

    fun submitPhone(phone: String) = call { it.setAuthenticationPhoneNumber(phoneNumber = phone.trim()) }
    fun submitCode(code: String) = call { it.checkAuthenticationCode(code = code.trim()) }
    fun submitPassword(password: String) = call { it.checkAuthenticationPassword(password = password) }
    fun useQr() = call { it.requestQrCodeAuthentication(otherUserIds = longArrayOf()) }
    fun logOut() = call { it.logOut() }

    fun readable(message: String): String = when {
        message.contains("API_ID_INVALID") || message.contains("API_ID_PUBLISHED_FLOOD") ->
            "Telegram rejected the API ID or hash. Check them at my.telegram.org."
        message.contains("PHONE_NUMBER_INVALID") -> "Check the phone number, including the country code."
        message.contains("PHONE_CODE_INVALID") -> "That code is wrong. Check it and try again."
        message.contains("PHONE_CODE_EXPIRED") -> "That code expired. Go back and request a new one."
        message.contains("PASSWORD_HASH_INVALID") -> "That password is wrong. Try again."
        message.startsWith("Too Many Requests") || message.contains("FLOOD_WAIT") ->
            "Telegram asked us to slow down. Wait a while, then try again."
        else -> message
    }
}

/** The value of a successful call, or an exception carrying Telegram's message. */
fun <T> TdlResult<T>.value(): T = when (this) {
    is TdlResult.Success -> result
    is TdlResult.Failure -> throw IOException(Telegram.readable(message))
}

fun <T> TdlResult<T>.valueOrNull(): T? = (this as? TdlResult.Success)?.result
