package com.hark.dan.core

/**
 * What the user picked in the UI. Every value maps onto a flag that exists in the
 * core's v2.5.0 `help` text (see [CoreFlags]); nothing here is invented.
 */
enum class Mode(val key: String) {
    /** `--masque --h3`: MASQUE over HTTP/3 (QUIC). */
    MASQUE_H3("masque_h3"),
    /** `--masque --h2`: MASQUE over HTTP/2 (TCP 443), optional `--fragment`. */
    MASQUE_H2("masque_h2"),
    /** `--gool`: WireGuard inside MASQUE, its hop dialled through a public NAT64. */
    GOOL("gool"),
    /** `--mim`: MASQUE inside MASQUE. */
    MIM("mim"),
    /** `--wg`: classic WireGuard. */
    WIREGUARD("wg"),
    /** `--gool-classic`: classic WARP-in-WARP, WireGuard inside WireGuard. */
    WIW("wiw");

    /** Modes whose (outer) hop is HTTP/3, the only transport `--handshake-via` can move. */
    val usesHttp3: Boolean get() = this == MASQUE_H3 || this == GOOL || this == MIM
    val usesMasque: Boolean get() = this != WIREGUARD && this != WIW

    companion object {
        fun of(key: String?): Mode = values().firstOrNull { it.key == key } ?: MASQUE_H3
    }
}

/** `--nat64` for gool. AUTO passes nothing (the core's own default is auto). */
enum class Nat64(val arg: String?) {
    AUTO(null), NL("NL"), GB("GB"), FI("FI"), US("US"), OFF("off");

    companion object {
        fun of(name: String?): Nat64 = values().firstOrNull { it.name == name } ?: AUTO
    }
}

/** `--scan <mode>`. */
enum class ScanMode(val arg: String) {
    TURBO("turbo"), BALANCED("balanced"), THOROUGH("thorough"), VERIFIED("verified"), IRONCLAD("ironclad");

    companion object {
        fun of(name: String?): ScanMode = values().firstOrNull { it.name == name } ?: BALANCED
    }
}

/** `--noize <profile>`. DEFAULT passes nothing, so the core picks per protocol. */
enum class Noize(val arg: String?) {
    DEFAULT(null), OFF("off"), LIGHT("light"), FIREWALL("firewall"), BALANCED("balanced"), GFW("gfw"), AGGRESSIVE("aggressive");

    companion object {
        fun of(name: String?): Noize = values().firstOrNull { it.name == name } ?: DEFAULT
    }
}

/**
 * `--handshake-via <CC|url>`: a two-letter region starts psiphon there for the
 * HTTP/3 handshake; CUSTOM passes the user's own socks5:// or http:// helper.
 */
enum class HandshakeVia(val region: String?) {
    OFF(null), DE("DE"), NL("NL"), FR("FR"), GB("GB"), AT("AT"), SE("SE"), FI("FI"), US("US"), CA("CA"), CUSTOM(null);

    companion object {
        fun of(name: String?): HandshakeVia = values().firstOrNull { it.name == name } ?: DE
    }
}

/**
 * `--exit-loc <spec>`. AUTO passes nothing: the core then holds the exit to the
 * handshake region when there is one, and checks nothing otherwise.
 * NOT_IR is the core's negated form `!IR`.
 */
enum class ExitLoc(val spec: String?) {
    AUTO(null), NOT_IR("!IR"), DE("DE"), NL("NL"), FR("FR"), GB("GB"), SE("SE"), FI("FI"), AT("AT"), US("US"), CA("CA"), CUSTOM(null);

    companion object {
        fun of(name: String?): ExitLoc = values().firstOrNull { it.name == name } ?: AUTO
    }
}

/**
 * Psiphon as the carrier: REVERSE dials the tunnel through psiphon
 * (`--psiphon-reverse`, MASQUE over HTTP/2, TCP only); ONLY serves plain psiphon
 * on the SOCKS port with no WARP tunnel at all (`--psiphon-only`).
 */
enum class PsiphonMode(val arg: String?) {
    OFF(null), REVERSE("--psiphon-reverse"), ONLY("--psiphon-only"),
    /** `--psiphon`: chained WARP -> Psiphon, served on its own `--psiphon-bind`. */
    CHAINED("--psiphon");

    companion object {
        fun of(name: String?): PsiphonMode = values().firstOrNull { it.name == name } ?: OFF
    }
}

/** `--opener <what>` ahead of every HTTP/3 handshake. AUTO passes nothing (the core's default). */
enum class Opener(val arg: String?) {
    AUTO(null), STUN("stun"), QUIC_V2("quic-v2"), OFF("off");

    companion object {
        fun of(name: String?): Opener = values().firstOrNull { it.name == name } ?: AUTO
    }
}

