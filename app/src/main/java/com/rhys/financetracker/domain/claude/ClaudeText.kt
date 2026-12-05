package com.rhys.financetracker.domain.claude

/**
 * Text going to and coming from Claude.
 *
 * Going: account and sort-code numbers in a payment's wording ("Transfer to
 * 070806 21646684") are masked, so nothing that identifies an account is
 * ever sent. Coming: Claude writes a little markdown — **bold**, "-"
 * bullets — which is read into plain lines for the screen.
 */
object ClaudeText {

    /**
     * [text] with account, sort code and card numbers masked: "Transfer to
     * •••••• ••6684". However the bank writes them — "070806-21646684",
     * "TFR 070806 A/C 21646684", "SC070806", "REF12345678", a card number in
     * groups of four — and whatever letters they're stuck to.
     */
    fun maskNumbers(text: String): String = text
        .replace(CARD_IN_GROUPS) { "••" + it.value.takeLast(4) }
        .replace(AMEX_IN_GROUPS) { "••" + it.value.takeLast(4) }
        .replace(LABELLED_SORT_CODE) { it.groupValues[1] + " ••-••-••" }
        .replace(SORT_CODE_BEFORE_ACCOUNT, "••••••")
        .replace(SORT_CODE_SPLIT, "••-••-••")
        // After sort codes, so "SC070806 AC21646684" isn't taken for one.
        .replace(IBAN) { it.value.take(2) + "•• ••" + it.value.filter { c -> c.isLetterOrDigit() }.takeLast(4) }
        .replace(LABELLED_SPLIT_ACCOUNT) { it.groupValues[1] + " ••" + it.value.takeLast(4) }
        .replace(LONG_NUMBER) { "••" + it.value.takeLast(4) }
        .replace(SORT_CODE_AFTER_PAYMENT) { it.groupValues[1] + "••••••" }

    /** An Amex card number, 4-6-5: "3714 496353 98431". */
    private val AMEX_IN_GROUPS = Regex("""(?<!\d)\d{4}([ -])\d{6}\1\d{5}(?!\d)""")

    /** An IBAN, spaced or not: "GB29 NWBK 6016 1331 9268 19", "GB29NWBK60161331926819". */
    private val IBAN = Regex("""\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{4}){3,7}(?: ?[A-Z0-9]{1,3})?\b""")

    /** An account number split in two after its label: "Acc 2164 6684", "A/C 2164-6684". */
    private val LABELLED_SPLIT_ACCOUNT = Regex("""(?i)\b(acc(?:ount)?(?:\s*no\.?)?|a/c)\s*:?\s*\d{4}[ -]\d{4}(?!\d)""")

    /**
     * Six digits after a payment's kind and a name or two — a sort code with
     * no account number beside it: "FPS SAM 070806". Not any six digits: a
     * reference ("DISCOUNT 123456") stays as written.
     */
    private val SORT_CODE_AFTER_PAYMENT =
        Regex("""(?i)(\b(?:FPS|FPO|FP|BGC|TFR|STO|SO|BACS|BP)\b(?:\s+[A-Za-z]+){0,3}\s+)\d{6}(?![\d.,])""")

    /** "4462 1234 5678 9012", "4462-1234-5678-9012". */
    private val CARD_IN_GROUPS = Regex("""(?<!\d)\d{4}([ -])\d{4}\1\d{4}\1\d{4}(?!\d)""")

    /** "Sort code 07-08-06", "S/C 070806", "SC070806". */
    private val LABELLED_SORT_CODE = Regex("""(?i)\b(sort\s*code|s/c|sc)\s*:?\s*\d{2}[- ]?\d{2}[- ]?\d{2}(?!\d)""")

    /** Six digits shortly before an eight-digit account number, whatever's between: "070806 A/C 21646684". */
    private val SORT_CODE_BEFORE_ACCOUNT = Regex("""(?<!\d)\d{6}(?!\d)(?=\D{1,12}\d{8}(?!\d))""")

    /** "07-08-06", "07 08 06". */
    private val SORT_CODE_SPLIT = Regex("""(?<!\d)\d{2}[- ]\d{2}[- ]\d{2}(?!\d)""")

    /** An account or card number: seven digits or more, even stuck to letters ("REF12345678"). */
    private val LONG_NUMBER = Regex("""(?<!\d)\d{7,}(?!\d)""")

    /** A line of a reply: a bullet or not, and its parts, each bold or not. */
    data class Line(val bullet: Boolean, val parts: List<Part>)

    data class Part(val text: String, val bold: Boolean)

    /**
     * A reply as lines. "- " and "* " start a bullet, "#" headings become a
     * bold line, and **…** is bold; anything else is shown as written.
     */
    fun lines(reply: String): List<Line> = reply.trim().lines().map { raw ->
        val line = raw.trimEnd()
        val heading = HEADING.find(line)
        when {
            heading != null -> Line(false, listOf(Part(heading.groupValues[1].replace("**", ""), true)))
            BULLET.containsMatchIn(line) -> Line(true, parts(line.replaceFirst(BULLET, "")))
            else -> Line(false, parts(line))
        }
    }

    private fun parts(text: String): List<Part> {
        val pieces = text.split("**")
        // An unmatched ** is shown as it is, not as half a line of bold.
        if (pieces.size % 2 == 0) return listOf(Part(text, false))
        return pieces.mapIndexedNotNull { i, piece -> if (piece.isEmpty()) null else Part(piece, i % 2 == 1) }
    }

    private val HEADING = Regex("""^\s*#{1,6}\s+(.*)$""")
    private val BULLET = Regex("""^\s*[-*•]\s+""")
}
