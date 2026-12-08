// Ported from SlipNet by anonvector, AGPL-3.0
// (app/src/main/java/app/slipnet/data/export/ConfigImporter.kt: parseAndImport,
// parseProfile and parseProfileV1..V30, parseResolvers, validateDnsttPublicKey;
// field layout from ConfigExporter.buildProfileData). Only the fields the
// resolver test needs are read; the checks that decide whether SlipNet
// accepts a dnstt/NoizDNS profile are kept.
package com.hark.resolver.core

/**
 * Reads a `slipnet://` profile link: `slipnet://` + base64 of a
 * pipe-delimited record whose first field is the format version (1..30,
 * newer versions are read like 30, as SlipNet does).
 *
 * Positions used: 1 tunnel type, 2 name, 3 domain, 4 resolvers, 8 port,
 * 11 dnstt public key, 12/13 SOCKS user/password, 22 DNS transport (v9+),
 * 27 dnstt authoritative mode (v13+), 36/37 hidden resolvers (v17+),
 * 39 DNS payload size (v18+).
 */
object SlipnetLink {
    const val SCHEME = "slipnet://"
    private const val ENCRYPTED_SCHEME = "slipnet-enc://"
    private const val BUNDLE_ENCRYPTED_SCHEME = "slipnet-bundle-enc://"

    enum class Error {
        EMPTY,
        NOT_A_LINK,
        /** slipnet-enc:// and bundles are encrypted with keys only SlipNet has. */
        ENCRYPTED,
        BAD_BASE64,
        UNSUPPORTED_VERSION,
        TOO_FEW_FIELDS,
        /** A SlipNet tunnel type this app cannot test (Slipstream, VayDNS, SSH, DoH, ...). */
        UNSUPPORTED_TYPE,
        UNKNOWN_TYPE,
        NAME_REQUIRED,
        DOMAIN_REQUIRED,
        RESOLVER_REQUIRED,
        BAD_PORT,
        BAD_PUBLIC_KEY,
    }

    sealed class Result {
        class Ok(
            val profile: TunnelProfile,
            val name: String,
            /** The profile uses DoT or DoH; this app tests plain DNS (UDP) resolvers instead. */
            val transportReplaced: Boolean,
        ) : Result()

        /** [detail] is the tunnel type or version string where relevant; never a secret. */
        class Failed(val error: Error, val detail: String = "") : Result()
    }

    private val MIN_FIELDS = mapOf(
        2 to 14, 3 to 17, 4 to 18, 5 to 20, 6 to 20, 7 to 21, 8 to 22, 9 to 23, 10 to 23,
        11 to 26, 12 to 27, 13 to 28, 14 to 31, 15 to 33, 16 to 33, 17 to 36,
    )
    private const val MIN_FIELDS_V18_UP = 38

    private val UNSUPPORTED_TYPES = setOf(
        "ss", "slipstream_ssh", "ssh", "doh", "snowflake", "naive_ssh", "naive",
        "socks5", "vaydns", "vaydns_ssh", "vless", "soar", "soar_ssh",
    )

    /** First usable dnstt/NoizDNS profile in [input] (one link per line); otherwise the first line's error. */
    fun parse(input: String): Result {
        val lines = input.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return Result.Failed(Error.EMPTY)
        var first: Result.Failed? = null
        for (line in lines) {
            when (val r = parseLine(line)) {
                is Result.Ok -> return r
                is Result.Failed -> if (first == null) first = r
            }
        }
        return first!!
    }

    fun parseLine(line: String): Result {
        if (line.startsWith(BUNDLE_ENCRYPTED_SCHEME, true) || line.startsWith(ENCRYPTED_SCHEME, true)) return Result.Failed(Error.ENCRYPTED)
        if (!line.startsWith(SCHEME, ignoreCase = true)) return Result.Failed(Error.NOT_A_LINK)
        val bytes = Base64Std.decode(line.substring(SCHEME.length)) ?: return Result.Failed(Error.BAD_BASE64)
        return parseRecord(String(bytes, Charsets.UTF_8))
    }

