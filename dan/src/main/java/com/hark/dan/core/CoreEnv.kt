package com.hark.dan.core

/**
 * The environment the core runs with. The core reads an `AETHER_*` variable for
 * every flag (a flag beats it), plus `RUST_LOG` and `SSL_CERT_*`, so nothing is
 * inherited from the app except the handful of system variables Android's own
 * runtime layout is described by; DAN then sets its own.
 */
object CoreEnv {
    /** System variables passed through when present: none of them is read by the core as a setting. */
    val PASS_THROUGH: Set<String> = setOf(
        "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_STORAGE", "ANDROID_ART_ROOT", "ANDROID_I18N_ROOT",
        "ANDROID_TZDATA_ROOT", "ANDROID_RUNTIME_ROOT",
    )

    const val PATH = "/system/bin:/system/xbin:/vendor/bin"

    fun build(inherited: Map<String, String>, home: String, tmp: String, caFile: String?): Map<String, String> {
        val env = LinkedHashMap<String, String>()
        for (k in PASS_THROUGH) inherited[k]?.let { env[k] = it }
        env["PATH"] = PATH
        env["HOME"] = home
        env["TMPDIR"] = tmp
        if (caFile != null) env["SSL_CERT_FILE"] = caFile
        return env
    }
}
