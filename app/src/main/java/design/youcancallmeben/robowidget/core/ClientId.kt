package design.youcancallmeben.robowidget.core

import java.util.Base64

/**
 * `header_clientid`: base64 of MD5(email + device identifier), where the
 * identifier is generated once per install. Ported from python-roborock's
 * web_api/_base.py (Apache-2.0).
 */
object ClientId {
    fun headerClientId(email: String, deviceIdentifier: String): String {
        val digest = Digests.md5((email + deviceIdentifier).toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(digest)
    }
}
