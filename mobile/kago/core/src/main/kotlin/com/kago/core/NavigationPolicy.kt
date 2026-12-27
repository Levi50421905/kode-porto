package com.kago.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

enum class NavigationDecision {
    ALLOW,

    /** Pindah situs tanpa ketukan pada tautannya; pengguna yang memutuskan. */
    ASK,

    /** Skema aplikasi lain (`intent:`, `mailto:`, …) setelah ketukan; pengguna yang memutuskan. */
    ASK_EXTERNAL_APP,

    IGNORE,
}

/**
 * Kebijakan navigasi halaman utama. Hanya perpindahan *lintas situs* yang tidak berasal dari
 * tautan yang ditahan; tautan biasa, navigasi satu situs, dan redirect server tetap berjalan.
 */
object NavigationPolicy {
    private val IN_PAGE = setOf("javascript", "data", "file", "content", "blob", "about")

    /** @param tappedLink alamat tautan `<a>` yang terakhir disentuh, bila ada. */
    fun mainFrame(
        current: String?,
        target: String,
        hasGesture: Boolean,
        isServerRedirect: Boolean,
        tappedLink: String?,
    ): NavigationDecision {
        val url = target.toHttpUrlOrNull() ?: return externalScheme(target, hasGesture)
        val from = current?.toHttpUrlOrNull() ?: return NavigationDecision.ALLOW
        return when {
            isServerRedirect || sameSite(from, url) -> NavigationDecision.ALLOW
            hasGesture && tappedLink?.toHttpUrlOrNull() == url -> NavigationDecision.ALLOW
            else -> NavigationDecision.ASK
        }
    }

    /** Jendela baru tidak pernah menggantikan halaman utama dengan situs lain tanpa persetujuan. */
    fun newWindow(current: String?, target: String): NavigationDecision {
        val url = target.toHttpUrlOrNull() ?: return externalScheme(target, hasGesture = true)
        val from = current?.toHttpUrlOrNull()
        return if (from != null && sameSite(from, url)) NavigationDecision.ALLOW else NavigationDecision.ASK
    }

    fun sameSite(a: HttpUrl, b: HttpUrl): Boolean =
        a.host == b.host || a.topPrivateDomain()?.let { it == b.topPrivateDomain() } == true

    private fun externalScheme(target: String, hasGesture: Boolean): NavigationDecision {
        val scheme = target.substringBefore(':', "").lowercase()
        val ignored = scheme.isEmpty() || scheme in IN_PAGE || scheme == "http" || scheme == "https"
        return if (hasGesture && !ignored) NavigationDecision.ASK_EXTERNAL_APP else NavigationDecision.IGNORE
    }
}

/** Mendeteksi halaman yang terus saling mengalihkan lewat JavaScript atau meta refresh. */
class RedirectLoopGuard(
    private val limit: Int = 8,
    private val windowMillis: Long = 10_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val starts = ArrayDeque<Long>()

    /** Panggil setiap halaman mulai dimuat. True berarti pengalihan berikutnya harus ditolak. */
    fun onPageStarted(): Boolean {
        val now = clock()
        starts.addLast(now)
        while (now - starts.first() > windowMillis) starts.removeFirst()
        return starts.size > limit
    }

    /** Panggil ketika pengguna sendiri memulai navigasi. */
    fun reset() = starts.clear()
}
