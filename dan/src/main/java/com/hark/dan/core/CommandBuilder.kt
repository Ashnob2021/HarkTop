package com.hark.dan.core

sealed class BuildResult {
    data class Ok(val args: List<String>) : BuildResult()
    data class Error(val message: String) : BuildResult()
}

/**
 * Turns [CoreOptions] into the core's argument list (without the executable).
 *
 * Every question the core can ask on a terminal (protocol, scan mode, IP version,
 * quick reconnect, HTTP/2 vs HTTP/3) is answered by a flag here, so nothing waits
 * on standard input.
 */
object CommandBuilder {

    private val HOST_NAME = Regex("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*$")

    fun build(o: CoreOptions, env: SessionEnv): BuildResult {
        if (env.socksPort !in 1024..65535) return BuildResult.Error("bad SOCKS port ${env.socksPort}")
        val sniNames = o.masqueSni.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (sniNames.any { !it.matches(HOST_NAME) }) {
            return BuildResult.Error("masque-sni: host names (or auto), separated by commas")
        }
        val extra = when (val t = ExtraFlags.parse(o.extraFlags)) {
            is ExtraFlags.Result.Ok -> t.tokens
            is ExtraFlags.Result.Error -> return BuildResult.Error(t.message)
        }

        val a = ArrayList<String>()
        a += listOf("--config", env.configPath)
        a += listOf("--native-lib-dir", env.nativeLibDir)
        a += listOf("--bind", "127.0.0.1:${env.socksPort}")
        a += "-4"

        when (o.mode) {
            Mode.MASQUE_H3 -> a += listOf("--masque", "--h3")
            Mode.MASQUE_H2 -> {
                a += listOf("--masque", "--h2")
                if (o.h2Fragment) a += "--fragment"
            }
            Mode.GOOL -> {
                a += "--gool"
                o.nat64.arg?.let { a += listOf("--nat64", it) }
            }
            Mode.MIM -> a += "--mim"
            Mode.WIREGUARD -> a += "--wg"
        }

        a += listOf("--scan", o.scan.arg)

        // --handshake-via moves an HTTP/3 connection; the core refuses it with --h2 or -6.
        if (o.handshakeViaDe && o.mode.usesHttp3) a += listOf("--handshake-via", "DE")

        if (sniNames.isNotEmpty() && o.mode.usesMasque) a += listOf("--masque-sni", sniNames.joinToString(","))

        o.noize.arg?.let { a += listOf("--noize", it) }

        a += if (o.quickReconnect) "--quick-reconnect" else "--no-quick-reconnect"

        a += extra
        return BuildResult.Ok(a)
    }

    /** The argument list with secret values masked, for the log view. */
    fun redact(args: List<String>): List<String> = args.mapIndexed { i, s ->
        if (i > 0 && args[i - 1] in CoreFlags.SECRET_VALUES) "***" else s
    }

    /** Shell-ish rendering for the log (values with spaces quoted). */
    fun display(executable: String, args: List<String>): String =
        (listOf(executable) + redact(args)).joinToString(" ") { s ->
            if (s.isEmpty() || s.any { it.isWhitespace() || it == '"' || it == '\'' }) "'" + s.replace("'", "'\\''") + "'" else s
        }
}
