package design.youcancallmeben.robowidget

import android.content.Context
import android.util.AtomicFile
import design.youcancallmeben.robowidget.core.Digests
import kotlinx.serialization.Serializable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import design.youcancallmeben.robowidget.core.Session
import design.youcancallmeben.robowidget.core.RoborockCloud
import kotlinx.serialization.json.Json
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.BadPaddingException
import javax.crypto.IllegalBlockSizeException
import android.security.keystore.KeyPermanentlyInvalidatedException
import kotlinx.serialization.SerializationException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Login secrets at rest: one JSON blob, AES-256-GCM, key in Android Keystore,
 * fresh IV each write, file in noBackupFilesDir. A blob that cannot be
 * decrypted is deleted and reported as "logged out" — never a crash.
 */
class SecretsBox(context: Context) {
    private val baseFile = File(context.noBackupFilesDir, "secrets.dat")
    private val file = AtomicFile(baseFile)

    @Serializable
    private data class Contents(
        val installId: String,
        val session: Session? = null,
        val challenge: Challenge? = null,
    )

    @Serializable
    private data class Challenge(val email: String, val region: RoborockCloud.Region)
    private val sessionState = MutableStateFlow<Boolean?>(null)
    internal val sessionPresent = sessionState.asStateFlow()
    private val json = Json { ignoreUnknownKeys = true }

    companion object {
        private const val KEY_ALIAS = "robo_secrets"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val IV_LENGTH = 12
        private const val TAG_LENGTH_BITS = 128
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    @Synchronized
    fun save(session: Session) {
        val existing = contents()
        write(Contents(existing?.installId ?: Digests.randomAlnum(22), session))
        sessionState.value = true
    }

    @Synchronized
    fun deviceIdentifier(): String {
        contents()?.let { return it.installId }
        val created = Contents(Digests.randomAlnum(22))
        write(created)
        return created.installId
    }

    @Synchronized
    internal fun readChallenge(email: String): RoborockCloud.Region? =
        contents()?.challenge?.takeIf { it.email == email }?.region

    @Synchronized
    internal fun writeChallenge(email: String, region: RoborockCloud.Region?) {
        val existing = contents()
        if (existing == null && region == null) return
        val current = existing ?: Contents(Digests.randomAlnum(22))
        write(current.copy(challenge = region?.let { Challenge(email, it) }))
    }

    @Synchronized
    fun load(): Session? {
        val session = try {
            contents()?.session
        } catch (_: java.io.IOException) {
            null
        } catch (_: java.security.GeneralSecurityException) {
            null
        } catch (_: java.security.ProviderException) {
            null
        }
        sessionState.value = session != null
        return session
    }

    @Synchronized
    fun clear() {
        contents()?.let { write(it.copy(session = null, challenge = null)) }
        sessionState.value = false
    }

    private fun write(contents: Contents) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(json.encodeToString(Contents.serializer(), contents).toByteArray())
        val stream = file.startWrite()
        try {
            stream.write(cipher.iv + encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    private fun contents(): Contents? = try {
        val blob = file.readFully()
        if (blob.size < IV_LENGTH + TAG_LENGTH_BITS / 8) throw SerializationException("Truncated secrets")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_LENGTH_BITS, blob, 0, IV_LENGTH))
        val plain = cipher.doFinal(blob, IV_LENGTH, blob.size - IV_LENGTH)
        try {
            json.decodeFromString(Contents.serializer(), plain.toString(Charsets.UTF_8))
        } catch (_: IllegalArgumentException) {
            file.delete()
            null
        }
    } catch (e: java.io.FileNotFoundException) {
        if (baseFile.exists() || File(baseFile.path + ".bak").exists()) throw e
        null
    } catch (e: Exception) {
        val invalidated = generateSequence<Throwable>(e) { it.cause }
            .any { it is KeyPermanentlyInvalidatedException }
        when {
            invalidated -> {
                file.delete()
                KeyStore.getInstance(KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
            }
            e is BadPaddingException || e is IllegalBlockSizeException ||
                e is SerializationException -> file.delete()
            else -> throw e
        }
        null
    }
}
