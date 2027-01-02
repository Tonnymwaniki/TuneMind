package com.tunemind.app

import com.posthog.PostHog
import com.posthog.PostHogConfig
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import org.junit.Assert.*
import org.junit.Test

/** Checks the pinned JVM SDK contract against loopback, never the production project. */
class AnalyticsSdkTest {
    @get:org.junit.Rule val disk = org.junit.rules.TemporaryFolder()

    @OptIn(com.posthog.PostHogInternal::class)
    @Test fun admissionIsSynchronousAndOnlyApprovedEventsReachTheLocalReceiver() {
        val batches = LinkedBlockingQueue<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { request ->
            request.use {
                val input = it.requestBody.buffered()
                input.mark(2)
                val gzip = input.read() == 31 && input.read() == 139
                input.reset()
                val body = (if (gzip) GZIPInputStream(input) else input).bufferedReader().readText()
                if (it.requestMethod == "POST" && body.contains("tm_")) batches.offer(body)
                it.sendResponseHeaders(200, 2)
                it.responseBody.write("{}".toByteArray())
            }
        }
        server.start()
        val seen = mutableListOf<String>()
        try {
            val sdk = PostHog.with(PostHogConfig("phc_local_test_only", host = "http://127.0.0.1:${server.address.port}").apply {
                // PostHogAndroid normally supplies this queue directory. Plain JVM tests must provide it.
                storagePrefix = disk.root.absolutePath
                debug = true
                preloadFeatureFlags = false
                surveys = false
                addBeforeSend { event ->
                    if (event.distinctId == "consented" && event.event == "tm_first_music_detected") {
                        seen.add(event.event)
                        event
                    } else null
                }
            })
            try {
                sdk.capture("tm_first_music_detected", distinctId = "other_account")
                assertTrue(seen.isEmpty())
                sdk.capture("tm_first_music_detected", distinctId = "consented", timestamp = java.util.Date())
                assertEquals(listOf("tm_first_music_detected"), seen)
                sdk.flush()
                val payload = batches.poll(8, TimeUnit.SECONDS).orEmpty()
                assertTrue("No first-play event received on loopback", payload.contains("tm_first_music_detected"))
                assertFalse(payload.contains("other_account"))
            } finally {
                sdk.close()
            }
        } finally {
            server.stop(0)
        }
    }
}
