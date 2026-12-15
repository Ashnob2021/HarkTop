package com.hark.danscanner

import android.util.Base64
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate

/**
 * Copied from DAN (CaStore.kt). A PEM bundle of the system's trusted roots, for the core's `SSL_CERT_FILE`.
 *
 * The core (BoringSSL) can also read /apex/com.android.conscrypt/cacerts as a hash
 * directory, but Android names those files by the old OpenSSL subject hash, so
 * lookups there can miss; a single PEM file has no such problem. Only the
 * "system:" entries of AndroidCAStore are written: a CA the user installed is
 * left out, so it cannot vouch for the WARP API or the DoH lookup.
 * Psiphon (Go) inherits the same variable from the core.
 */
object CaFile {
    fun write(dir: File): File? = try {
        val ks = KeyStore.getInstance("AndroidCAStore").apply { load(null) }
        val sb = StringBuilder()
        var n = 0
        for (alias in ks.aliases()) {
            if (!alias.startsWith("system:")) continue
            val cert = ks.getCertificate(alias) as? X509Certificate ?: continue
            sb.append("-----BEGIN CERTIFICATE-----\n")
            sb.append(Base64.encodeToString(cert.encoded, Base64.DEFAULT))
            sb.append("-----END CERTIFICATE-----\n")
            n++
        }
        if (n == 0) null else {
            dir.mkdirs()
            val out = File(dir, "cacerts.pem")
            val tmp = File(dir, "cacerts.pem.tmp")
            tmp.writeText(sb.toString())
            if (!tmp.renameTo(out)) { tmp.delete(); null } else out
        }
    } catch (_: Exception) {
        null
    }
}
