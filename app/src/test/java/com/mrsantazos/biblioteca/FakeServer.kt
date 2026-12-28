package com.mrsantazos.biblioteca

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.rules.ExternalResource

/** Servidor local que contesta según la ruta y recuerda lo que se le ha pedido. */
class FakeServer : ExternalResource() {
    private val server = MockWebServer()
    val requests = mutableListOf<RecordedRequest>()
    val url get() = server.url("").toString().trimEnd('/')
    private val routes = mutableListOf<Pair<String, (RecordedRequest) -> MockResponse>>()

    fun on(path: String, answer: (RecordedRequest) -> MockResponse) = routes.add(0, path to answer)
    fun on(path: String, body: String) = on(path) { MockResponse(body = body) }

    fun last(path: String) = requests.last { it.url.encodedPath == path }

    override fun before() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                synchronized(requests) { requests += request }
                return routes.find { it.first == request.url.encodedPath }?.second?.invoke(request)
                    ?: MockResponse(code = 404)
            }
        }
        server.start()
    }

    override fun after() = server.close()
}
