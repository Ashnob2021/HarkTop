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

    /** The resolver `--ech auto` asks for the key: DoH to 1.1.1.1, so the lookup is not plain UDP DNS. */
    const val ECH_DNS = "https://1.1.1.1/dns-query"

    private val HOST_NAME = Regex("^[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?(\\.[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?)*$")
    private val IPV4_PORT = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3}):(\\d{1,5})$")
    private val HELPER_URL = Regex("^(socks5h?|socks|http)://([^\\s/@]+@)?[A-Za-z0-9.\\-\\[\\]:]+:\\d{1,5}/?$", RegexOption.IGNORE_CASE)
    private val EXIT_SPEC = Regex("^(!|=!|!=)?[A-Za-z]{2}(,[A-Za-z]{2})*$")

    /** `ip:port` with an IPv4 address and a port; the gateway pin, and what the log reports as the edge. */
    fun isIpv4Endpoint(s: String): Boolean {
        val m = IPV4_PORT.matchEntire(s.trim()) ?: return false
        val v = m.groupValues.drop(1).map { it.toInt() }
        return v.take(4).all { it in 0..255 } && v[4] in 1..65535
    }

    fun isHelperUrl(s: String): Boolean = HELPER_URL.matches(s.trim())

    /** Normalised `--exit-loc` text, or null when it is not a country list the core reads. */
    fun exitSpec(s: String): String? {
        val t = s.replace(" ", "").uppercase()
        return if (EXIT_SPEC.matches(t)) t else null
    }

    private fun secs(label: String, raw: String, range: IntRange): Pair<Int?, String?> {
        val t = raw.trim()
        if (t.isEmpty()) return null to null
        val n = t.toIntOrNull() ?: return null to "$label: a number of seconds"
        if (n !in range) return null to "$label: between ${range.first} and ${range.last} seconds"
        return n to null
    }

    fun build(o: CoreOptions, env: SessionEnv): BuildResult {
        if (env.socksPort !in 1024..65535) return BuildResult.Error("bad SOCKS port ${env.socksPort}")
        if (!Loopback.isLoopbackHost(env.socksHost)) return BuildResult.Error("bad SOCKS address ${env.socksHost}")
        val sniNames = o.masqueSni.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (sniNames.any { !it.matches(HOST_NAME) }) {
            return BuildResult.Error("masque-sni: host names (or auto), separated by commas")
        }
        val extra = when (val t = ExtraFlags.parse(o.extraFlags)) {
            is ExtraFlags.Result.Ok -> t.tokens
            is ExtraFlags.Result.Error -> return BuildResult.Error(t.message)
        }
        val psiphonOnly = o.psiphon == PsiphonMode.ONLY
        val reverse = o.psiphon == PsiphonMode.REVERSE
        if (reverse && o.mode == Mode.WIREGUARD) {
            return BuildResult.Error("psiphon reverse carries TCP only, so it cannot carry WireGuard; pick MASQUE, gool or mim")
        }
        // --handshake-via moves an HTTP/3 connection; the core refuses it with --h2, -6 and a psiphon carrier.
        val viaUsed = o.mode.usesHttp3 && o.psiphon == PsiphonMode.OFF && o.handshakeVia != HandshakeVia.OFF
        val via: String? = if (!viaUsed) null else when (o.handshakeVia) {
            HandshakeVia.CUSTOM -> {
                val url = o.handshakeUrl.trim()
                if (!isHelperUrl(url)) return BuildResult.Error("handshake helper: a socks5://host:port or http://host:port URL")
                url
            }
            else -> o.handshakeVia.region
        }
        val exit: String? = if (psiphonOnly) null else when (o.exitLoc) {
            ExitLoc.AUTO -> null
            ExitLoc.CUSTOM -> exitSpec(o.exitLocCustom)
                ?: return BuildResult.Error("exit country: two-letter codes separated by commas, e.g. DE,NL or !IR,RU")
            else -> o.exitLoc.spec
        }
        val wiwOuter = o.wiwOuter.trim()
        val wiwInner = o.wiwInner.trim()
        if (o.mode == Mode.WIW) {
            if (wiwOuter.isNotEmpty() && !isIpv4Endpoint(wiwOuter)) return BuildResult.Error("outer hop: an IPv4 address and port")
            if (wiwInner.isNotEmpty() && !isIpv4Endpoint(wiwInner)) return BuildResult.Error("inner hop: an IPv4 address and port")
        }
        val region = o.psiphonRegion.trim().uppercase()
        if (o.psiphon != PsiphonMode.OFF && region.isNotEmpty() && !region.matches(Regex("^[A-Z]{2}$"))) {
            return BuildResult.Error("psiphon exit country: a two-letter code, e.g. DE")
        }
        val peer = if (o.mode == Mode.WIW) "" else o.peer.trim()
        if (peer.isNotEmpty() && !isIpv4Endpoint(peer)) {
            return BuildResult.Error("pinned gateway: an IPv4 address and port, e.g. 162.159.198.1:443")
        }
        RoutesFile.badEntry(o.routing.customDirect)?.let { return BuildResult.Error("routing, direct list: \"$it\" is not a rule the core reads") }
        RoutesFile.badEntry(o.routing.customBlock)?.let { return BuildResult.Error("routing, block list: \"$it\" is not a rule the core reads") }
        val (startup, e1) = secs("startup-secs", o.startupSecs, 5..900)
        e1?.let { return BuildResult.Error(it) }
        val (validate, e2) = secs("validate-secs", o.validateSecs, 3..300)
        e2?.let { return BuildResult.Error(it) }

        val a = ArrayList<String>()
        a += listOf("--config", env.configPath)
        a += listOf("--native-lib-dir", env.nativeLibDir)
        a += listOf("--bind", "${env.socksHost}:${env.socksPort}")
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
            Mode.WIW -> {
                // --wiw/--gool mean WireGuard over MASQUE since aether 2.3.0; the classic one is asked for by name (as PattNG does).
                a += "--gool-classic"
                if (wiwOuter.isNotEmpty()) a += listOf("--wiw-outer", wiwOuter)
                if (wiwInner.isNotEmpty()) a += listOf("--wiw-inner", wiwInner)
                if (wiwOuter.isEmpty() && wiwInner.isEmpty()) a += "--wiw-scan"
            }
        }

        a += listOf("--scan", o.scan.arg)

        if (via != null) a += listOf("--handshake-via", via)

        if (sniNames.isNotEmpty() && o.mode.usesMasque) a += listOf("--masque-sni", sniNames.joinToString(","))

        o.noize.arg?.let { a += listOf("--noize", it) }

        a += if (o.quickReconnect) "--quick-reconnect" else "--no-quick-reconnect"

        if (o.tlsVerify) a += "--tls-verify"

        if (exit != null) a += listOf("--exit-loc", exit)

        o.psiphon.arg?.let { a += it }
        if (o.psiphon == PsiphonMode.CHAINED) env.psiphonPort?.let { a += listOf("--psiphon-bind", "${env.socksHost}:$it") }
        if (o.psiphon != PsiphonMode.OFF && region.isNotEmpty()) a += listOf("--psiphon-region", region)
        val psiphonRuns = o.psiphon != PsiphonMode.OFF || (via != null && o.handshakeVia.region != null)
        if (o.psiphonCdn && psiphonRuns) a += listOf("--psiphon-mode", "cdn")

        if (!psiphonOnly) {
            if (o.mode.usesHttp3 && !reverse) o.opener.arg?.let { a += listOf("--opener", it) }
            if (peer.isNotEmpty()) a += listOf(if (o.mode == Mode.MIM) "--mim-outer" else "--peer", peer)
            startup?.let { a += listOf("--startup-secs", it.toString()) }
            validate?.let { a += listOf("--validate-secs", it.toString()) }
            if (o.ech && o.mode.usesMasque) a += listOf("--ech", "auto", "--ech-dns", ECH_DNS)
        }

        env.routesPath?.let { a += listOf("--routes", it) }
        env.upstreamUrl?.let { a += listOf("--upstream", it) }

        a += extra
        return BuildResult.Ok(a)
    }

    /** True when this session's exit trace may honestly read something other than warp=on. */
    fun exitMayBeNonWarp(o: CoreOptions): Boolean {
        if (o.psiphon == PsiphonMode.ONLY || o.psiphon == PsiphonMode.CHAINED) return true
        val extra = (ExtraFlags.parse(o.extraFlags) as? ExtraFlags.Result.Ok)?.tokens ?: return false
        return ExtraFlags.mentionsZeroTrust(extra) || "--psiphon-only" in extra || "--tor-only" in extra
    }

    private val USERINFO = Regex("^([A-Za-z][A-Za-z0-9+.-]*://)[^/@\\s]+@")

    /** The argument list with secret values masked, for the log view. */
    fun redact(args: List<String>): List<String> = args.mapIndexed { i, s ->
        when {
            i > 0 && args[i - 1] in CoreFlags.SECRET_VALUES -> "***"
            else -> s.replace(USERINFO, "$1***@")
        }
    }

    /** Shell-ish rendering for the log (values with spaces quoted). */
    fun display(executable: String, args: List<String>): String =
        (listOf(executable) + redact(args)).joinToString(" ") { s ->
            if (s.isEmpty() || s.any { it.isWhitespace() || it == '"' || it == '\'' }) "'" + s.replace("'", "'\\''") + "'" else s
        }
}