/** The Routing section: what goes straight out (direct) or nowhere (block), written to a `--routes` file. */
data class Routing(
    /** Every `.ir` name (core rule `ir`: the name and every subdomain). */
    val directIrDomains: Boolean = false,
    /** Well-known Iranian services whose sites are not under `.ir` (see [RoutesFile.IR_SITES]). */
    val directIrSites: Boolean = false,
    /** Address ranges registered to Iran (bundled list, see assets/routes/ir-ip.txt). */
    val directIrIps: Boolean = false,
    /** LAN, loopback and CGNAT space (core rule `private`). */
    val directLan: Boolean = false,
    /** The user's own direct entries, in the core's rule syntax, one per line or comma separated. */
    val customDirect: String = "",
    /** The user's own block entries. */
    val customBlock: String = "",
) {
    val hasDirect: Boolean
        get() = directIrDomains || directIrSites || directIrIps || directLan || customDirect.isNotBlank()
    val isEmpty: Boolean get() = !hasDirect && customBlock.isBlank()
}

data class CoreOptions(
    val mode: Mode = Mode.MASQUE_H3,
    /** `--fragment`, offered only with MASQUE over HTTP/2. */
    val h2Fragment: Boolean = false,
    val nat64: Nat64 = Nat64.AUTO,
    val scan: ScanMode = ScanMode.BALANCED,
    /** `--handshake-via`: a region (psiphon there) or [handshakeUrl] for CUSTOM. */
    val handshakeVia: HandshakeVia = HandshakeVia.DE,
    /** socks5:// or http:// helper for [HandshakeVia.CUSTOM]. May carry credentials: stored encrypted. */
    val handshakeUrl: String = "",
    /** `--masque-sni`, blank for the core's default (auto). */
    val masqueSni: String = "",
    val noize: Noize = Noize.DEFAULT,
    /** `--quick-reconnect` when true, `--no-quick-reconnect` when false. */
    val quickReconnect: Boolean = true,
    /** `--tls-verify`: pin the MASQUE gateway's key and check the WARP API against the system roots. */
    val tlsVerify: Boolean = true,
    val exitLoc: ExitLoc = ExitLoc.AUTO,
    /** `--exit-loc` text for [ExitLoc.CUSTOM], e.g. `!IR,RU` or `DE,NL`. */
    val exitLocCustom: String = "",
    val psiphon: PsiphonMode = PsiphonMode.OFF,
    /** `--psiphon-region`, the country Psiphon leaves from (PattNG's "Exit country"); blank = Psiphon's choice. */
    val psiphonRegion: String = "",
    /** WARP-in-WARP outer hop `ip:port` (`--wiw-outer`); blank, with [wiwInner] blank too, scans both. */
    val wiwOuter: String = "",
    /** WARP-in-WARP inner hop `ip:port` (`--wiw-inner`). */
    val wiwInner: String = "",
    /** Xray exit-node dialMode, editable; blank = no decoy. */
    val decoyDialMode: String = "Decoy222.auto.aparat.com",
    /** Route the core's own dials through the local Xray Decoy exit (`--upstream`) in every mode; WARP-in-WARP always does. */
    val decoyUpstream: Boolean = false,
    /** `--psiphon-mode cdn`: only fronted meek through a CDN, whenever psiphon runs. */
    val psiphonCdn: Boolean = false,
    val opener: Opener = Opener.AUTO,
    /** A pinned gateway, `ip:port`: `--peer` (or `--mim-outer` for mim). Blank scans. */
    val peer: String = "",
    /** `--startup-secs`, blank for the core's default (30). */
    val startupSecs: String = "",
    /** `--validate-secs`, blank for the core's default (10). */
    val validateSecs: String = "",
    /** `--ech auto` with its key looked up over DoH (`--ech-dns https://1.1.1.1/dns-query`). */
    val ech: Boolean = false,
    val routing: Routing = Routing(),
    /** Free text, split like a shell would split it, checked against [CoreFlags]. Stored encrypted. */
    val extraFlags: String = "",
)

/** Where this session's core runs: decided by the service, not by the user. */
data class SessionEnv(
    /** Random 127.x.y.z address the SOCKS5 proxy binds to (it has no authentication). */
    val socksHost: String,
    /** Random port on that address. */
    val socksPort: Int,
    /** `--config`: identity base file in filesDir, so the WARP identity survives restarts. */
    val configPath: String,
    /** `--native-lib-dir`: where libpsiphon.so is found. */
    val nativeLibDir: String,
    /** `--routes`: the file DAN wrote from [Routing], or null when there are no rules. */
    val routesPath: String? = null,
    /** socks5:// URL of the local Xray exit, passed as `--upstream`. */
    val upstreamUrl: String? = null,
    /** port on [socksHost] for `--psiphon-bind` with [PsiphonMode.CHAINED]; the apps use it, not [socksPort]. */
    val psiphonPort: Int? = null,
)
