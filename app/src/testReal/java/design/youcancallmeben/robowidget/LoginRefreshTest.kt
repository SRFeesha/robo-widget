package design.youcancallmeben.robowidget

import design.youcancallmeben.robowidget.core.*
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.*
import org.junit.Test

class LoginRefreshTest {
    private val email = "fixture"
    private val clientId = ClientId.headerClientId(email, "install")
    private val fullRegion = """{"code":200,"data":{"url":"https://region.invalid","country":"DE","countrycode":"49"}}"""
    private val partialRegion = """{"code":200,"data":{"url":"https://region.invalid","country":"DE","countrycode":null}}"""
    private val loginReply = """{"code":200,"data":{"token":"fixture","rriot":{"u":"u","s":"s","h":"h","k":"k","r":{"a":"https://api.invalid/","m":"ssl://mqtt.invalid"}}}}"""

    private fun cloud(server: MockWebServer) = RoborockCloud(
        RoborockCloud.defaultClient().newBuilder()
            .readTimeout(300, java.util.concurrent.TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val request = chain.request()
                val path = request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: "")
                chain.proceed(request.newBuilder().url(server.url(path)).header("fixture-host", request.url.host).build())
            }.build(),
    ) { "install" }

    private fun MockWebServer.add(vararg replies: String) = replies.forEach { enqueue(MockResponse().setBody(it)) }

    @Test fun fallsThroughNullCountryAndRetriesNextDiscoveryAfter3030() = runTest {
        MockWebServer().use { server ->
            server.add(
                """{"code":200,"data":{"url":"https://wrong.invalid","country":null,"countrycode":null}}""",
                fullRegion, """{"code":3030}""", fullRegion, """{"code":200}""",
            )
            cloud(server).sendCode(email)
            val requested = List(5) { server.takeRequest() }
            assertEquals(listOf("usiot.roborock.com", "euiot.roborock.com", "region.invalid", "cniot.roborock.com", "region.invalid"),
                requested.map { it.getHeader("fixture-host") })
            assertNull(requested.first().getHeader("header_clientid"))
            assertEquals(clientId, requested.last().getHeader("header_clientid"))
            assertEquals("/api/v4/email/code/send", requested.last().path)
        }
    }

    @Test fun partialCountryUsesV1SendAndLogin() = runTest {
        MockWebServer().use { server ->
            server.add(partialRegion, """{"code":200}""", loginReply)
            val api = cloud(server)
            api.sendCode(email)
            api.login(email, "1234")
            server.takeRequest()
            val send = server.takeRequest()
            val login = server.takeRequest()
            assertTrue(send.path!!.startsWith("/api/v1/sendEmailCode"))
            assertTrue(login.path!!.startsWith("/api/v1/loginWithCode"))
            assertEquals("AUTH_EMAIL_CODE", login.requestUrl?.queryParameter("verifycodetype"))
            assertEquals(clientId, login.getHeader("header_clientid"))
        }
    }

    @Test fun v4TermsNetworkFailureUsesFallbackAndRequiredHeaders() = runTest {
        MockWebServer().use { server ->
            server.add(fullRegion, """{"code":200,"data":{"k":"signed"}}""")
            server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
            server.add(loginReply)
            cloud(server).login(email, "1234")
            val discovery = server.takeRequest()
            val sign = server.takeRequest()
            val terms = server.takeRequest()
            val login = server.takeRequest()
            assertNull(discovery.getHeader("header_clientid"))
            assertEquals(clientId, sign.getHeader("header_clientid"))
            assertNull(terms.getHeader("header_clientid"))
            assertEquals(clientId, login.getHeader("header_clientid"))
            assertEquals(sign.requestUrl?.queryParameter("s"), login.getHeader("x-mercy-ks"))
            assertEquals("signed", login.getHeader("x-mercy-k"))
            assertEquals("4.54.02", login.getHeader("header_appversion"))
            assertTrue(login.body.readUtf8().contains("majorVersion=14&minorVersion=0"))
        }
    }

    @Test fun mapsLoginAndDeviceErrors() = runTest {
        val expected = mapOf(
            2003 to RoborockCloud.CloudError.InvalidEmail, 2008 to RoborockCloud.CloudError.NoAccount,
            3039 to RoborockCloud.CloudError.NoAccount, 2018 to RoborockCloud.CloudError.WrongCode,
            3006 to RoborockCloud.CloudError.InvalidUserAgreement, 3009 to RoborockCloud.CloudError.NoUserAgreement,
            9002 to RoborockCloud.CloudError.TooManyCodes,
        )
        for ((code, error) in expected) MockWebServer().use { server ->
            server.add(partialRegion, """{"code":$code}""")
            assertEquals(error, runCatching { cloud(server).login(email, "1234") }.exceptionOrNull())
        }
        MockWebServer().use { server ->
            server.add(partialRegion, """{"code":9876}""", """{"code":2010}""")
            val api = cloud(server)
            assertEquals("Roborock refused this (code 9876)", (runCatching { api.login(email, "1234") }.exceptionOrNull() as RoborockCloud.CloudError).userMessage)
            assertEquals(RoborockCloud.CloudError.LoginExpired, runCatching {
                api.devices(fixtureSession().copy(loginBaseUrl = "https://region.invalid"))
            }.exceptionOrNull())
        }
    }

    @Test fun non200HasItsOwnError() = runTest {
        MockWebServer().use { server ->
            server.add(partialRegion)
            server.enqueue(MockResponse().setResponseCode(503))
            val error = runCatching { cloud(server).login(email, "1234") }.exceptionOrNull() as RoborockCloud.CloudError
            assertEquals("Roborock returned HTTP 503.", error.userMessage)
        }
    }

    @Test fun refreshToleratesNullsAndSkipsUnsupportedOrUnkeyedDevices() = runTest {
        MockWebServer().use { server ->
            server.add(
                """{"code":200,"data":{"rrHomeId":1}}""",
                """{"success":true,"result":{"devices":[{"duid":"a","pv":"1.0","localKey":null},{"duid":"b","pv":"A01"},{"duid":"c","pv":"1.0","localKey":"fixture"}],"receivedDevices":null}}""",
                """{"success":true,"result":[{"id":1,"name":"Fixture routine"}]}""",
            )
            val api = cloud(server)
            val session = fixtureSession().copy(apiUrl = "https://api.invalid/", loginBaseUrl = "https://region.invalid", email = email)
            assertEquals(listOf("c"), api.devices(session).map { it.duid })
            assertEquals(listOf("1" to "Fixture routine"), api.routines(session, "c"))
            val home = server.takeRequest()
            assertEquals(clientId, home.getHeader("header_clientid"))
            assertEquals("fixture", home.getHeader("Authorization"))
            val devices = server.takeRequest()
            assertEquals("/v3/user/homes/1", devices.path)
            assertTrue(devices.getHeader("Authorization")!!.startsWith("Hawk "))
            assertEquals("/user/scene/device/c", server.takeRequest().path)
        }
    }
}
