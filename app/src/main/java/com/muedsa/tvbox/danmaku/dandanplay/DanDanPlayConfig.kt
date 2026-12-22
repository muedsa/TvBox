package com.muedsa.tvbox.danmaku.dandanplay

import com.muedsa.tvbox.BuildConfig
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import timber.log.Timber

/**
 * DandanPlay 代理配置，来自 keystore.properties：
 * - muedsa.danDanPlay.url：完整 base URL（如 https://ddp.muedsa.com/api/）
 * - muedsa.danDanPlay.headers：每行一个 key=value，多行用 properties 的 \n 转义
 */
object DanDanPlayConfig {

    private val rawUrl: String = BuildConfig.DANDANPLAY_URL.trim()
    private val parsedUrl = rawUrl.toHttpUrlOrNull()

    val baseUrl: String = when {
        rawUrl.isEmpty() -> ""
        rawUrl.endsWith("/") -> rawUrl
        else -> "$rawUrl/"
    }
    val host: String? = parsedUrl?.host
    private val headerNameRegex = Regex("^[!#$%&'*+\\-.^_`|~0-9A-Za-z]+$")
    val headers: Map<String, String> = parseHeaders(BuildConfig.DANDANPLAY_HEADERS)
    val isConfigured: Boolean get() = host != null

    fun parseHeaders(raw: String): Map<String, String> {
        val result = LinkedHashMap<String, Pair<String, String>>()
        raw.split('\n').forEach { line ->
            if (line.isBlank()) return@forEach
            val separator = line.indexOf('=')
            if (separator <= 0) {
                Timber.w("DandanPlay header 格式错误（需要 key=value）: %s", line)
                return@forEach
            }
            val name = line.substring(0, separator).trim()
            val value = line.substring(separator + 1).trim()
            if (!headerNameRegex.matches(name) || value.contains('\r')) {
                Timber.w("DandanPlay header 非法，已忽略: %s", name)
                return@forEach
            }
            // HTTP header 名大小写不敏感，同名后者覆盖前者
            result[name.lowercase()] = name to value
        }
        return result.values.toMap()
    }
}
