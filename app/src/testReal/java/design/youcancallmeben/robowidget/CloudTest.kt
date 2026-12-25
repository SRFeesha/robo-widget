package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.Outcome
import design.youcancallmeben.robowidget.core.RoborockCloud
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class CloudTest {
    @Test fun acceptsOnlyExplicitTrue() = runTest {
        assertEquals(Outcome.Accepted, execute(MockResponse().setBody("""{"success":true}""")))
        assertEquals(refused, execute(MockResponse().setBody("""{"success":false}""")))
    }

    @Test fun anUnclearReplyIsUnconfirmedBecauseTheRoutineMayHaveStarted() = runTest {
        for (body in listOf("<html></html>", "", "[]", "{}", """{"success":"true"}""", """{"success":null}""")) {
            assertEquals(body, Outcome.Unconfirmed, execute(MockResponse().setBody(body)))
        }
    }

    @Test fun serverErrorDoesNotRetryEvenWithRetryAfter() = runTest {
        assertEquals(Outcome.Unconfirmed, execute(MockResponse().setResponseCode(503).setHeader("Retry-After", "0")))
    }

    @Test fun redirectIsNotFollowed() = runTest {
        assertEquals(refused, execute(MockResponse().setResponseCode(307).setHeader("Location", "/again")))
    }

    @Test fun timeoutAfterSendIsUnconfirmed() = runTest {
        assertEquals(Outcome.Unconfirmed, execute(MockResponse().setBody("{}").setBodyDelay(2, TimeUnit.SECONDS)))
    }

    @Test fun connectFailureSendsNoRequest() = runTest {
        val server = MockWebServer()
        server.start()
        val url = server.url("/")
        server.shutdown()
        val client = RoborockCloud.defaultClient().newBuilder()
            .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().url(url).build()) }
            .build()
        assertEquals(Outcome.Refused("No internet"), RoborockCloud(client) { "fixture" }.runRoutine(fixtureSession(), "fixture"))
        assertEquals(0, server.requestCount)
    }

    @Test fun tlsFailureBeforeHeadersIsRefused() = runTest {
        val client = RoborockCloud.defaultClient().newBuilder()
            .addInterceptor { throw javax.net.ssl.SSLHandshakeException("fixture") }
            .build()
        assertEquals(Outcome.Refused("Failed"), RoborockCloud(client) { "fixture" }.runRoutine(fixtureSession(), "fixture"))
    }

    @Test fun connectTimeoutBeforeHeadersIsRefused() = runTest {
        val client = RoborockCloud.defaultClient().newBuilder()
            .addInterceptor { throw java.net.SocketTimeoutException("fixture") }
            .build()
        assertEquals(Outcome.Refused("No internet"), RoborockCloud(client) { "fixture" }.runRoutine(fixtureSession(), "fixture"))
    }

    @Test fun declinedNetworkGuardWritesNoRequestHeaders() = runTest {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"success":true}"""))
            val client = RoborockCloud.defaultClient().newBuilder()
                .addInterceptor { chain -> chain.proceed(chain.request().newBuilder().url(server.url("/")).build()) }
                .build()
            val cloud = RoborockCloud(client) { "fixture" }
            val outcome = cloud.runRoutine(fixtureSession(), "fixture", design.youcancallmeben.robowidget.core.PublishGuard { false })
            assertEquals(Outcome.Refused("Not sent"), outcome)
            assertEquals(0, server.requestCount)
        }
    }

    private suspend fun execute(response: MockResponse): Outcome = MockWebServer().use { server ->
        server.enqueue(response)
        server.enqueue(MockResponse().setBody("""{"success":true}"""))
        val client = RoborockCloud.defaultClient().newBuilder()
            .callTimeout(1, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(request.newBuilder().url(server.url(request.url.encodedPath)).build())
            }.build()
        val outcome = RoborockCloud(client) { "fixture" }.runRoutine(fixtureSession(), "fixture")
        assertEquals(1, server.requestCount)
        val request = checkNotNull(server.takeRequest(1, TimeUnit.SECONDS))
        assertEquals("POST", request.method)
        assertEquals("/user/scene/fixture/execute", request.path)
        outcome
    }

    private val refused = Outcome.Refused("Failed. Refresh routines or log in again.")
}
