package dev.steamvault.app.net

import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import java.util.concurrent.CopyOnWriteArraySet

/** Records which threads read a response body. */
internal class BodyReadThread {
    /** Threads, not names: the coroutine debug mode renames them. */
    val threads = CopyOnWriteArraySet<Thread>()

    val http: OkHttpClient = OkHttpClient.Builder().addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        val body = response.body!!
        val recording = object : ForwardingSource(body.source()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                threads += Thread.currentThread()
                return super.read(sink, byteCount)
            }
        }
        response.newBuilder().body(recording.buffer().asResponseBody(body.contentType(), body.contentLength())).build()
    }.build()
}
