package app.spinel.downloader.engine

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import app.spinel.downloader.core.string
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Who is signed in, for display. */
@Serializable
data class Account(val name: String = "", val email: String = "", val photo: String = "")

/**
 * YouTube sign-in. The user signs in on Google's own page inside the app;
 * the app only ever sees the resulting session cookies, which it keeps on
 * this device, encrypted.
 */
class Auth(private val context: Context) {
    private val sessionFile = File(context.filesDir, "session.bin")
    private val accountFile = File(context.filesDir, "account.bin")
    private val json = Json { ignoreUnknownKeys = true }

    private val signedInState = MutableStateFlow(sessionFile.exists())
    private val accountState = MutableStateFlow<Account?>(null)

    val signedIn: StateFlow<Boolean> = signedInState.asStateFlow()
    val account: StateFlow<Account?> = accountState.asStateFlow()

    /** The saved session as cookie-file text for yt-dlp, if signed in. */
    fun cookies(): String? = if (sessionFile.exists()) Vault.read(sessionFile) else null

    /** Stores cookies again after yt-dlp has refreshed them. */
    fun refresh(netscape: String) {
        if (signedInState.value && netscape.lines().count { it.isNotBlank() } > 2) Vault.write(sessionFile, netscape)
    }

    /**
     * Called while the sign-in page is open, each time it has loaded a
     * YouTube page. Returns true once a signed-in session was found and saved.
     */
    suspend fun capture(): Boolean = withContext(Dispatchers.IO) {
        var session = read() ?: return@withContext false
        // In the first moments after signing in the session can still be
        // incomplete, and YouTube then does not say whose it is. The cookies
        // are read again a few times until it does.
        var who: Account? = null
        for (attempt in 0 until 5) {
            if (attempt > 0) {
                delay(1200)
                read()?.let { session = it }
            }
            who = fetchAccount(session)
            if (who != null) break
        }
        Vault.write(sessionFile, session)
        accountFile.delete()
        who?.let { remember(it) }
        accountState.value = who
        signedInState.value = true
        true
    }

    /** The browser's cookies for YouTube, if they belong to a signed-in session. */
    private fun read(): String? {
        val manager = CookieManager.getInstance()
        manager.flush()
        val pairs = manager.getCookie(YOUTUBE_URL)?.split(';')?.mapNotNull {
            val name = it.substringBefore('=').trim()
            val value = it.substringAfter('=', "").trim()
            if (name.isEmpty()) null else name to value
        }.orEmpty()
        if (pairs.none { it.first in SESSION_COOKIES }) return null
        return toNetscape(pairs)
    }

    /** Loads who is signed in: from the saved copy, else from YouTube. */
    suspend fun loadAccount() = withContext(Dispatchers.IO) {
        if (!signedInState.value) {
            accountState.value = null
            return@withContext
        }
        val saved = if (accountFile.exists()) Vault.read(accountFile) else null
        val known = saved?.let { runCatching { json.decodeFromString<Account>(it) }.getOrNull() }
        if (known != null) {
            accountState.value = known
            return@withContext
        }
        // YouTube does not always answer at the first try (no connection yet).
        for (attempt in 0 until 4) {
            val found = cookies()?.let { fetchAccount(it) }
            if (found != null) {
                remember(found)
                accountState.value = found
                return@withContext
            }
            delay(2500)
            if (!signedInState.value) return@withContext
        }
    }

    private fun remember(account: Account) {
        runCatching { Vault.write(accountFile, json.encodeToString(Account.serializer(), account)) }
    }

    /** Deletes the saved session and everything the sign-in page left behind. */
    fun signOut() {
        sessionFile.delete()
        accountFile.delete()
        clearBrowser()
        accountState.value = null
        signedInState.value = false
    }

    /** When signed out, nothing of an earlier Google session may remain in the sign-in page. */
    fun cleanUp() {
        if (!signedInState.value) clearBrowser()
    }

    private fun clearBrowser() {
        runCatching {
            CookieManager.getInstance().apply {
                removeAllCookies(null)
                flush()
            }
            WebStorage.getInstance().deleteAllData()
        }
    }

    /** Asks YouTube whose session this is (the same request its own account menu makes). */
    private fun fetchAccount(netscape: String): Account? = try {
        val cookies = netscape.lines().mapNotNull { raw ->
            val line = raw.removePrefix("#HttpOnly_")
            if (line.startsWith("#")) return@mapNotNull null
            val fields = line.split('\t')
            if (fields.size >= 7 && fields[0].endsWith("youtube.com")) "${fields[5]}=${fields[6]}" else null
        }
        val connection = (URL("https://www.youtube.com/getAccountSwitcherEndpoint").openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("User-Agent", DESKTOP_AGENT)
            setRequestProperty("Cookie", cookies.joinToString("; "))
        }
        try {
            if (connection.responseCode != 200) null
            else parseAccount(connection.inputStream.bufferedReader().readText())
        } finally {
            connection.disconnect()
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        const val SIGN_IN_URL =
            "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"
        const val YOUTUBE_URL = "https://www.youtube.com/"

        /** Cookies that exist only for a signed-in session. */
        private val SESSION_COOKIES = setOf("SAPISID", "__Secure-3PAPISID", "LOGIN_INFO")

        private const val DESKTOP_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36"

        /**
         * Cookie-file text for yt-dlp. The browser only tells names and
         * values, so every cookie is written as a YouTube-wide, secure one
         * that lasts two years; YouTube corrects the dates as they are used.
         */
        internal fun toNetscape(pairs: List<Pair<String, String>>, nowSeconds: Long = System.currentTimeMillis() / 1000): String {
            val expires = nowSeconds + 2L * 365 * 24 * 3600
            return buildString {
                append("# Netscape HTTP Cookie File\n")
                for ((name, value) in pairs.distinctBy { it.first }) {
                    append(".youtube.com\tTRUE\t/\tTRUE\t").append(expires).append('\t')
                    append(name).append('\t').append(value).append('\n')
                }
            }
        }

        internal fun parseAccount(body: String): Account? {
            // The answer starts with a few guard characters before the JSON.
            val start = body.indexOf('{').takeIf { it >= 0 } ?: return null
            val root = runCatching { Json.parseToJsonElement(body.substring(start)) }.getOrNull() ?: return null
            val list = root.at(
                "data", "actions", 0, "getMultiPageMenuAction", "menu", "multiPageMenuRenderer",
                "sections", 0, "accountSectionListRenderer",
            )
            val header = list.at("header", "googleAccountHeaderRenderer")
            val items = list.at("contents", 0, "accountItemSectionRenderer", "contents") as? JsonArray ?: return null
            val selected = items.map { it.at("accountItem") }.firstOrNull {
                (it.at("isSelected") as? JsonPrimitive)?.booleanOrNull == true
            } ?: return null
            fun text(v: JsonElement?) = (v as? JsonObject)?.string("simpleText").orEmpty()
            val name = text(selected.at("accountName")).ifEmpty { text(header.at("name")) }
            val photo = (selected.at("accountPhoto", "thumbnails", 0) as? JsonObject)?.string("url").orEmpty()
            // The picture's address is sometimes given without its "https:".
            val address = if (photo.startsWith("//")) "https:$photo" else photo
            return Account(name = name, email = text(header.at("email")), photo = address)
        }

        private fun JsonElement?.at(vararg path: Any): JsonElement? {
            var current = this
            for (step in path) {
                current = when (step) {
                    is String -> (current as? JsonObject)?.get(step)
                    is Int -> (current as? JsonArray)?.getOrNull(step)
                    else -> null
                }
            }
            return current
        }
    }
}
