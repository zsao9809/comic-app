package com.baimiao.reader.data.source.jmcomic

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Minimal in-memory cookie jar for the JMComic client.
 *
 * The mobile API expects light-weight cookies handed out by `/setting`. The reader has no account
 * system, so nothing is persisted and no user credentials are ever stored.
 */
internal class JmCookieJar : CookieJar {

    private val lock = Any()
    private val cookiesByHost = HashMap<String, MutableMap<String, Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        synchronized(lock) {
            val forHost = cookiesByHost.getOrPut(url.host) { HashMap() }
            cookies.forEach { forHost[it.name] = it }
        }
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> = synchronized(lock) {
        val forHost = cookiesByHost[url.host] ?: return emptyList()
        val now = System.currentTimeMillis()
        forHost.values.filter { it.expiresAt > now }
    }
}
