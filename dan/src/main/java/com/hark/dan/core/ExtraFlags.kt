package com.hark.dan.core

/**
 * The "advanced extra flags" field: split like a POSIX shell splits words (single
 * quotes, double quotes, backslash escapes), then checked against the options the
 * core actually has, so a typo is caught here instead of making the core exit.
 */
object ExtraFlags {

    sealed class Result {
        data class Ok(val tokens: List<String>) : Result()
        data class Error(val message: String) : Result()
    }

    fun parse(text: String): Result {
        val tokens = when (val s = split(text)) {
            null -> return Result.Error("extra flags: a quote is not closed")
            else -> s
        }
        var i = 0
        while (i < tokens.size) {
            val t = tokens[i]
            val name = t.substringBefore('=')
            if (t.startsWith("-") && t.contains('=') && CoreFlags.isKnown(name)) {
                return Result.Error("extra flags: write \"$name value\", the core has no $name=value form")
            }
            if (!CoreFlags.isKnown(t)) {
                return Result.Error("extra flags: the core has no option \"$t\"")
            }
            CoreFlags.reservedReason(t)?.let { return Result.Error("extra flags: $t is not allowed here ($it)") }
            if (t in CoreFlags.WITH_VALUE) {
                if (i + 1 >= tokens.size) return Result.Error("extra flags: $t needs a value")
                val value = tokens[i + 1]
                if (t in CoreFlags.LISTEN_ADDRESS && !Loopback.isLoopbackHostPort(value)) {
                    return Result.Error("extra flags: $t must listen on loopback (e.g. 127.0.0.1:1820); it has no password, so another address would share the tunnel with the network")
                }
                i += 2
            } else {
                i += 1
            }
        }
        return Result.Ok(tokens)
    }

    /** True when the field names a Zero Trust enrolment, whose exit trace may not read warp=on. */
    fun mentionsZeroTrust(tokens: List<String>): Boolean =
        tokens.any { it in setOf("--team", "--organization", "--access-id", "--access-secret", "--access-token", "--access-email") }

    /** Shell-style word splitting. Returns null when a quote is left open. */
    fun split(text: String): List<String>? {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inWord = false
        var quote: Char? = null
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                quote == '\'' -> if (c == '\'') quote = null else cur.append(c)
                quote == '"' -> when (c) {
                    '"' -> quote = null
                    '\\' -> if (i + 1 < text.length && text[i + 1] in "\"\\$`") { cur.append(text[i + 1]); i++ } else cur.append(c)
                    else -> cur.append(c)
                }
                c == '\'' || c == '"' -> { quote = c; inWord = true }
                c == '\\' -> { if (i + 1 < text.length) { cur.append(text[i + 1]); i++ }; inWord = true }
                c.isWhitespace() -> if (inWord) { out += cur.toString(); cur.setLength(0); inWord = false }
                else -> { cur.append(c); inWord = true }
            }
            i++
        }
        if (quote != null) return null
        if (inWord) out += cur.toString()
        return out
    }
}
