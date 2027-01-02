// NOTE: Comments are in Russian and may be unclear to you.
// Please do not use Google Translate; instead, ask an LLM to translate them with the code context.

package com.scrirc.app.data

// ============================================================================
// Файл: AppSettings.kt
// Что это: модель всех настроек пользователя (тема, акцент, язык, серверы,
//   ник, эксперименты) и небольшие вспомогательные типы к ней.
// За что отвечает: ThemeMode, AccentColor, ManualEndpoint (ручной порт/TLS для
//   сервера), AppSettings, HostFormat (разбор `host:port` и нормализация имени).
// Кто вызывает: SettingsRepository (хранение), MessengerViewModel, тема, онбординг.
// ============================================================================

import java.net.URI
import java.util.Locale

/** Light / dark / follow-system appearance setting. */
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** Static accent palette used on Android 11 (or when Material You is off). */
enum class AccentColor { BLUE, GREEN, ORANGE, PINK, VIOLET }

/** A manually chosen endpoint for a server whose automatic probe failed. */
data class ManualEndpoint(
    val port: Int,
    val tls: Boolean,
)

/** A normalized IRC server address, optionally using IRC over WebSocket. */
data class ServerAddress(
    val host: String,
    val webSocketUrl: String? = null,
)

/**
 * Everything persisted between launches. Servers are stored as a plain list of
 * hosts; [webSocketUrls] stores optional WebSocket URLs, [manualEndpoints]
 * remembers TCP port/TLS overrides, and [passwords] keeps optional server
 * passwords.
 */
data class AppSettings(
    val onboardingCompleted: Boolean = false,
    val nick: String = "",
    val realName: String = "",
    val servers: List<String> = emptyList(),
    /** Optional ws:// or wss:// endpoint for each server host. */
    val webSocketUrls: Map<String, String> = emptyMap(),
    val manualEndpoints: Map<String, ManualEndpoint> = emptyMap(),
    val passwords: Map<String, String> = emptyMap(),
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentColor: AccentColor = AccentColor.BLUE,
    /** Wire charset for IRC messages; legacy servers use e.g. [MessageEncoding.WINDOWS_1251]. */
    val encoding: MessageEncoding = MessageEncoding.UTF_8,
    /** Progressively attenuate message sounds during floods ("Noisy sounds"). */
    val noisySounds: Boolean = true,
    /** Auto-detect Russian legacy encodings (CP1251 / KOI8-R / CP866 / UTF-8) per line. */
    val autoEncoding: Boolean = false,
    /** Offer the server's channel list inside the Join dialog. */
    val autoJoinChats: Boolean = false,
    /** Allow two chat panes side by side on very wide screens. */
    val multiChat: Boolean = false,
    /** Show the last chat where the user sent a message in a side pane across all sections. */
    val sideChat: Boolean = true,
    /** Chat (server + target) where the user last sent a message; empty when there is none. */
    val lastSentServer: String = "",
    val lastSentTarget: String = "",
    /** Parental control: only allow connecting to hosts in [whitelistHosts]. */
    val whitelistEnabled: Boolean = false,
    val whitelistHosts: List<String> = emptyList(),
    /** Device where this short one-off notice should still be shown. */
)

/** Normalising user input for host names (accepts "irc://Example.org/" and trims it to a host). */
object HostFormat {
    private val HOST_CHARS = Regex("^[a-z0-9]([a-z0-9.-]*[a-z0-9])?$")

    fun normalizeHost(input: String): String? {
        var host = input.trim().lowercase(Locale.ROOT)
        host = host.substringAfter("://", host)
        host = host.substringBefore('/')
        host = host.substringBefore('?')
        host = host.substringBefore('#')
        if (host.isEmpty() || host.length > 253) return null
        if (".." in host || host.startsWith('.') || host.startsWith('-')) return null
        if (!HOST_CHARS.matches(host)) return null
        return host
    }

    /**
     * Parses a plain IRC host or a complete ws:// / wss:// URL.
     * WebSocket paths and query parameters are retained for server endpoints.
     */
    fun parseServerAddress(input: String): ServerAddress? {
        val value = input.trim()
        if (value.length > MAX_SERVER_ADDRESS_LENGTH) return null
        val scheme = value.substringBefore("://", "").lowercase(Locale.ROOT)
        if (scheme != "ws" && scheme != "wss") {
            if (scheme.isNotEmpty() && scheme != "irc") return null
            return normalizeHost(value)?.let(::ServerAddress)
        }
        val uri = runCatching { URI(value) }.getOrNull() ?: return null
        if (uri.scheme?.lowercase(Locale.ROOT) != scheme ||
            uri.rawUserInfo != null || uri.rawFragment != null
        ) return null
        val asciiUri = runCatching { URI(uri.toASCIIString()) }.getOrNull() ?: return null
        val host = uri.host?.let(::normalizeHost) ?: return null
        if (uri.port !in -1..65535 || uri.port == 0) return null
        val path = asciiUri.rawPath?.takeIf { it.isNotEmpty() } ?: "/"
        val normalizedUrl = buildString {
            append(scheme)
            append("://")
            append(host)
            if (uri.port != -1) {
                append(':')
                append(uri.port)
            }
            append(path)
            asciiUri.rawQuery?.let { append('?'); append(it) }
        }
        return ServerAddress(host, normalizedUrl)
    }

    private const val MAX_SERVER_ADDRESS_LENGTH = 8_192
}
