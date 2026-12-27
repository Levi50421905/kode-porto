package com.kago.app

import android.Manifest
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.viewModels
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.kago.core.MediaStatus
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Mengetuk halaman sungguhan di WebView; `otherSite` berperan sebagai situs iklan. */
@RunWith(AndroidJUnit4::class)
class BrowserTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val server = TestServer()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private lateinit var viewModel: MainViewModel
    private val state get() = viewModel.browser.state.value

    @Before fun start() {
        server.start()
        server.pages["/iklan"] = page("Iklan")
        server.pages["/dua"] = page("Dua")
        instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, Manifest.permission.POST_NOTIFICATIONS,
        )
        scenario = ActivityScenario.launch(MainActivity::class.java)
        scenario.onActivity { viewModel = it.viewModels<MainViewModel>().value }
    }

    @After fun stop() {
        scenario.close()
        server.stop()
    }

    private fun page(title: String, body: String = "") =
        "<!doctype html><html><head><title>$title</title><meta name=viewport content='width=device-width'></head>" +
            "<body>$body</body></html>"

    private fun full(tag: String, attributes: String) =
        "<$tag $attributes style='position:fixed;inset:0;font-size:32px'>Putar</$tag>"

    private fun waitFor(what: String, condition: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + 20_000
        while (!condition()) {
            assertTrue("Tidak tercapai: $what. State: $state", SystemClock.uptimeMillis() < end)
            SystemClock.sleep(50)
        }
    }

    private fun open(body: String, title: String = "Utama") {
        server.pages["/"] = page(title, body)
        load(server.url("/"), title)
    }

    private fun load(url: String, title: String) {
        scenario.onActivity { viewModel.openBrowser(url) }
        waitFor("halaman $title") { state.title == title && state.progress == null }
        SystemClock.sleep(500)
    }

    private fun tap() {
        lateinit var view: View
        val at = IntArray(2)
        scenario.onActivity {
            view = checkNotNull(findWebView(it.window.decorView))
            view.getLocationOnScreen(at)
        }
        val x = at[0] + view.width / 2f
        val y = at[1] + view.height / 2f
        val down = SystemClock.uptimeMillis()
        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            instrumentation.uiAutomation.injectInputEvent(event, true)
            event.recycle()
            SystemClock.sleep(60)
        }
    }

    private fun findWebView(view: View): WebView? = when (view) {
        is WebView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findWebView(view.getChildAt(it)) }
        else -> null
    }

    private fun assertStillOnMainPage() {
        SystemClock.sleep(1_000)
        assertEquals(server.url("/"), state.url)
        assertEquals("Utama", state.title)
    }

    @Test fun adPopupDoesNotReplaceThePage() {
        open(full("div", "onclick=\"window.open('${server.otherSite("/iklan")}')\""))
        tap()
        waitFor("popup ditahan") { state.notice == BrowserNotice.OpenSite(server.otherSite("/iklan"), true) }
        assertStillOnMainPage()
        assertTrue(server.requests.none { it.path == "/iklan" })
        screenshot("popup")

        scenario.onActivity { viewModel.browser.acceptNotice(it) }
        waitFor("dibuka setelah disetujui") { state.title == "Iklan" }
    }

    @Test fun tapThatRedirectsToAnotherSiteIsHeld() {
        open(full("div", "onclick=\"location.href='${server.otherSite("/iklan")}'\""))
        tap()
        waitFor("pengalihan ditahan") { state.notice == BrowserNotice.OpenSite(server.otherSite("/iklan"), false) }
        assertStillOnMainPage()
    }

    @Test fun automaticPopupAndRedirectAreHeld() {
        open("<script>window.open('${server.otherSite("/iklan")}');" +
            "setTimeout(()=>location.href='${server.otherSite("/iklan")}',300)</script>")
        waitFor("pengalihan ditahan") { state.notice is BrowserNotice.OpenSite }
        assertStillOnMainPage()
        assertTrue(server.requests.none { it.path == "/iklan" })
    }

    @Test fun ordinaryLinksAndBackWork() {
        open(full("a", "href='${server.otherSite("/dua")}'"))
        tap()
        waitFor("tautan lintas situs terbuka") { state.title == "Dua" && state.canGoBack }
        assertNull(state.notice)
        scenario.onActivity { assertTrue(viewModel.browser.back()) }
        waitFor("kembali") { state.url == server.url("/") }
    }

    @Test fun sameSiteBlankTargetOpensInPlace() {
        open(full("a", "target=_blank href='/dua'"))
        tap()
        waitFor("tautan _blank satu situs terbuka") { state.title == "Dua" }
        assertNull(state.notice)
    }

    @Test fun redirectLoopIsStopped() {
        server.pages["/a"] = page("A", "<script>setTimeout(()=>location.replace('/b'),50)</script>")
        server.pages["/b"] = page("B", "<script>setTimeout(()=>location.replace('/a'),50)</script>")
        scenario.onActivity { viewModel.openBrowser(server.url("/a")) }
        waitFor("loop dihentikan") { state.notice is BrowserNotice.Info }
        SystemClock.sleep(1_000)
        val count = server.requests.size
        SystemClock.sleep(1_000)
        assertEquals(count, server.requests.size)
    }

    @Test fun loadFailureIsExplainedAndRecoverable() {
        scenario.onActivity { viewModel.openBrowser("http://localhost:1/") }
        waitFor("error tampil") { state.error != null && state.progress == null }
        open("ok")
        assertNull(state.error)
    }

    @Test fun pageSurvivesSwitchingTabs() {
        open("ok")
        val before = server.requests.count { it.path == "/" }
        scenario.onActivity { viewModel.tab.value = Tab.DOWNLOADS }
        SystemClock.sleep(500)
        scenario.onActivity { viewModel.tab.value = Tab.BROWSER }
        SystemClock.sleep(1_000)
        assertEquals(before, server.requests.count { it.path == "/" })
        assertEquals("Utama", state.title)
    }

    @Test fun mediaIsClassified() {
        open("kosong")
        assertTrue(viewModel.inspector.report.value.media.isEmpty())

        open("<video src='/clip.mp4' muted autoplay playsinline width=300></video><audio src='/tone.mp3' preload=metadata></audio>")
        waitFor("elemen terdeteksi") {
            viewModel.inspector.report.value.media.count { it.status == MediaStatus.FOUND && ":" in it.explanation } == 2
        }

        // Playlist tanpa ekstensi, diputar lewat MediaSource seperti pemutar web pada umumnya.
        open("<video></video><script>const m=new MediaSource();" +
            "document.querySelector('video').src=URL.createObjectURL(m);fetch('/stream')</script>")
        waitFor("manifest terdeteksi") {
            viewModel.inspector.report.value.let { it.signals.usesMediaSource && it.media.size == 1 }
        }
        val media = viewModel.inspector.report.value.media.single()
        assertEquals(MediaStatus.NEEDS_PROCESSING, media.status)
        assertEquals(server.url("/stream"), media.url)

        scenario.onActivity { viewModel.analyzeFromPage(media.url!!) }
        waitFor("siap diunduh") { viewModel.analysis.value is AnalysisState.Ready }
        assertEquals("Utama", (viewModel.analysis.value as AnalysisState.Ready).title)
        assertFalse(viewModel.tab.value == Tab.BROWSER)
        SystemClock.sleep(500)
        screenshot("tambah")
    }

    /** Disimpan sebagai artifact tes untuk pemeriksaan tampilan. */
    private fun screenshot(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: return
        val image = instrumentation.uiAutomation.takeScreenshot() ?: return
        File(folder, "$name.jpg").outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 80, it) }
    }
}
