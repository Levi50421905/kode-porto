package com.kago.app

import androidx.test.platform.app.InstrumentationRegistry
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import java.io.FileNotFoundException
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Server di perangkat sendiri. `localhost` dan `127.0.0.1` berperan sebagai dua situs berbeda. */
class TestServer {
    private val context = InstrumentationRegistry.getInstrumentation().context
    private val server = MockWebServer()
    val pages = HashMap<String, String>()
    val requests = CopyOnWriteArrayList<RecordedRequest>()

    /** Jumlah request segmen `.ts` berikutnya yang dijawab 503. */
    val failSegments = AtomicInteger(0)

    @Volatile var status: Int? = null
    @Volatile var bytesPerSecond: Long? = null

    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return respond(request)
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
    }

    fun stop() = server.shutdown()

    fun url(path: String) = "http://localhost:${server.port}$path"
    fun otherSite(path: String) = "http://127.0.0.1:${server.port}$path"
    fun asset(name: String) = context.assets.open(name).use { it.readBytes() }

    private fun respond(request: RecordedRequest): MockResponse {
        val path = request.requestUrl!!.encodedPath
        pages[path]?.let {
            return MockResponse().setHeader("Content-Type", "text/html; charset=utf-8").setBody(it)
        }
        status?.let { return MockResponse().setResponseCode(it) }
        if (path == "/stream") {
            return MockResponse().setHeader("Content-Type", "application/vnd.apple.mpegurl")
                .setBody(Buffer().write(asset("master.m3u8")))
        }
        if (path.endsWith(".ts") && failSegments.getAndUpdate { maxOf(0, it - 1) } > 0) {
            return MockResponse().setResponseCode(503)
        }
        val data = try {
            asset(path.trimStart('/'))
        } catch (_: FileNotFoundException) {
            return MockResponse().setResponseCode(404)
        }
        val range = request.getHeader("Range")?.removePrefix("bytes=")?.split("-")
        val from = range?.get(0)?.toInt() ?: 0
        if (from >= data.size) return MockResponse().setResponseCode(416)
        val to = minOf(range?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE, data.size - 1)
        val response = MockResponse().setBody(Buffer().write(data, from, to - from + 1))
        if (range != null) {
            response.setResponseCode(206).setHeader("Content-Range", "bytes $from-$to/${data.size}")
        }
        bytesPerSecond?.let { response.throttleBody(it / 10, 100, TimeUnit.MILLISECONDS) }
        return response
    }
}
