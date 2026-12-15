package com.hark.danscanner

/** A gateway the core verified end to end (connect-ip plus a data-plane check), and its exit when one was ruled. */
data class Verified(
    val endpoint: String,
    val rtt: String,
    /** The MASQUE server name the scan moved to; null when it kept the first. */
    val sni: String? = null,
    /** The exit country the core accepted; null when no exit rule was set. */
    val exit: String? = null,
)

/**
 * Reads the core's log line by line and says when a scan is done, after PattNG's AetherScanner.
 *
 * Without an exit rule, the core's "selected MASQUE gateway" line is the answer: it comes after
 * the deep connect-ip and data-plane check (aether modes/masque.rs). With one, the core names its
 * gateway first and checks the exit behind it, and hunts again when the rule refuses it, so the
 * gateway named last counts only once its exit is accepted.
 */
class ScanMatcher(private val exitRuled: Boolean) {
    private var named: Verified? = null
    private var movedTo: String? = null

    /** The verified gateway when [line] completes the scan, else null. */
    fun feed(line: String): Verified? {
        SNI_MOVE.find(line)?.let { movedTo = it.groupValues[1] }
        SELECTED.find(line)?.let { m ->
            val v = Verified(m.groupValues[1], m.groupValues[2], movedTo)
            if (!exitRuled) return v
            named = v
            return null
        }
        if (!exitRuled) return null
        EXIT_ACCEPTED.find(line)?.let { m -> return named?.copy(exit = m.groupValues[1]) }
        if (EXIT_REJECTED.containsMatchIn(line)) named = null
        return null
    }

    /** True when [line] is the prober's first-stage "candidate ok" (handshake only, not yet verified). */
    fun isCandidate(line: String): Boolean = CANDIDATE.containsMatchIn(line)

    companion object {
        private val SELECTED = Regex("""selected MASQUE gateway (\S+:\d+) \(rtt ([^)]*)\)""")
        private val SNI_MOVE = Regex("""the scan reached gateways only with the server name ([^\s;]+); switching to it""")
        private val EXIT_ACCEPTED = Regex("""exit location (\S+) accepted""")
        private val EXIT_REJECTED = Regex("""exit location \S+ rejected""")
        private val CANDIDATE = Regex("""\[\+] candidate ok """)
    }
}
