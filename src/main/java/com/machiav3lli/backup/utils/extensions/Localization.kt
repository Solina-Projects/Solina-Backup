package com.machiav3lli.backup.utils.extensions

import java.util.Locale

private const val PERSIAN_DIGITS = "۰۱۲۳۴۵۶۷۸۹"

/**
 * Locale-aware digits: Persian (۰۱۲۳…) when the app language is `fa`,
 * Latin otherwise. Use it on numbers built by `String.format`/`StringBuilder`
 * (dates, percentages, counters), which always produce Latin digits — the
 * `%d` in a translated string does not localise the digits themselves.
 */
fun String.localizedDigits(): String {
    if (Locale.getDefault().language != "fa") return this
    var hasDigit = false
    for (char in this) if (char in '0'..'9') { hasDigit = true; break }
    if (!hasDigit) return this
    return buildString(length) {
        for (char in this@localizedDigits) {
            append(if (char in '0'..'9') PERSIAN_DIGITS[char - '0'] else char)
        }
    }
}

/** Same as [localizedDigits], for numbers that are formatted on the fly. */
fun Int.localizedDigits(): String = toString().localizedDigits()