    fun parseRecord(data: String): Result {
        var f = data.split("|")
        val versionText = f[0]
        val v = when (val n = versionText.toIntOrNull()) {
            null -> return Result.Failed(Error.UNSUPPORTED_VERSION, versionText.take(8))
            in 1..30 -> n
            else -> if (n > 30) 30 else return Result.Failed(Error.UNSUPPORTED_VERSION, versionText.take(8))
        }
        if (v == 1) {
            // v1 only ever carried Slipstream ("ss").
            if (f.size < 11) return Result.Failed(Error.TOO_FEW_FIELDS)
            return Result.Failed(if (f[1] == "ss") Error.UNSUPPORTED_TYPE else Error.UNKNOWN_TYPE, f[1].take(20))
        }
        val min = MIN_FIELDS[v] ?: MIN_FIELDS_V18_UP
        if (f.size < min) return Result.Failed(Error.TOO_FEW_FIELDS)

        // v17+: hidden resolvers stand in for position 4.
        if (v >= 17 && f.size > 37 && f[36] == "1" && f[37].isNotBlank()) f = f.toMutableList().also { it[4] = f[37] }

        val typeText = f[1]
        val (type, ssh) = when (typeText) {
            "dnstt" -> TunnelType.DNSTT to false
            "dnstt_ssh" -> TunnelType.DNSTT to true
            "sayedns" -> TunnelType.NOIZDNS to false
            "sayedns_ssh" -> TunnelType.NOIZDNS to true
            in UNSUPPORTED_TYPES -> return Result.Failed(Error.UNSUPPORTED_TYPE, typeText)
            else -> return Result.Failed(Error.UNKNOWN_TYPE, typeText.take(20))
        }
        val name = f[2]
        val domain = f[3]
        val transportText = if (v >= 9) f[22] else "udp"
        val isDoh = transportText == "doh"
        if (name.isBlank()) return Result.Failed(Error.NAME_REQUIRED)
        if (domain.isBlank()) return Result.Failed(Error.DOMAIN_REQUIRED)
        if (parseResolverCount(f[4]) == 0 && !isDoh) return Result.Failed(Error.RESOLVER_REQUIRED)
        val port = f[8].toIntOrNull() ?: 1080
        if (port !in 1..65535) return Result.Failed(Error.BAD_PORT)
        val key = f[11].trim()
        if (!TunnelProfile.isValidPublicKey(key)) return Result.Failed(Error.BAD_PUBLIC_KEY)

        val transport = if (transportText == "tcp") DnsTransport.TCP else DnsTransport.UDP
        val profile = TunnelProfile(
            domain = domain.trim(),
            publicKey = key,
            type = type,
            ssh = ssh,
            socksUser = f[12].takeIf { it.isNotBlank() },
            socksPass = f[13].takeIf { it.isNotBlank() },
            payloadSize = if (v >= 18 && f.size > 39) f[39].toIntOrNull()?.coerceAtLeast(0) ?: 0 else 0,
            authoritative = v >= 13 && f[27] == "1",
            transport = transport,
        )
        return Result.Ok(profile, name, transportReplaced = transportText == "dot" || isDoh)
    }

    /** SlipNet's parseResolvers: "host:port[:auth]" entries separated by commas. */
    internal fun parseResolverCount(text: String): Int {
        if (text.isBlank()) return 0
        return text.split(",").count { r ->
            val parts = r.split(":")
            parts.size >= 2 && parts[0].isNotBlank() && (parts[1].toIntOrNull() ?: 53) in 1..65535
        }
    }
}

/** RFC 4648 base64 decoding (standard alphabet, padding optional, whitespace ignored), like android.util.Base64.DEFAULT. */
object Base64Std {
    private val table = IntArray(128) { -1 }.also { t ->
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".forEachIndexed { i, c -> t[c.code] = i }
    }

    fun decode(text: String): ByteArray? {
        val s = text.filterNot { it.isWhitespace() }.trimEnd('=')
        if (s.length % 4 == 1) return null
        val out = java.io.ByteArrayOutputStream(s.length * 3 / 4)
        var buf = 0
        var bits = 0
        for (c in s) {
            val v = if (c.code < 128) table[c.code] else -1
            if (v < 0) return null
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buf shr bits) and 0xff)
            }
        }
        return out.toByteArray()
    }

    fun encode(data: ByteArray): String {
        val a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val sb = StringBuilder((data.size + 2) / 3 * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xff
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xff else -1
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xff else -1
            sb.append(a[b0 shr 2])
            sb.append(a[((b0 and 3) shl 4) or (if (b1 < 0) 0 else b1 shr 4)])
            sb.append(if (b1 < 0) '=' else a[((b1 and 15) shl 2) or (if (b2 < 0) 0 else b2 shr 6)])
            sb.append(if (b2 < 0) '=' else a[b2 and 63])
            i += 3
        }
        return sb.toString()
    }
}
