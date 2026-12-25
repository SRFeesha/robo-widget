package design.youcancallmeben.robowidget.core

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resumeWithException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Roborock cloud HTTP API, ported from python-roborock 7.41.0
 * (web_api/_base.py, _request.py, auth.py, homes.py, scenes.py; Apache-2.0).
 *
 * Only what this app needs: region lookup, email code, v4 login with v1
 * fallback, home id, device list, routines, run routine.
 */
class RoborockCloud(
    private val client: OkHttpClient = defaultClient(),
    private val readChallenge: (String) -> Region? = { null },
    private val writeChallenge: (String, Region?) -> Unit = { _, _ -> },
    private val deviceIdentifier: suspend () -> String,
) {
    companion object {
        val LOGIN_BASE_URLS = listOf(
            "https://usiot.roborock.com",
            "https://euiot.roborock.com",
            "https://cniot.roborock.com",
            "https://ruiot.roborock.com",
        )
        const val AGREEMENT_MAJOR_FALLBACK = 14
        const val AGREEMENT_MINOR_FALLBACK = 0

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            // Never send twice: no silent retries, no redirect following.
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val json = Json { ignoreUnknownKeys = true }
    private var codeRegion: Pair<String, Region>? = null

    /** Errors the UI understands; messages are ours, never raw server text. */
    sealed class CloudError(val userMessage: String) : Exception() {
        data object InvalidEmail : CloudError("That email does not look right.")
        data object NoAccount : CloudError("No Roborock account for this email.")
        data object TooManyCodes : CloudError("Too many codes asked for. Try again later.")
        data object WrongCode : CloudError("That code was not accepted. Try again.")
        data object NoUserAgreement : CloudError("Accept the user agreement in the Roborock app first.")
        data object InvalidUserAgreement : CloudError("Accept the agreement again in the Roborock app (or this is a Mi Home account).")
        data object LoginExpired : CloudError(UserMessages.LOG_IN)
        data object RateLimited : CloudError("Too many requests. Try again later.")
        class Refusal(code: Int) : CloudError("Roborock refused this (code $code)")
        class Unclear : CloudError(UserMessages.FAILED_REFRESH)
        class Network(message: String) : CloudError(message)
        class HttpStatus(code: Int) : CloudError("Roborock returned HTTP $code.")
    }

    @kotlinx.serialization.Serializable
    data class Region(val baseUrl: String, val country: String?, val countryCode: String?, val discoveryUrl: String)

    private suspend fun clientId(email: String) = ClientId.headerClientId(email, deviceIdentifier())

    private fun parseObject(body: String?): JsonObject =
        body?.let { runCatching { json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: throw CloudError.Unclear()

    private suspend fun http(request: Request, httpClient: OkHttpClient = client): Pair<Int, String?> = suspendCancellableCoroutine { continuation ->
        val call = httpClient.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) {
                val result = runCatching { response.use { it.code to it.body.string() } }
                continuation.resumeWith(result)
            }
        })
    }

    private fun postForm(url: String, headers: Map<String, String>, form: Map<String, String>): Request =
        Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(FormBody.Builder().apply { form.forEach { (k, v) -> add(k, v) } }.build())
            .build()

    private fun postQuery(url: String, headers: Map<String, String>, params: Map<String, String>): Request {
        val u = url.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return Request.Builder().url(u).apply { headers.forEach { (k, v) -> header(k, v) } }
            .post(ByteArray(0).toRequestBody()).build()
    }

    private fun get(url: String, headers: Map<String, String>, params: Map<String, String> = emptyMap()): Request {
        val u = url.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        return Request.Builder().url(u).apply { headers.forEach { (k, v) -> header(k, v) } }.get().build()
    }

    /** POST /api/v1/getUrlByEmail across the regional login servers. */
    private suspend fun findRegion(email: String, baseUrls: List<String> = LOGIN_BASE_URLS): Region {
        var httpFailure: Int? = null
        for (iotUrl in baseUrls) {
            val (code, body) = http(
                postQuery(
                    "$iotUrl/api/v1/getUrlByEmail", emptyMap(),
                    mapOf("email" to email, "needtwostepauth" to "false"),
                ),
            )
            if (code != 200) {
                httpFailure = code
                continue
            }
            val obj = parseObject(body)
            when (obj["code"]?.jsonPrimitive?.int) {
                200 -> {
                    val data = obj["data"]?.jsonObject ?: throw CloudError.Unclear()
                    val country = data["country"]?.jsonPrimitive?.contentOrNull
                    val countryCode = data["countrycode"]?.jsonPrimitive?.contentOrNull
                    val url = data["url"]?.jsonPrimitive?.contentOrNull
                    if (url != null && url.startsWith("https://") && (country != null || countryCode != null)) {
                        return Region(url.trimEnd('/'), country, countryCode, iotUrl)
                    }
                }
                2003 -> throw CloudError.InvalidEmail
                1001 -> throw CloudError.Network("Check the email address.")
                2008, 3039 -> throw CloudError.NoAccount
                else -> throw CloudError.Refusal(obj["code"]?.jsonPrimitive?.int ?: throw CloudError.Unclear())
            }
        }
        httpFailure?.let { throw CloudError.HttpStatus(it) }
        throw CloudError.NoAccount
    }

    /** POST /api/v4/email/code/send (v1 fallback when the region has no country). */
    suspend fun sendCode(email: String) {
        codeRegion = null
        writeChallenge(email, null)
        requestCode(email, LOGIN_BASE_URLS)
    }

    private suspend fun requestCode(email: String, baseUrls: List<String>) {
        val region = findRegion(email, baseUrls)
        if (region.country == null || region.countryCode == null) {
            // Old v1 flow, no country needed.
            val (code, body) = http(
                postQuery(
                    "${region.baseUrl}/api/v1/sendEmailCode", mapOf("header_clientid" to clientId(email)),
                    mapOf("username" to email, "type" to "auth"),
                ),
            )
            checkCode(code, body, 2008 to CloudError.NoAccount, 9002 to CloudError.TooManyCodes)
            rememberChallenge(email, region)
            return
        }
        val (code, body) = http(
            postForm(
                "${region.baseUrl}/api/v4/email/code/send",
                mapOf(
                    "header_clientid" to clientId(email),
                    "Content-Type" to "application/x-www-form-urlencoded",
                    "header_clientlang" to "en",
                ),
                mapOf("email" to email, "type" to "login", "platform" to ""),
            ),
        )
        val obj = runCatching { parseObject(body) }.getOrNull()
        val remaining = baseUrls.dropWhile { it != region.discoveryUrl }.drop(1)
        if (code == 200 && obj?.get("code")?.jsonPrimitive?.int == 3030 && remaining.isNotEmpty()) {
            // Account lives on the next region.
            return requestCode(email, remaining)
        }
        checkCode(code, body, 2008 to CloudError.NoAccount, 9002 to CloudError.TooManyCodes)
        rememberChallenge(email, region)
    }

    private fun rememberChallenge(email: String, region: Region) {
        codeRegion = email to region
        writeChallenge(email, region)
    }

    private fun checkCode(httpCode: Int, body: String?, vararg mapped: Pair<Int, CloudError>) {
        if (httpCode != 200) throw CloudError.HttpStatus(httpCode)
        val obj = parseObject(body)
        val responseCode = obj["code"]?.jsonPrimitive?.int ?: throw CloudError.Unclear()
        if (responseCode == 200) return
        mapped.toMap()[responseCode]?.let { throw it }
        throw CloudError.Refusal(responseCode)
    }

    private suspend fun signKey(baseUrl: String, email: String, s: String): String {
        val (code, body) = http(
            postQuery(
                "$baseUrl/api/v3/key/sign", mapOf("header_clientid" to clientId(email)),
                mapOf("s" to s),
            ),
        )
        checkCode(code, body)
        return parseObject(body)["data"]?.jsonObject?.get("k")?.jsonPrimitive?.contentOrNull
            ?: throw CloudError.Unclear()
    }

    private suspend fun agreementVersions(baseUrl: String, country: String): Pair<Int, Int> {
        val fallback = AGREEMENT_MAJOR_FALLBACK to AGREEMENT_MINOR_FALLBACK
        val (status, body) = try {
            http(get(
                "$baseUrl/api/v3/app/agreement/latest", mapOf("header_clientlang" to "en"),
                mapOf("country" to country),
            ))
        } catch (_: IOException) {
            return fallback
        }
        if (status != 200) return fallback
        return runCatching {
            val data = parseObject(body)["data"]?.jsonObject
            val major = data?.get("majorVersion")?.jsonPrimitive?.int
            val minor = data?.get("minorVersion")?.jsonPrimitive?.int
            if (major != null && minor != null) major to minor else null
        }.getOrNull() ?: fallback
    }

    /** Log in with the emailed code; returns the session secrets. */
    suspend fun login(email: String, code: String): Session {
        val region = codeRegion?.takeIf { it.first == email }?.second ?: readChallenge(email) ?: findRegion(email)
        if (region.country == null || region.countryCode == null) {
            return loginV1(region, email, code)
        }
        val ks = Digests.randomAlnum(16)
        val k = signKey(region.baseUrl, email, ks)
        val (major, minor) = agreementVersions(region.baseUrl, region.country)
        val headers = mapOf(
            "x-mercy-ks" to ks,
            "x-mercy-k" to k,
            "Content-Type" to "application/x-www-form-urlencoded",
            "header_clientlang" to "en",
            "header_appversion" to "4.54.02",
            "header_phonesystem" to "iOS",
            "header_phonemodel" to "iPhone16,1",
            "header_clientid" to clientId(email),
        )
        val form = mapOf(
            "country" to region.country,
            "countryCode" to region.countryCode,
            "email" to email,
            "code" to code,
            "majorVersion" to major.toString(),
            "minorVersion" to minor.toString(),
        )
        val (httpCode, body) = http(postForm("${region.baseUrl}/api/v4/auth/email/login/code", headers, form))
        checkLogin(httpCode, body)
        val session = sessionFrom(parseObject(body)["data"]?.jsonObject ?: throw CloudError.Unclear(), email)
        return session.copy(loginBaseUrl = region.baseUrl)
    }

    private suspend fun loginV1(region: Region, email: String, code: String): Session {
        val (httpCode, body) = http(
            postQuery(
                "${region.baseUrl}/api/v1/loginWithCode", mapOf("header_clientid" to clientId(email)),
                mapOf("username" to email, "verifycode" to code, "verifycodetype" to "AUTH_EMAIL_CODE"),
            ),
        )
        checkLogin(httpCode, body)
        return sessionFrom(parseObject(body)["data"]?.jsonObject ?: throw CloudError.Unclear(), email)
            .copy(loginBaseUrl = region.baseUrl)
    }

    private fun checkLogin(httpCode: Int, body: String?) {
        if (httpCode != 200) throw CloudError.HttpStatus(httpCode)
        val obj = parseObject(body)
        when (val code = obj["code"]?.jsonPrimitive?.int) {
            200 -> return
            2018 -> throw CloudError.WrongCode
            3009 -> throw CloudError.NoUserAgreement
            3006 -> throw CloudError.InvalidUserAgreement
            3039, 2008 -> throw CloudError.NoAccount
            2003 -> throw CloudError.InvalidEmail
            9002 -> throw CloudError.TooManyCodes
            null -> throw CloudError.Unclear()
            else -> throw CloudError.Refusal(code)
        }
    }

    private fun sessionFrom(data: JsonObject, email: String): Session {
        val rriot = data["rriot"]?.jsonObject ?: throw CloudError.Unclear()
        val ref = rriot["r"]?.jsonObject ?: throw CloudError.Unclear()
        return Session(
            email = email,
            token = data["token"]?.jsonPrimitive?.content ?: throw CloudError.Unclear(),
            rriotU = rriot["u"]?.jsonPrimitive?.content ?: throw CloudError.Unclear(),
            rriotS = rriot["s"]?.jsonPrimitive?.content ?: throw CloudError.Unclear(),
            rriotH = rriot["h"]?.jsonPrimitive?.content ?: throw CloudError.Unclear(),
            rriotK = rriot["k"]?.jsonPrimitive?.content ?: throw CloudError.Unclear(),
            apiUrl = ref["a"]?.jsonPrimitive?.contentOrNull ?: throw CloudError.Unclear(),
            mqttUrl = ref["m"]?.jsonPrimitive?.contentOrNull ?: throw CloudError.Unclear(),
            duid = "",
            localKey = "",
            deviceName = "",
        )
    }

    /** GET /api/v1/getHomeDetail on the regional server. */
    private suspend fun homeId(session: Session): String {
        val (code, body) = http(
            get("${session.loginBaseUrl}/api/v1/getHomeDetail", mapOf("Authorization" to session.token, "header_clientid" to clientId(session.email))),
        )
        if (code != 200) throw CloudError.HttpStatus(code)
        val obj = parseObject(body)
        when (val code = obj["code"]?.jsonPrimitive?.int) {
            200 -> return obj["data"]?.jsonObject?.get("rrHomeId")?.jsonPrimitive?.contentOrNull
                ?: throw CloudError.Unclear()
            2010 -> throw CloudError.LoginExpired
            null -> throw CloudError.Unclear()
            else -> throw CloudError.Refusal(code)
        }
    }

    private fun hawkHeaders(session: Session, path: String): Map<String, String> =
        mapOf("Authorization" to Hawk.authorization(session.rriotU, session.rriotS, session.rriotH, path))

    private suspend fun apiGet(session: Session, path: String): JsonObject {
        val (code, body) = http(get(session.apiUrl.trimEnd('/') + path, hawkHeaders(session, path)))
        if (code != 200) throw CloudError.HttpStatus(code)
        val obj = parseObject(body)
        if (obj["success"]?.jsonPrimitive?.boolean != true) throw CloudError.Unclear()
        return obj
    }

    /** Devices of the home: own first, then shared ones. */
    suspend fun devices(session: Session): List<DeviceInfo> {
        val hid = homeId(session)
        val obj = apiGet(session, "/v3/user/homes/$hid")
        val result = obj["result"]?.jsonObject ?: throw CloudError.Unclear()
        val devices = listOf("devices", "receivedDevices", "received_devices").flatMap {
            (result[it] as? kotlinx.serialization.json.JsonArray).orEmpty()
        }
        return devices.mapNotNull { element ->
            val device = element as? JsonObject ?: return@mapNotNull null
            val pv = device["pv"]?.jsonPrimitive?.contentOrNull
            if (pv != "1.0") return@mapNotNull null
            val key = device["localKey"]?.jsonPrimitive?.contentOrNull
                ?: device["local_key"]?.jsonPrimitive?.contentOrNull
                ?: return@mapNotNull null
            val id = device["duid"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            DeviceInfo(
                duid = id,
                name = device["name"]?.jsonPrimitive?.contentOrNull ?: "Vacuum",
                localKey = key,
                pv = pv,
                online = device["online"]?.jsonPrimitive?.contentOrNull?.let { it == "true" || it == "1" },
            )
        }.distinctBy { it.duid }
    }

    /** Routines ("scenes") of one device. */
    suspend fun routines(session: Session, duid: String): List<Pair<String, String>> {
        val obj = apiGet(session, "/user/scene/device/$duid")
        val result = obj["result"]?.jsonArray ?: throw CloudError.Unclear()
        return result.map {
            val s = it.jsonObject
            (s["id"]?.jsonPrimitive?.content ?: throw CloudError.Unclear()) to
                (s["name"]?.jsonPrimitive?.content ?: throw CloudError.Unclear())
        }
    }

    /**
     * Run one routine. Maps every transport outcome per spec.md: never claim
     * success on anything but success == true; timeouts after sending began and
     * replies we cannot read are Unconfirmed; failures before the request went out are Refused.
     */
    suspend fun runRoutine(session: Session, routineId: String, guard: PublishGuard = PublishGuard.Allow): Outcome {
        val path = "/user/scene/${routineId.toHttpPathSegment()}/execute"
        val body = object : okhttp3.RequestBody() {
            override fun contentType(): okhttp3.MediaType? = null
            override fun contentLength() = 0L
            override fun isOneShot() = true
            override fun writeTo(sink: okio.BufferedSink) = Unit
        }
        val url = session.apiUrl.trimEnd('/') + path
        val request = Request.Builder().url(url)
            .header("Authorization", hawkHeaders(session, path).getValue("Authorization"))
            .post(body).build()
        val started = java.util.concurrent.atomic.AtomicBoolean()
        val sendClient = client.newBuilder().addNetworkInterceptor { chain ->
            val allowed = kotlinx.coroutines.runBlocking { guard.publish {} }
            if (!allowed) throw SendRefused(UserMessages.NOT_SENT)
            if (chain.call().isCanceled()) throw IOException("Request cancelled")
            chain.proceed(chain.request())
        }.eventListener(object : okhttp3.EventListener() {
            override fun requestHeadersStart(call: okhttp3.Call) { started.set(true) }
        }).build()
        return try {
            val (code, response) = http(request, sendClient)
            when {
                code in 500..599 -> Outcome.Unconfirmed
                code != 200 -> Outcome.Refused(UserMessages.FAILED_REFRESH)
                else -> when (parseObject(response)["success"]) {
                    kotlinx.serialization.json.JsonPrimitive(true) -> Outcome.Accepted
                    kotlinx.serialization.json.JsonPrimitive(false) -> Outcome.Refused(UserMessages.FAILED_REFRESH)
                    else -> Outcome.Unconfirmed
                }
            }
        } catch (e: CloudError.Unclear) {
            Outcome.Unconfirmed
        } catch (e: SendRefused) {
            Outcome.Refused(e.reason)
        } catch (e: IOException) {
            if (started.get()) Outcome.Unconfirmed
            else if (e is javax.net.ssl.SSLException) Outcome.Refused(UserMessages.FAILED)
            else Outcome.Refused(UserMessages.NO_INTERNET)
        }
    }

    private fun String.toHttpPathSegment(): String =
        okhttp3.HttpUrl.Builder().scheme("https").host("example.invalid")
            .addPathSegment(this).build().encodedPathSegments.single()
}
