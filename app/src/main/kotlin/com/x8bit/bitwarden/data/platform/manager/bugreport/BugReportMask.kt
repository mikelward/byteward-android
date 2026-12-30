package com.x8bit.bitwarden.data.platform.manager.bugreport

/**
 * What stands in for a masked value.
 */
internal const val MASK: String = "•••"

private const val MIN_CARD_DIGITS = 14
private const val MAX_CARD_DIGITS = 19
private const val VISIBLE_CARD_DIGITS = 4

/**
 * The names the app, the Bitwarden server and import files give to values that are secret. Names
 * are matched as `password=…`, `"password":"…"` and `password: …`, in any letter case.
 */
private const val SECRET_NAME = """(?:""" +
    """\w*(?:password|passwd|passphrase|passcode)(?:\w*hash|hint|input|value|text)?""" +
    """|\w*secret(?:_?key)?""" +
    """|\w*token""" +
    """|(?:\w*_)?pin(?:input)?|(?-i:\w*[a-z]Pin)""" +
    """|\w*totp(?:_?key|_?code)?|\w*otp""" +
    """|\w*(?:cvv|cvc)2?|\w*security_?code""" +
    """|\w*(?:verification|access|auth|authorization)_?(?:code|number)""" +
    """|\w*(?:api|private|signing|master|user|symmetric|asymmetrical)_?key\d?""" +
    """|\w*(?:encryption|password)_?key""" +
    """|ssn|passport_?number|licen[sc]e_?number""" +
    """)"""

private const val PASSWORD_NAME = """\w*(?:password|passwd|passphrase|passcode)"""

/**
 * Values that say something about a secret without giving it away, or that are masked already.
 */
private const val HARMLESS_VALUE =
    """(?!(?:true|false|null|enabled|disabled|$MASK)?(?:[\s,)&\]}]|$))"""

/**
 * Where an unquoted value ends: before the next name, at a closing parenthesis or the line's end.
 */
private const val NEXT_FIELD =
    """(?=[,;]?\s+[\w.]+\s?=|&[\w.]+=|\)+(?:[,\]]|\s+\w|$)|$)"""

private const val JSON_VALUE = """(?:\\*"(?:[^"\\]++|\\.)*+"?|-?\d[\d.]*""" +
    """|\[[^\[\]{}]*+\]?|\{[^{}]*+\}?)"""

/**
 * Each pattern that finds a secret, with what replaces it.
 */
private val SECRET_RULES: List<Pair<Regex, String>> = listOf(
    // PEM private keys.
    """(?s)(-----BEGIN [A-Z ]*PRIVATE KEY-----)(?!$MASK).*?(?:-----END [A-Z ]*-----|$)""" to
        "$1$MASK",
    // Authenticator keys.
    """(?i)\b(otpauth(?:-migration)?|steam)://\S+""" to "$1://$MASK",
    // The password in a URL's sign-in details.
    """(?i)(\b[a-z][a-z0-9+.-]*://[^\s/:@]+:)[^\s/@]+@""" to "$1$MASK@",
    // Anything Bitwarden encrypted, such as "2.<iv>|<data>|<mac>".
    """\b\d\.[A-Za-z0-9+/]{16,}={0,2}(?:\|[A-Za-z0-9+/]*={0,2})*""" to MASK,
    // JSON web tokens.
    """\beyJ[\w-]+\.[\w-]+(?:\.[\w-]*)?""" to MASK,
    // An error quoting JSON can start partway through a value whose name was cut off.
    """(?i)(JSON input: \.+)[^"\s{}\[\],:]+(?=")""" to "$1$MASK",
    // JSON.
    """(?i)(\\*"$SECRET_NAME\\*"\s*:\s*)$JSON_VALUE""" to """$1"$MASK"""",
    // A card's security code, which Bitwarden calls just "code".
    """(?i)("code\\*"\s*:\s*)\\*"\d{3,4}\\*"""" to """$1"$MASK"""",
    """(\bCard\w*\([^)\n]*?\bcode=)\d{3,4}\b""" to "$1$MASK",
    // One-time codes.
    """(?i)(\bcode=)\d{6,8}\b""" to "$1$MASK",
    // Hidden custom fields in an import or export.
    """(?i)("fieldType"\s*:\s*"concealed-string"\s*,\s*"value"\s*:\s*)$JSON_VALUE""" to
        """$1"$MASK"""",
    """("value"\s*:\s*)"(?:[^"\\]++|\\.)*+"(?=\s*,[^{}]*?"type"\s*:\s*1\b)""" to """$1"$MASK"""",
    """("type"\s*:\s*1\s*,[^{}]*?"value"\s*:\s*)"(?:[^"\\]++|\\.)*+"""" to """$1"$MASK"""",
    // URL parameters, including sign-in codes.
    """(?i)([?&](?:$SECRET_NAME|code)=)[^&\s#]+""" to "$1$MASK",
    // Kotlin's "Name(password=…, other=…)", or "password=… other=…".
    """(?im)\b($SECRET_NAME\s?=\s?)$HARMLESS_VALUE.*?$NEXT_FIELD""" to "$1$MASK",
    // A password in plain text, which can have spaces.
    """(?im)(?<![\w.$])($PASSWORD_NAME\s?:\s?)$HARMLESS_VALUE""" +
        """[^\s"{\[][^\n"}]*?(?=,\s|["}]|$)""" to "$1$MASK",
    // Plain text. A name after a "." or "$" is an exception's class, whose message is kept.
    """(?im)(?<![\w.$])($SECRET_NAME\s?:\s?)$HARMLESS_VALUE[^\s,"{\[][^\s,}]*""" to "$1$MASK",
    """(?im)\b((?:Proxy-)?Authorization|(?:Set-)?Cookie)(\s?:\s?).+$""" to "$1$2$MASK",
).map { (pattern, replacement) -> Regex(pattern) to replacement }

