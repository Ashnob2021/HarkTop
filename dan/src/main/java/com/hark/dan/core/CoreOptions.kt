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
    WIREGUARD("wg");

    /** Modes whose (outer) hop is HTTP/3, the only transport `--handshake-via` can move. */
    val usesHttp3: Boolean get() = this == MASQUE_H3 || this == GOOL || this == MIM
    val usesMasque: Boolean get() = this != WIREGUARD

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

data class CoreOptions(
    val mode: Mode = Mode.MASQUE_H3,
    /** `--fragment`, offered only with MASQUE over HTTP/2. */
    val h2Fragment: Boolean = false,
    val nat64: Nat64 = Nat64.AUTO,
    val scan: ScanMode = ScanMode.BALANCED,
    /** `--handshake-via DE` (starts psiphon in Germany for the HTTP/3 handshake). */
    val handshakeViaDe: Boolean = false,
    /** `--masque-sni`, blank for the core's default (auto). */
    val masqueSni: String = "",
    val noize: Noize = Noize.DEFAULT,
    /** `--quick-reconnect` when true, `--no-quick-reconnect` when false. */
    val quickReconnect: Boolean = true,
    /** Free text, split like a shell would split it, checked against [CoreFlags]. */
    val extraFlags: String = "",
)

/** Where this session's core runs: decided by the service, not by the user. */
data class SessionEnv(
    /** Random loopback port the SOCKS5 proxy binds to (it has no authentication). */
    val socksPort: Int,
    /** `--config`: identity base file in filesDir, so the WARP identity survives restarts. */
    val configPath: String,
    /** `--native-lib-dir`: where libpsiphon.so is found. */
    val nativeLibDir: String,
)
