package design.youcancallmeben.robowidget.core

import kotlin.math.floor

/**
 * Hawk request signing for the RRIoT API surface, ported from
 * python-roborock's web_api/_hawk.py (Apache-2.0).
 *
 * prestr = u : s : nonce : ts : md5(path) : md5(params) or empty : md5(body or form) or empty
 * mac    = base64( HMAC-SHA256(key = h, prestr) )
 * header = Hawk id="{u}",s="{s}",ts="{ts}",nonce="{nonce}",mac="{mac}"
 */
object Hawk {
    fun mac(
        u: String,
        s: String,
        h: String,
        ts: Long,
        nonce: String,
        path: String,
        paramsDigest: String = "",
        payloadDigest: String = "",
    ): String {
        val prestr = listOf(
            u, s, nonce, ts.toString(), Digests.md5Hex(path), paramsDigest, payloadDigest,
        ).joinToString(":")
        return Digests.hmacSha256Base64(h, prestr)
    }

    /** md5 of sorted "k=v" joined with "&", or "" when there are no values. */
    fun paramsDigest(params: Map<String, String>?): String {
        if (params.isNullOrEmpty()) return ""
        return Digests.md5Hex(params.keys.sorted().joinToString("&") { "$it=${params[it]}" })
    }

    fun authorization(
        u: String,
        s: String,
        h: String,
        path: String,
        params: Map<String, String>? = null,
        nowSeconds: Long = floor(System.currentTimeMillis() / 1000.0).toLong(),
        nonce: String = Digests.randomNonce(),
    ): String {
        val mac = mac(u, s, h, nowSeconds, nonce, path, paramsDigest(params))
        return "Hawk id=\"$u\",s=\"$s\",ts=\"$nowSeconds\",nonce=\"$nonce\",mac=\"$mac\""
    }
}
