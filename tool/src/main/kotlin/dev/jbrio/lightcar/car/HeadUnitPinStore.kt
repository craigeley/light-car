package dev.jbrio.lightcar.car

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * Learned head-unit certificates for Wi-Fi connections.
 *
 * Each host:port is pinned to the SHA-256 fingerprint of the certificate the
 * head unit presents on its first successful TLS handshake. A later connection
 * to the same address must present that certificate again. The file lives in
 * the app's private files directory and is excluded from backups.
 */
class HeadUnitPinStore(private val file: File) {
    // All instances in this process address the same app-private pin file.
    private val lock: Any get() = STORE_LOCK

    fun fingerprint(hostKey: String): String? = synchronized(lock) {
        read()[encodeKey(hostKey)]
    }

    fun count(): Int = synchronized(lock) { read().size }

    /**
     * Saves [fingerprint] the first time [hostKey] is seen. Returns false if a
     * different fingerprint is already saved, so a first-connect race cannot
     * overwrite an established pin.
     */
    fun remember(hostKey: String, fingerprint: String): Boolean = synchronized(lock) {
        val key = encodeKey(hostKey)
        val normalized = normalizeFingerprint(fingerprint)
        val entries = read().toMutableMap()
        val existing = entries[key]
        if (existing != null) return@synchronized existing == normalized
        entries[key] = normalized
        write(entries)
    }

    fun forgetAll(): Boolean {
        synchronized(lock) {
            val deleted = !file.exists() || runCatching { file.delete() }.getOrDefault(false)
            runCatching { File(file.parentFile, "${file.name}.tmp").delete() }
            return deleted && !file.exists()
        }
    }

    private fun read(): Map<String, String> {
        if (!file.exists()) return emptyMap()
        check(file.isFile) { "Saved Wi-Fi head-unit pins are not a readable file; clear them in Certificate settings" }
        val lines = runCatching { file.readLines() }.getOrElse {
            throw IllegalStateException("Could not read saved Wi-Fi head-unit pins; clear them in Certificate settings", it)
        }
        check(lines.isNotEmpty()) { "Saved Wi-Fi head-unit pins are empty or damaged; clear them in Certificate settings" }
        return buildMap {
            lines.forEach { line ->
                val tab = line.indexOf('\t')
                check(tab > 0 && tab < line.lastIndex) {
                    "Saved Wi-Fi head-unit pins are damaged; clear them in Certificate settings"
                }
                val key = line.substring(0, tab)
                val value = normalizeFingerprint(line.substring(tab + 1))
                check(key.isNotBlank() && value.isNotBlank()) {
                    "Saved Wi-Fi head-unit pins are damaged; clear them in Certificate settings"
                }
                check(put(key, value) == null) {
                    "Saved Wi-Fi head-unit pins contain duplicate entries; clear them in Certificate settings"
                }
            }
        }
    }

    private fun write(entries: Map<String, String>): Boolean =
        runCatching {
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            try {
                temp.writeText(entries.entries.joinToString("\n") { (key, value) -> "$key\t$value" } + "\n")
                Files.move(
                    temp.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
                true
            } finally {
                temp.delete()
            }
        }.getOrDefault(false)

    private fun encodeKey(hostKey: String): String =
        hostKey.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    companion object {
        private val STORE_LOCK = Any()
        const val FILE_NAME: String = "headunit-pins.txt"

        fun normalizeFingerprint(fingerprint: String): String =
            fingerprint.trim().uppercase()

        fun fingerprint(certificate: X509Certificate): String =
            MessageDigest.getInstance("SHA-256")
                .digest(certificate.encoded)
                .joinToString(":") { "%02X".format(it) }
    }
}

/**
 * Trust manager for the phone's TLS server on Wi-Fi.
 *
 * Before a head unit is pinned, any certificate is accepted for the first
 * handshake and the session records its fingerprint. Once pinned, a different
 * certificate is rejected before application data is exchanged. Head units
 * that present no certificate still connect but stay unpinned, which is
 * logged on every session.
 */
class PinnedHeadUnitTrustManager(
    private val expectedFingerprint: String? = null,
) : X509TrustManager {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val expected = expectedFingerprint ?: return
        val certificate = chain?.firstOrNull()
            ?: throw CertificateException("Head unit did not present a certificate for its saved pin")
        val actual = HeadUnitPinStore.fingerprint(certificate)
        if (!actual.equals(expected, ignoreCase = true)) {
            throw CertificateException(
                "Head unit certificate does not match its saved pin " +
                    "(${expected.take(17)}... expected, ${actual.take(17)}... received). " +
                    "Forget saved Wi-Fi head units under Settings > Certificate and reconnect to trust the new certificate.",
            )
        }
    }

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        checkClientTrusted(chain, authType)
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}
