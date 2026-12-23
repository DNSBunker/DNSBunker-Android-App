package org.dnsbunker.android.core

import java.io.Closeable
import java.util.Collections
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody

internal class ListServer(@Volatile var answer: (Request) -> Response.Builder = { list("||listed.example^\n") }) : Interceptor, Closeable {
    val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf())
    private val previous = Blocklists.client

    init { Blocklists.client = { OkHttpClient.Builder().addInterceptor(this).build() } }

    override fun intercept(chain: Interceptor.Chain): Response {
        requests += chain.request()
        return answer(chain.request()).request(chain.request()).protocol(Protocol.HTTP_2).message("").build()
    }

    override fun close() { Blocklists.client = previous }

    companion object {
        fun status(code: Int): Response.Builder = Response.Builder().code(code).body("".toResponseBody())
        fun list(text: String): Response.Builder = status(200).body(text.toResponseBody())
        fun rules(count: Int, prefix: String = "d") = buildString { repeat(count) { append("||").append(prefix).append(it).append(".example^\n") } }
    }
}
