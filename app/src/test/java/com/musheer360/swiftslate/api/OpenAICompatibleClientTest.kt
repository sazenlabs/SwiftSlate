package com.musheer360.swiftslate.api

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
class OpenAICompatibleClientTest {

    private lateinit var server: HttpServer
    private lateinit var baseUrl: String
    private val receivedPaths = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        receivedPaths.clear()
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        baseUrl = "http://127.0.0.1:${server.address.port}"
    }

    @After
    fun tearDown() {
        server.stop(0)
    }

    @Test
    fun generate_retriesWithoutTemperature_whenModelRejectsTemperature() = runBlocking {
        val requestBodies = CopyOnWriteArrayList<String>()
        server.createContext("/") { exchange ->
            val reqBody = exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() }
            requestBodies.add(reqBody)
            if (requestBodies.size == 1) {
                val err = """{"error":{"message":"Unsupported value: 'temperature' does not support 0.5 with this model. Only the default (1) value is supported.","type":"invalid_request_error","param":"temperature"}}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(400, err.size.toLong())
                exchange.responseBody.use { it.write(err) }
            } else {
                val ok = """{"choices":[{"message":{"content":"Retried without temperature"}}]}"""
                    .toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(200, ok.size.toLong())
                exchange.responseBody.use { it.write(ok) }
            }
        }

        val client = OpenAICompatibleClient()
        val result = client.generate(
            prompt = "Fix grammar",
            text = "helo",
            apiKey = "sk-test",
            model = "gpt-6-luna",
            temperature = 0.5,
            endpoint = "$baseUrl/v1"
        )

        assertTrue("expected success, got $result", result.isSuccess)
        assertEquals("Retried without temperature", result.getOrNull()?.text)
        assertEquals(2, requestBodies.size)
        assertTrue("first request should include temperature", requestBodies[0].contains("\"temperature\""))
        assertFalse("retry must omit temperature", requestBodies[1].contains("\"temperature\""))
    }
}
