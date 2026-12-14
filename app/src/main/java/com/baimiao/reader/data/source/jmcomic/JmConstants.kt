package com.baimiao.reader.data.source.jmcomic

/**
 * Constants for the unofficial JMComic mobile API.
 *
 * The values mirror the official Android client (2.1.15) as documented by the community
 * `JMComic-Crawler-Python` project. They are only used by the debug-only JMComic source and are
 * never registered in release builds.
 */
internal object JmConstants {
    const val SOURCE_ID = "jmcomic"
    const val SOURCE_NAME = "JMComic"
    const val SOURCE_DESCRIPTION = "非官方移动端接口 · 仅调试构建 · 成人内容"
    const val WEBSITE_URL = "https://18comic.vip"

    /** App version reported inside `tokenparam`. */
    const val APP_VERSION = "2.1.15"

    /** Signing secrets. `/chapter_view_template` uses its own token secret. */
    const val TOKEN_SECRET = "185Hcomic3PAPP7R"
    const val SCRAMBLE_TOKEN_SECRET = "18comicAPPContent"
    const val DOMAIN_SECRET = "diosfjckwpqpdfjkvnqQjsik"

    const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 9; V1938CT Build/PQ3A.190705.11211812; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/91.0.4472.114 Safari/537.36"
    const val X_REQUESTED_WITH = "com.JMComic3.app"
    const val DEFAULT_REFERER = "https://www.cdnutc.club"

    /** Seed API hosts. Refreshed from [DOMAIN_SERVER_URLS] roughly once a day. */
    val API_DOMAINS: List<String> = listOf(
        "www.cdnutc.club",
        "www.cdnutc.cc",
        "www.cdngwc.net",
        "www.cdngwc.club",
        "www.cdnutc.me",
    )

    /** Official "domain server" text files that carry the current API host list. */
    val DOMAIN_SERVER_URLS: List<String> = listOf(
        "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
        "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
        "https://rup4a04-c03.tos-cn-beijing.bytepluses.com.cn/newsvr-2025.txt",
    )

    /** Image CDNs. `.vip` / `.cc` hosts are currently the reliable ones; `.xyz` is fallback only. */
    val IMAGE_DOMAINS: List<String> = listOf(
        "cdn-msp.jmdanjonproxy.vip",
        "cdn-msp3.jmdanjonproxy.vip",
        "cdn-msp.jmapiproxy3.cc",
        "cdn-msp2.jmapiproxy3.cc",
        "cdn-msp3.jmapiproxy3.cc",
        "cdn-msp.jmapiproxy1.cc",
        "cdn-msp2.jmapiproxy2.cc",
        "cdn-msp2.jmdanjonproxy.vip",
        "cdn-msp.jmdanjonproxy.xyz",
        "cdn-msp12.jmdanjonproxy.xyz",
    )

    /** Fixed page size of the mobile list/search endpoints. */
    const val API_PAGE_SIZE = 80

    /** The server caps `total` on search/category endpoints at this value. */
    const val MAX_TOTAL = 10_000

    const val SCRAMBLE_220980 = 220_980L
    const val SCRAMBLE_268850 = 268_850L
    const val SCRAMBLE_421926 = 421_926L

    const val ORDER_LATEST = "mr"
    const val ORDER_POPULAR = "mv"
    const val ORDER_PICTURE = "mp"
    const val ORDER_MONTH = "mv_m"
    const val ORDER_WEEK = "mv_w"
    const val ORDER_DAY = "mv_t"
    const val TIME_ALL = "a"

    /** Category ids accepted by `/categories/filter` as the `c` parameter. */
    val CATEGORIES: List<Pair<String, String>> = listOf(
        "0" to "全部",
        "doujin" to "同人",
        "single" to "单本",
        "short" to "短篇",
        "hanman" to "韩漫",
        "meiman" to "美漫",
        "another" to "其他",
        "doujin_cosplay" to "Cosplay",
        "3D" to "3D",
        "english_site" to "英文站",
    )

    const val PREF_NAME = "jmcomic_cache"
    const val KEY_API_DOMAINS = "api_domains"
    const val KEY_IMAGE_DOMAINS = "image_domains"
    const val KEY_DISCOVERED_AT = "discovered_at"
    const val DISCOVERY_TTL_MS = 24L * 60L * 60L * 1000L
    const val MAX_DOMAIN_ATTEMPTS = 3

    /** How many image hosts one page download may try before giving up. */
    const val MAX_IMAGE_ATTEMPTS = 4

    /** Failures older than this window are ignored when ranking hosts. */
    const val FAILURE_WINDOW_MS = 60L * 1000L

    /** Latency samples older than this are treated as unknown so hosts get re-measured. */
    const val LATENCY_TTL_MS = 10L * 60L * 1000L

    /** Weight of the newest latency sample in the exponential moving average. */
    const val LATENCY_EWMA_ALPHA = 0.3
}
