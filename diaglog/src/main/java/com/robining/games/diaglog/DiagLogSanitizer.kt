package com.robining.games.diaglog

/**
 * Redacts common sensitive patterns (private keys, JWTs, Bearer tokens, key/value secrets,
 * and mainland China mobile numbers) before diagnostic logs are written or exported.
 *
 * Stability guarantees:
 * - Hard-caps extremely large single entries ([maxInputChars]) to prevent regex CPU spikes or OOM.
 * - Isolates each custom sanitizer in `runCatching` so one failing sanitizer never aborts redaction
 *   or crashes the host app.
 */
public object DiagLogSanitizer {
    public const val DEFAULT_MAX_INPUT_CHARS: Int = 16_384

    private val pemKeyRegex = Regex(
        pattern = "-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----",
    )
    private val bearerRegex = Regex(
        pattern = "(?i)(Bearer\\s+)[A-Za-z0-9\\-._~+/]+=*",
    )
    private val jwtRegex = Regex(
        pattern = "(?<![A-Za-z0-9_-])eyJ[A-Za-z0-9_-]{8,}\\.eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}(?![A-Za-z0-9_-])",
    )
    private val keyValueSecretRegex = Regex(
        pattern = "(?i)((?:access_?token|refresh_?token|id_?token|auth_?token|token|password|passwd|pwd|secret|api_?key|private_?key|authorization)[\"']?\\s*[=:]\\s*[\"']?)([^\"'&\\s,;}\\]]+)",
    )
    private val cnPhoneRegex = Regex(
        pattern = "(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)",
    )

    public fun sanitize(
        input: String,
        customSanitizers: List<(String) -> String> = emptyList(),
        maxInputChars: Int = DEFAULT_MAX_INPUT_CHARS,
    ): String {
        if (input.isEmpty()) return input
        val bounded = if (maxInputChars > 0 && input.length > maxInputChars) {
            input.substring(0, maxInputChars) + "...[truncated ${input.length - maxInputChars} chars]"
        } else {
            input
        }
        var out = runCatching {
            var tmp = pemKeyRegex.replace(bounded, "[REDACTED_PRIVATE_KEY]")
            tmp = bearerRegex.replace(tmp, "$1[REDACTED]")
            tmp = jwtRegex.replace(tmp, "[REDACTED_JWT]")
            tmp = keyValueSecretRegex.replace(tmp) { match ->
                val value = match.groupValues[2]
                if (value.equals("Bearer", ignoreCase = true) || value.startsWith("[REDACTED")) {
                    match.value
                } else {
                    "${match.groupValues[1]}[REDACTED]"
                }
            }
            cnPhoneRegex.replace(tmp, "$1****$2")
        }.getOrDefault(bounded)

        for (fn in customSanitizers) {
            out = runCatching { fn(out) }.getOrDefault(out)
        }
        return out
    }
}