/**
 * Runs that look like an unencrypted key or a password hash: long, with upper case, lower case
 * and a digit. Names and hexadecimal fingerprints lack one of those.
 */
private val KEY_LIKE = Regex(
    """(?<![A-Za-z0-9+/_-])(?=[^\s]*?\d)(?:[A-Za-z0-9+/]{40,}={0,2}|[A-Za-z0-9_-]{40,}={0,2})""",
)

private val CARD_LIKE = Regex("""(?<![\w.-])[2-6]\d{3}(?:[ -]?\d){10,15}(?![\w-])""")

/**
 * Any other long number, in one piece or in groups of four. Decimals are left alone.
 */
private val LONG_NUMBER = Regex(
    """(?<![\w.])(?:\d{9,}|\d{4}([ -])\d{4}\1\d{4}\1\d{1,7})(?!\w)""",
)

/**
 * Finds words that could be a password. The first group is what to keep whole: web addresses,
 * the lines of a stack trace and email addresses.
 */
private val WORD = Regex(
    """((?i:\b[a-z][a-z0-9+.-]*)://[^\s"]+|\bat [\w$.<>/-]+\([^)\n]*\)""" +
        """|[\w.%+-]+@[\w-]+(?:\.[\w-]+)+)""" +
        """|[^\s"'`,;:=()\[\]{}<>•]{6,}""",
)

/**
 * Symbols that are common in passwords and rare in what the app logs. A slash isn't one, because
 * file paths and content types have it.
 */
private const val PASSWORD_SYMBOLS = "!$%^&*#+~?|"

/**
 * Words with one of those symbols that aren't passwords: names in code, versions and wildcards.
 */
private val CODE_WORD = Regex(
    """(?:[a-z_]\w*\.)+[\w.$-]+""" +
        """|[A-Z][A-Za-z0-9]{2,}(?:\$(?:\$(?=Lambda|ExternalSynthetic))?(?:\d+|[A-Za-z]\w*))+""" +
        """|[A-Z]\w+#\w+|\d+(?:\.\d+)+[+]\w+|\w+/\*|\*\.[\w.-]+""",
)

/**
 * A generated password or passphrase that starts with a "/", "_" or "-" the user chose in the
 * generator. The other characters on offer are in [PASSWORD_SYMBOLS]. Passwords need a letter and
 * a digit, and passphrases at least three words, to tell them from file paths and names in code.
 */
private val GENERATED_WORD = Regex(
    """[/_-](?:(?=\D*\d)(?=[^A-Za-z]*[A-Za-z])[A-Za-z0-9@]{7,}""" +
        """|[A-Za-z]+\d?(?:([_.-])[A-Za-z]+\d?)(?:\1[A-Za-z]+\d?)+)""",
)

private val NAMED_CARD_NUMBER = Regex(
    """(?i)(\b(?:card_?)?number\\*"?\s*[=:]\s*\\*"?)(\d(?:[ -]?\d){11,18})(?!\d)""",
)

/**
 * Hides what is clearly a password, PIN, token, key or card security code in [text], and all but
 * the last four digits of long numbers. A word with a symbol that passwords often have is hidden
 * too, unless it is clearly code, and so is one that looks like it came from the generator with a
 * start character. Everything else is kept, so a bug report stays useful.
 *
 * This finds secrets by their name or their shape, so it can miss one that has neither. Masking
 * text that is masked already changes nothing.
 */
internal fun maskSecrets(text: String): String {
    val named = SECRET_RULES.fold(text) { masked, (regex, replacement) ->
        masked.replace(regex, replacement)
    }
    return named
        .replace(NAMED_CARD_NUMBER) { it.groupValues[1] + it.groupValues[2].maskCardNumber() }
        .replace(CARD_LIKE) { match ->
            match.value.takeUnless { it.isCardNumber() } ?: match.value.maskCardNumber()
        }
        .replace(LONG_NUMBER) { it.value.maskCardNumber() }
        .replace(KEY_LIKE) { match -> match.value.takeUnless { it.isKeyLike() } ?: MASK }
        .replace(WORD) { match ->
            val isKept = match.groupValues[1].isNotEmpty() || !match.value.isPasswordLike()
            if (isKept) match.value else MASK
        }
}

/**
 * Whether this word has a password's symbols, other than the "!" or "?" that ends a sentence.
 */
private fun String.isPasswordLike(): Boolean {
    if (GENERATED_WORD.matches(trimEnd('!', '?', '.'))) return true
    val word = if (any { it.isDigit() }) this else trimEnd('!', '?', '.')
    return word.any { it in PASSWORD_SYMBOLS } &&
        word.any { it.isLetterOrDigit() } &&
        !CODE_WORD.matches(word)
}

private fun String.isKeyLike(): Boolean =
    any { it.isUpperCase() } && any { it.isLowerCase() } && any { it.isDigit() }

private fun String.maskCardNumber(): String = MASK + filter { it.isDigit() }
    .takeLast(VISIBLE_CARD_DIGITS)

/**
 * Whether this has a card number's length and check digit (the Luhn algorithm), so that numbers
 * grouped in some other way are left alone.
 */
@Suppress("MagicNumber")
private fun String.isCardNumber(): Boolean {
    val digits = filter { it.isDigit() }.map { it.digitToInt() }
    if (digits.size !in MIN_CARD_DIGITS..MAX_CARD_DIGITS) return false
    val sum = digits
        .reversed()
        .mapIndexed { index, digit -> if (index % 2 == 0) digit else digit * 2 }
        .sumOf { if (it > 9) it - 9 else it }
    return sum % 10 == 0
}
