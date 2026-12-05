package com.rhys.financetracker.data.importer

import com.rhys.financetracker.core.money.Money
import java.time.LocalDate

/**
 * Turns the text of a PDF bank statement into the same table a CSV export
 * would have given.
 *
 * Producing a table rather than transactions is deliberate: everything
 * downstream — the layout detector, duplicate checking, categorisation — then
 * works on a PDF exactly as it does on a CSV, with no second implementation to
 * keep in step.
 *
 * ## The hard part
 *
 * A CSV says which column is which. A PDF gives a line of text:
 *
 * ```
 * 01 Mar 2026  TESCO STORES 3294        42.15    1,957.85
 * 02 Mar 2026  SALARY ACME LTD       1,862.23    3,820.08
 * ```
 *
 * Both rows end in two numbers and nothing marks which is the amount, which is
 * the balance, or whether money came in or went out. Position is no help: banks
 * put paid-out and paid-in in different orders, and some print only one column.
 *
 * ## Using the balance
 *
 * The running balance settles it. Between two rows the balance moves by exactly
 * the amount of the transaction, and the direction of the move says whether it
 * was money in or money out. So the last number on a line is taken as the
 * balance, and the amount is whichever remaining figure equals the change in
 * it.
 *
 * That is self-checking. When no figure on the line matches the balance change,
 * the reading is wrong — a wrapped description, a fee sharing a line, an
 * interest adjustment — and the row is flagged rather than guessed at, so it
 * reaches the review screen visibly wrong instead of silently wrong.
 */
object PdfStatementParser {

    /** The columns a parsed statement is presented in, matching a CSV export. */
    val HEADINGS = listOf("Date", "Description", "Money out", "Money in", "Balance")

    /**
     * One line of a statement, once read.
     *
     * [problem] is set when the line could not be reconciled against the
     * balance; the row is still returned so it can be shown and corrected.
     */
    data class Row(
        val date: LocalDate,
        val description: String,
        val moneyOutMinor: Long?,
        val moneyInMinor: Long?,
        val balanceMinor: Long?,
        val problem: String? = null,
    )

    /**
     * Reads [lines] of extracted PDF text into a sheet.
     *
     * Returns null when too few lines look like transactions, which is how a
     * PDF that is not a statement — a letter, a bill, a payslip — declines to
     * be imported rather than producing nonsense.
     */
    fun toSheet(lines: List<String>, sheetName: String): SheetData? {
        // Headings printed again over every payment — Lloyds' downloaded
        // statements — say which way each went; nothing else reads them.
        RepeatedHeadingsReader.parse(lines)?.takeIf { it.isNotEmpty() }?.let { return sheetOf(it, sheetName) }
        val usual = parse(lines)
        // Two rows is the ordinary bar, and it is there so that a letter or a
        // payslip with a couple of dated figures on it is not offered as a
        // statement. A savings account breaks that assumption honestly: a
        // month on a saver is often one interest payment and nothing else, and
        // refusing it told the user their real statement was a layout the app
        // did not recognise. So a single row is accepted when the document
        // says outright that it is a statement — a running balance line, or
        // headings naming a date beside a money column.
        val statementSaysSo = saysItIsAStatement(lines) || CARD_STATEMENT.containsMatchIn(lines.joinToString(" "))
        val usualReads = usual.size >= MIN_ROWS || (usual.isNotEmpty() && saysItIsAStatement(lines))
        // Any other layout — dates at the end, month first, a date heading
        // several rows, amounts on a line of their own — goes to the reader
        // that looks for a date and an amount wherever they are. The usual
        // reader stays first wherever it reads a statement properly: it
        // checks itself against the running balance column by column.
        // Only when the usual reader finds nothing: where it reads a
        // statement at all it checks itself against the running balance,
        // and a statement's own wording — the summary, the small print — is
        // never mistaken for a payment by it.
        val rows = when {
            usualReads -> usual
            else -> {
                val flexible = FlexibleStatementReader.parse(lines)
                if (flexible.size >= MIN_ROWS || (flexible.isNotEmpty() && statementSaysSo)) flexible else return null
            }
        }
        return sheetOf(rows, sheetName)
    }

    private fun sheetOf(rows: List<Row>, sheetName: String): SheetData =
        SheetData(
            name = sheetName,
            rows = listOf(HEADINGS) + rows.map { row ->
                listOf(
                    row.date.toString(),
                    row.description,
                    row.moneyOutMinor?.let { Money.formatPlain(it) }.orEmpty(),
                    row.moneyInMinor?.let { Money.formatPlain(it) }.orEmpty(),
                    row.balanceMinor?.let { Money.formatPlain(it) }.orEmpty(),
                )
            },
        )

    /** Every transaction line found in [lines], in the order they appear. */
    fun parse(lines: List<String>, today: LocalDate = LocalDate.now()): List<Row> {
        val documentYear = inferYear(lines)
        // On a card the balance is what is owed: it goes up when money is
        // spent, the other way round from a current account.
        val card = CARD_STATEMENT.containsMatchIn(lines.joinToString(" "))
        val read = rollBackYearEnd(readLinesHowever(lines, documentYear), documentYear, today)
        if (read.isEmpty()) return emptyList()

        // Where the money columns sit. Right-aligned, so grouping the end
        // positions across the whole statement recovers the columns even
        // though the text has been flattened.
        val columns = columnsIn(read)
        val balanceColumn = balanceColumnIn(read, columns)
        val directions = directionColumns(read, columns, balanceColumn)

        val result = mutableListOf<Row>()
        var previousBalance: Long? = null
        // Rows seen since the last printed balance. A statement that prints one
        // only at the end of a day leaves several here at a time.
        val pending = mutableListOf<Pair<ReadLine, List<Figure>>>()

        /**
         * Settles every pending row against the balance that has just arrived.
         *
         * The balance has moved by the *sum* of the rows since the last one
         * printed, not by any single row. Comparing it against one row at a
         * time only ever reconciles a group of one, so on a statement with a
         * daily balance almost nothing was proved and almost every row fell
         * through to guesswork. Summed, the arithmetic settles the whole group
         * at once — including which way it went, which is the part that
         * matters.
         */
        fun settle(balance: Long?) {
            if (pending.isEmpty()) {
                if (balance != null) previousBalance = balance
                return
            }
            val before = previousBalance
            val change = if (balance != null && before != null) balance - before else null
            val total = pending.sumOf { kotlin.math.abs(amountIn(it.second)?.minor ?: 0L) }
            val proved = change != null && change != 0L && total != 0L &&
                kotlin.math.abs(change) == total

            pending.forEachIndexed { index, (line, others) ->
                val carriesBalance = index == pending.lastIndex && balance != null
                val rowBalance = if (carriesBalance) balance else null
                result += if (proved) {
                    val size = kotlin.math.abs(amountIn(others)!!.minor)
                    val out = if (card) change!! > 0 else change!! < 0
                    Row(
                        date = line.date,
                        description = line.description,
                        moneyOutMinor = if (out) size else null,
                        moneyInMinor = if (out) null else size,
                        balanceMinor = rowBalance,
                    )
                } else {
                    // Only a group of one can be said to have failed its own
                    // check; a group of several failing says nothing about any
                    // particular row in it.
                    val rowPrevious = if (carriesBalance && pending.size == 1) before else null
                    read(line, others, rowBalance, rowPrevious, directions, card)
                }
            }
            pending.clear()
            if (balance != null) previousBalance = balance
        }

        for (line in read) {
            // A column's total — "STATEMENT TOTALS 0.00 130.89" — is neither
            // a payment nor a balance.
            if (TOTALS_LINE.containsMatchIn(line.description)) continue
            // Wording settles a brought-forward line before anything else. A
            // statement whose columns are not padded out gives no useful
            // position, and reading this as a payment invents an entry the
            // size of the entire balance.
            if (line.figures.size == 1 && isBalanceLine(line.description)) {
                // The opening balance printed under the rows it came before —
                // Capital One puts "Previous Balance 0.00" at the foot. It is
                // not the balance after them, and taking it as that would
                // settle the card at nothing owed.
                if (pending.isNotEmpty() && OPENING_LINE.containsMatchIn(line.description)) {
                    if (previousBalance == null) previousBalance = line.figures.single().minor
                    continue
                }
                settle(line.figures.single().minor)
                continue
            }

            // On a full row the last figure is the balance — that much is
            // true of every statement that prints one. Columns are only
            // needed for rows carrying a single figure, which is where a
            // balance printed once a day leaves nothing to reconcile against.
            val single = line.figures.singleOrNull()
            val balance = when {
                line.figures.size >= 2 -> line.figures.last().minor
                single != null && balanceColumn != null && near(single.endsAt, balanceColumn) ->
                    single.minor
                else -> null
            }
            val others = when {
                line.figures.size >= 2 -> line.figures.dropLast(1)
                balance != null -> emptyList()
                else -> line.figures
            }

            if (others.isEmpty()) {
                // A balance on its own closes the group and is not an entry in
                // its own right.
                settle(balance)
                continue
            }

            pending += line to others
            if (balance != null) settle(balance)
        }
        // Anything after the last printed balance has nothing to be proved
        // against, and is read row by row.
        settle(null)
        return result
    }

    /**
     * Moves the rows before a year end back a year.
     *
     * A statement covering 23 December to 22 January names both years, and the
     * later one is the right guess for most of its rows — but not for the
     * December ones. Given only the year, those came out as *next* December,
     * thirteen months after the payments they describe, which files a month of
     * spending in the wrong year entirely.
     *
     * A statement runs in date order, so a jump backwards of most of a year is
     * the year end itself. Everything before it that was dated by the guess
     * belongs to the year before; rows that carried their own year are left
     * exactly as the bank wrote them.
     */
    private fun rollBackYearEnd(read: List<ReadLine>, fallbackYear: Int?, today: LocalDate): List<ReadLine> {
        if (fallbackYear == null) return read
        val wrap = (0 until read.size - 1).firstOrNull { index ->
            read[index].date.toEpochDay() - read[index + 1].date.toEpochDay() > YEAR_WRAP_DAYS
        } ?: -1

        return read.mapIndexed { index, line ->
            // Rows before the year end — and any the guess put in the future:
            // a statement of only December's rows, printed in January,
            // names only the new year, so "15 Dec" came out as next December.
            val guessed = line.date.year == fallbackYear
            if (guessed && (index <= wrap || line.date.isAfter(today.plusDays(FUTURE_SLACK_DAYS)))) {
                line.copy(date = line.date.minusYears(1))
            } else {
                line
            }
        }
    }

    /** A day's grace either side of midnight before a date counts as still to come. */
    private const val FUTURE_SLACK_DAYS = 1L

    /** A step backwards of more than this is a year end rather than a stray row. */
    private const val YEAR_WRAP_DAYS = 180L

    /** The figure on a row that is its amount, preferring a non-zero one. */
    private fun amountIn(figures: List<Figure>): Figure? =
        figures.firstOrNull { it.minor != 0L } ?: figures.firstOrNull()

    /**
     * Reads one row, using whatever evidence the line offers.
     *
     * The balance is the strongest: it settles both the amount and the
     * direction by arithmetic. When it is absent — plenty of statements print
     * a balance only once a day — the column the figure sits in says the
     * direction instead, and the row is still read rather than abandoned.
     *
     * An amount is always produced when there is a figure to produce one from.
     * Returning nothing leaves the row with no value at all, which the importer
     * can only treat as unreadable, and that silently drops real transactions.
     */
    private fun read(
        line: ReadLine,
        others: List<Figure>,
        balance: Long?,
        previousBalance: Long?,
        directions: Directions,
        card: Boolean = false,
    ): Row {
        val figure = others.firstOrNull { it.minor != 0L }
            ?: others.firstOrNull()
            ?: return Row(
                line.date, line.description, null, null, balance,
                problem = "No amount was found on this line",
            )
        val size = kotlin.math.abs(figure.minor)

        // 1. The balance proves it.
        if (balance != null && previousBalance != null) {
            val change = balance - previousBalance
            if (change != 0L && kotlin.math.abs(change) == size) {
                val out = if (card) change > 0 else change < 0
                return Row(
                    date = line.date,
                    description = line.description,
                    moneyOutMinor = if (out) size else null,
                    moneyInMinor = if (out) null else size,
                    balanceMinor = balance,
                )
            }
        }

        // 2. Otherwise every other kind of evidence, strongest first.
        //
        // Note what is NOT here: "this figure is not in the paid-out column"
        // is not evidence that it is money in. It was, and on a statement
        // whose columns were not proven that inverted the lot — a current
        // account showing £25,000 in and £2,900 out, with every direct debit
        // and card payment recorded as income. A figure only counts as money
        // in when something positively says so.
        //
        // And note what comes *before* the columns: what the line calls
        // itself, whenever the columns were never proved. Where no running
        // balance settles them, the columns are told apart by which is busier
        // — sound on a current account, where a month is dozens of payments
        // against one salary, and exactly backwards on a savings account,
        // where the busy direction is money arriving. A line saying "Received
        // from" or "Interest" is evidence about that row; the busier column is
        // a guess about the whole file, so the row's own wording goes first.
        val said = (if (card) cardDirectionFromWording(line.description) else null)
            ?: directionFromWording(line.description)
        val outward = when {
            // A minus on a card statement is a credit — a refund or a payment
            // to the card — not spending.
            figure.minor < 0L -> !card
            line.marker != null -> line.marker !in CREDIT_MARKERS
            directions.proven && directions.out != null && near(figure.endsAt, directions.out) ->
                true
            directions.proven && directions.inward != null &&
                near(figure.endsAt, directions.inward) -> false
            said != null -> said
            directions.out != null && near(figure.endsAt, directions.out) -> true
            directions.inward != null && near(figure.endsAt, directions.inward) -> false
            else -> null
        }

        // Reaching here with both balances present means the line had a
        // balance to check against and failed the check, which is the more
        // useful thing to say — and usually the reason the direction could
        // not be proven either.
        val mismatched = balance != null && previousBalance != null

        return Row(
            date = line.date,
            description = line.description,
            moneyOutMinor = if (outward != false) size else null,
            moneyInMinor = if (outward == false) size else null,
            balanceMinor = balance,
            problem = when {
                mismatched && outward == null ->
                    "The balance on this line does not match the amount, and nothing " +
                        "said which way the money went; read as money out — check it"
                mismatched -> "The balance on this line does not match the amount; check it"
                // Falling back to money out is not itself a problem. On a
                // current account that is what almost every line is, and now
                // that position is no longer guessed at, the fallback carries
                // ordinary shop names on any statement without a running
                // balance. Flagging those marks half a normal file doubtful,
                // which teaches you to ignore the flag that does mean
                // something. The review screen shows each row's direction
                // before anything is saved, which is the check that belongs
                // here.
                else -> null
            },
        )
    }

    /** One line of the statement, once its date and figures have been read. */
    private data class ReadLine(
        val date: LocalDate,
        val description: String,
        val figures: List<Figure>,
        /** "CR", "DR" and so on, where the bank marks direction with a letter. */
        val marker: String? = null,
    )

    /**
     * The statement rows, read straight if that works and stitched if it does
     * not.
     *
     * PDFBox usually keeps a table row on one line, and everything here is
     * built on that. Usually — some statements are laid out so that each cell
     * comes out on a line of its own:
     *
     * ```
     * 31 Jan 2026
     * Interest
     * 1.23
     * 3,001.23
     * ```
     *
     * Not one of those lines is a transaction by itself, so the whole file
     * came back as "no transaction rows" — a real statement refused with
     * nothing to be done about it.
     *
     * Joining is only tried when reading straight found almost nothing, and
     * only kept when it found more. A file that already reads is never put
     * through it, so a layout that works cannot be broken by this.
     */
    private fun readLinesHowever(lines: List<String>, documentYear: Int?): List<ReadLine> {
        val joined = joinSplitRows(lines)
        val direct = readLines(joined, documentYear)
        val best = if (direct.size >= MIN_ROWS) {
            direct
        } else {
            val stitched = readLines(stitch(joined), documentYear)
            if (stitched.size > direct.size) stitched else direct
        }
        return oldestFirst(best)
    }

    /**
     * The rows oldest first, whichever way the bank printed them.
     *
     * Lloyds and others list the newest payment at the top. Everything below
     * — the running balance most of all — reads a statement in date order: a
     * balance going from £1,500 down the page to £1,250 is £250 *in* when the
     * page runs backwards, and was read as £250 out. Turned round, the
     * arithmetic is right again, rows within a day included.
     */
    private fun oldestFirst(read: List<ReadLine>): List<ReadLine> {
        if (read.size < 2) return read
        val pairs = read.zipWithNext()
        val backwards = pairs.count { (a, b) -> b.date.isBefore(a.date) }
        val forwards = pairs.count { (a, b) -> b.date.isAfter(a.date) }
        return if (backwards > forwards) read.reversed() else read
    }

    /**
     * Mends a row the text came out of in two pieces: the description and
     * amount on one line with no date, and the date with the balance on the
     * line after —
     *
     * ```
     * RHYS EVANS SAVER 04200390237050891 FPI 1.00
     * 14 Jan 26 1.00
     * ```
     *
     * — which is one payment of £1.00 leaving a balance of £1.00. Read as it
     * stood, the first line was taken as a second payment on the day above
     * and the balance thrown away.
     */
    private fun joinSplitRows(lines: List<String>): List<String> {
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i].trim()
            val next = lines.getOrNull(i + 1)?.trim()
            if (next != null &&
                leadingDate(line, ANY_YEAR) == null &&
                trailingFigures(line).isNotEmpty() &&
                describe(line).isNotBlank() &&
                leadingDate(next, ANY_YEAR) != null &&
                trailingFigures(next).isNotEmpty()
            ) {
                val tokens = next.split(WHITESPACE).filter { it.isNotEmpty() }
                val start = trailingRunStart(tokens)
                val dateText = tokens.take(start).joinToString(" ")
                // Only when the dated line is nothing but a date and figures.
                if (leadingDate(dateText, ANY_YEAR) != null && describe(next).isBlank()) {
                    out += "$dateText $line ${tokens.drop(start).joinToString(" ")}"
                    i += 2
                    continue
                }
            }
            out += lines[i]
            i++
        }
        return out
    }

    /**
     * Joins a line holding only a date to the lines that follow it, up to and
     * including its figures.
     *
     * A row ends at the first line that is not money, so a description broken
     * over two lines is gathered and the next row's date is never swallowed.
     * Money-only lines keep being taken because the amount and the balance
     * arrive as separate lines of their own.
     */
    private fun stitch(lines: List<String>): List<String> {
        val joined = mutableListOf<String>()
        var held: String? = null
        var taken = 0
        for (raw in lines) {
            val line = raw.trim()
            // Any year will do here: this only asks whether the line begins
            // with a date, not what that date is.
            val startsARow = line.isNotEmpty() && leadingDate(line, ANY_YEAR) != null
            val current = held
            if (current != null) {
                val complete = trailingFigures(current).isNotEmpty() && !isMoneyOnly(line)
                if (startsARow || line.isEmpty() || taken >= MOST_STITCHED_LINES || complete) {
                    joined += current
                    held = null
                    taken = 0
                } else {
                    held = "$current  $line"
                    taken++
                    continue
                }
            }
            if (startsARow && trailingFigures(line).isEmpty()) {
                held = line
                taken = 0
            } else {
                joined += raw
            }
        }
        held?.let { joined += it }
        return joined
    }

    /** True when a line holds nothing but figures, which is a stray table cell. */
    private fun isMoneyOnly(line: String): Boolean {
        val tokens = line.trim().split(WHITESPACE).filter { it.isNotEmpty() }
        return tokens.isNotEmpty() &&
            tokens.all { looksLikeMoney(it) || it.uppercase() in DIRECTION_MARKERS }
    }

    /** Only used to ask whether a line starts with a date at all. */
    private const val ANY_YEAR = 2000

    /** How many lines a single stitched row may gather. */
    private const val MOST_STITCHED_LINES = 4

    /**
     * Whether the document says outright that it is a bank statement.
     *
     * Used only to let a statement with a single transaction on it through.
     * A running balance line, or headings naming a date beside a money column,
     * is something a letter or a payslip does not have.
     */
    private fun saysItIsAStatement(lines: List<String>): Boolean =
        lines.any { isBalanceLine(it) && trailingFigures(it).isNotEmpty() } ||
            lines.any { line ->
                val text = line.lowercase()
                text.contains("date") && STATEMENT_HEADINGS.any { text.contains(it) }
            }

    /** Column names no document but a statement puts beside a date. */
    private val STATEMENT_HEADINGS = listOf(
        "balance", "paid out", "paid in", "money out", "money in", "payments",
        "receipts", "withdrawn", "deposited", "debit", "credit",
    )

    /**
     * The lines that look like statement rows, in order.
     *
     * Three things about real statements shape this:
     *
     * - **Side panels.** Nationwide and others print a column of account
     *   details down the right — IBAN, sort code, "Average credit balance
     *   £3,778.58" — and the text comes out with those words stuck on the end
     *   of whichever payment shares their line. The panel is cut off first
     *   (see [withoutSidePanel]), or the payment's figure is not at the end
     *   and the row is lost, or worse, the panel's balance is read as one.
     * - **Rows under a date.** A day's second and third payments carry no
     *   date and, until the day's last, no balance: "Contactless Payment
     *   5.00". Within the table they are payments on the day above.
     * - **The shop on the next line.** "Contactless Payment 5.00" is followed
     *   by "FRIERS STORE NEWPORT". Without it every card payment is only
     *   "Contactless Payment", which no rule can put in a category.
     */
    private fun readLines(lines: List<String>, documentYear: Int?): List<ReadLine> {
        val read = mutableListOf<ReadLine>()
        var lastDate: LocalDate? = null
        // A brought-forward balance printed before the first dated row. It is
        // kept until that row gives it a date, so the first day's payments
        // have something to be proved against.
        var opening: Pair<String, List<Figure>>? = null
        // Whether the row just read is a bare "Contactless Payment" still
        // waiting for the shop's name on the next line.
        var wantsPayee = false
        for (raw in lines) {
            val line = withoutSidePanel(raw.trimEnd())
            if (line.isBlank()) continue
            val figures = trailingFigures(line)
            val date = leadingDate(line.trim(), documentYear)

            if (figures.isEmpty()) {
                val last = read.lastOrNull()
                if (wantsPayee && date == null && last != null && isPayeeLine(line)) {
                    read[read.lastIndex] = last.copy(description = "${last.description} ${line.trim()}")
                }
                wantsPayee = false
                continue
            }
            wantsPayee = false

            var description = describe(line)
            val resolved: LocalDate = when {
                date != null -> date
                lastDate == null -> {
                    // The summary at the top can name the new balance as well
                    // as the previous one — Capital One's does. The balance
                    // the rows start from is the previous one, never the new.
                    val kept = opening?.first
                    if (figures.size == 1 && isBalanceLine(description) &&
                        !CLOSING_LINE.containsMatchIn(description) &&
                        (OPENING_LINE.containsMatchIn(description) || kept == null || !OPENING_LINE.containsMatchIn(kept))
                    ) {
                        opening = description to figures
                    }
                    continue
                }
                figures.size >= 2 -> lastDate
                // A figure with nothing but a year beside it is the balance
                // carried to the top of a new page.
                description.isBlank() || YEAR_ONLY.matches(description) -> {
                    description = "Balance carried forward"
                    lastDate
                }
                SUMMARY_LINE.containsMatchIn(description) -> continue
                else -> lastDate
            }
            opening?.let { (text, openingFigures) ->
                read += ReadLine(resolved, text, openingFigures)
            }
            opening = null
            lastDate = resolved
            if (description.isBlank()) continue
            read += ReadLine(resolved, description, figures, trailingMarker(line))
            wantsPayee = BARE_CARD_PAYMENT.matches(description)
        }
        return read
    }

    /**
     * [line] with any side-panel text cut off its end.
     *
     * Only cut when it follows a figure, so a payee that happens to start
     * with one of these words — "SWIFT TRANSFER" — is never touched.
     */
    internal fun withoutSidePanel(line: String): String {
        var text = line
        while (true) {
            val match = SIDE_PANEL.find(text) ?: return text
            text = text.substring(0, match.groups[1]!!.range.last + 1)
        }
    }

    /** True when a line with no figures could be the shop a card payment was made at. */
    private fun isPayeeLine(line: String): Boolean {
        val text = line.trim()
        return text.length >= 3 && !NOT_A_PAYEE.containsMatchIn(text) && text.any { it.isLetter() }
    }

    /**
     * Side-panel wording that ends up on a payment's line: account details,
     * and a balance written with a pound sign, which the table never uses.
     * Group 1 is the end of the figure it follows.
     */
    private val SIDE_PANEL = Regex(
        """(?i)(\.\d{2}[)\-]?)\s+(?:(?:average\s+(?:credit|debit)\s+)?balance\s+£[\d,]+\.\d{2}|""" +
            """average\s+(?:credit|debit)\b.*|iban\b.*|bic\b.*|swift\b.*|sort\s+code\b.*|""" +
            """account\s+no\b.*|account\s+number\b.*|statement\s+(?:date|no|number)\b.*|""" +
            """intermediary\s+bank\b.*|receiving\s+an\b.*|international\s+payment\b.*)$""",
    )

    /** A card payment named only as such, whose shop is on the next line. */
    private val BARE_CARD_PAYMENT = Regex(
        """(?i)^(contactless( payment)?|card payment|debit card payment|visa (purchase|debit)|""" +
            """pos( purchase)?|card purchase|apple pay|google pay)$""",
    )

    /** Lines under a payment that are not the shop's name. */
    private val NOT_A_PAYEE = Regex(
        """(?i)^(effective date|statement|page\b|sort code|account no|iban|bic|swift|""" +
            """date\b|description|balance|average|continued|your .* account)""",
    )

    /** A total or summary line, which is not a payment even inside the table. */
    private val SUMMARY_LINE = Regex("""(?i)\b(total|totals|average|summary|aer|gross|limit)\b""")

    private val YEAR_ONLY = Regex("""^(19|20)\d{2}$""")

    /**
     * The money columns, as end positions, left to right.
     *
     * Positions within [COLUMN_TOLERANCE] of each other are the same column:
     * a figure's width varies with its size, and right alignment is never
     * pixel-exact once a PDF has been flattened to text.
     */
    private fun columnsIn(lines: List<ReadLine>): List<Int> {
        val positions = lines.flatMap { line -> line.figures.map { it.endsAt } }.sorted()
        if (positions.isEmpty()) return emptyList()

        val columns = mutableListOf<Int>()
        var group = mutableListOf(positions.first())
        for (position in positions.drop(1)) {
            if (position - group.last() <= COLUMN_TOLERANCE) {
                group += position
            } else {
                columns += group[group.size / 2]
                group = mutableListOf(position)
            }
        }
        columns += group[group.size / 2]
        return columns
    }

    /**
     * The column holding the running balance, if the statement has one.
     *
     * The rightmost money column is the usual place for it, but not every
     * statement prints one — and on those, the rightmost column is paid-in,
     * which must not be mistaken for a balance or every credit loses its
     * amount entirely.
     *
     * A balance appears against most rows; paid-in appears only against the
     * occasional one. So the rightmost column counts as the balance only when
     * it is used at least as often as any other money column.
     */
    private fun balanceColumnIn(lines: List<ReadLine>, columns: List<Int>): Int? {
        if (columns.size < 2) return null
        val uses = columns.associateWith { column ->
            lines.count { line -> line.figures.any { near(it.endsAt, column) } }
        }
        val rightmost = columns.last()

        // First, does it behave like a running total? On rows carrying both an
        // amount and a balance, a balance moves by that amount. That is
        // self-verifying and settles it outright.
        //
        // It has to come first because plenty of statements print the balance
        // only at the end of each day. Judging the column by how often it is
        // used then rejects it — the paid-out column is on far more rows — and
        // rejecting it costs the reader the one piece of evidence that proves
        // direction by arithmetic, leaving a whole statement to be guessed at.
        if (runningTotalProofs(lines, rightmost) >= MIN_BALANCE_PROOF) return rightmost

        val busiestOther = columns.dropLast(1).maxOfOrNull { uses[it] ?: 0 } ?: 0
        if ((uses[rightmost] ?: 0) < busiestOther) return null

        // And it has to leave the statement with transactions in it. A figure
        // alone in the balance column is a balance and not an entry, so if
        // calling this column the balance would empty most of the rows, it is
        // not a balance — it is the money column, on a statement that prints
        // no running total. Getting that wrong does not misread those rows, it
        // discards them.
        // Nothing above proved this column is a running total, so it is only
        // being taken on position and frequency. On that much evidence it may
        // not cost the file a single row: a figure alone in the balance column
        // is read as a balance rather than an entry, and on a statement with
        // no running total those figures are the amounts themselves.
        //
        // A brought-forward line is exempt. It is a balance on its own by
        // definition, and counting it here would reject the column on exactly
        // the statements that do print one.
        val emptied = lines.count { line ->
            line.figures.size == 1 &&
                near(line.figures.single().endsAt, rightmost) &&
                !isBalanceLine(line.description)
        }
        return rightmost.takeIf { emptied == 0 }
    }

    /**
     * How many rows prove [column] is a running balance.
     *
     * A row proves it by carrying both an amount and a balance where the
     * balance has moved by that amount since the last one printed. Rows in
     * between, where the bank printed no balance, break the chain and simply
     * do not count either way.
     */
    private fun runningTotalProofs(lines: List<ReadLine>, column: Int): Int {
        var previous: Long? = null
        var sinceLast = 0L
        var proofs = 0
        for (line in lines) {
            val last = line.figures.lastOrNull() ?: continue
            val carriesBalance = near(last.endsAt, column)
            val amounts = if (carriesBalance) line.figures.dropLast(1) else line.figures
            sinceLast += kotlin.math.abs(amountIn(amounts)?.minor ?: 0L)
            if (!carriesBalance) continue

            val before = previous
            previous = last.minor
            if (before == null || sinceLast == 0L) {
                sinceLast = 0L
                continue
            }
            val change = last.minor - before
            if (change != 0L && kotlin.math.abs(change) == sinceLast) proofs++
            sinceLast = 0L
        }
        return proofs
    }

    /** Rows that have to agree before a column counts as the running balance. */
    private const val MIN_BALANCE_PROOF = 2

    /**
     * Which column means money out, learned from the rows that prove it.
     *
     * Rather than assuming an order — banks disagree about whether paid-out or
     * paid-in comes first — the rows where a balance is present and moves are
     * used as worked examples, and the majority verdict is applied to the rows
     * where there is nothing to check against. When nothing proves it the
     * columns are still named, but marked unproven so that a row's own wording
     * is trusted ahead of them.
     */
    /**
     * Which money column is which, and whether anything actually proved it.
     *
     * [proven] separates a verdict the running balance worked out from one the
     * busier-column rule guessed at. Both are worth having, but only the first
     * should outrank what a line calls itself.
     */
    private data class Directions(
        val out: Int?,
        val inward: Int?,
        val proven: Boolean,
    )

    private fun directionColumns(
        lines: List<ReadLine>,
        columns: List<Int>,
        balanceColumn: Int?,
    ): Directions {
        if (columns.size < 2) return Directions(null, null, proven = false)
        val moneyColumns = columns.filter { it != balanceColumn }
        if (balanceColumn == null) return byHowBusy(lines, moneyColumns)

        val votes = mutableMapOf<Int, Int>()
        var previousBalance: Long? = null
        for (line in lines) {
            val balance = line.figures.firstOrNull { near(it.endsAt, balanceColumn) }?.minor
            val others = line.figures.filterNot { near(it.endsAt, balanceColumn) }
            val figure = others.firstOrNull { it.minor != 0L }

            if (balance != null && previousBalance != null && figure != null) {
                val change = balance - previousBalance
                if (change != 0L && kotlin.math.abs(change) == kotlin.math.abs(figure.minor)) {
                    val column = columns.minByOrNull { kotlin.math.abs(it - figure.endsAt) }
                    if (column != null) {
                        votes[column] = (votes[column] ?: 0) + if (change < 0) 1 else -1
                    }
                }
            }
            // Same broken chain as in the main read: a row with no balance
            // leaves the next one nothing to be proved against.
            previousBalance = balance
        }

        // A column with more "money left the account" verdicts than the other
        // way is the paid-out column, and one with more the other way is
        // paid-in.
        val out = votes.entries.filter { it.value > 0 }.maxByOrNull { it.value }?.key
        val inward = votes.entries.filter { it.value < 0 }.minByOrNull { it.value }?.key
        if (out == null && inward == null) return byHowBusy(lines, moneyColumns)

        // Only one of the two usually gets proved. A statement is mostly
        // outgoings, so the paid-out column earns its votes early while the
        // handful of credits may never happen to land next to a printed
        // balance. But once one money column is known, the other one is the
        // opposite by elimination — there are only two — and that is a
        // deduction rather than a guess.
        val other = moneyColumns.singleOrNull { it != out && it != inward }
        return Directions(out ?: other, inward ?: other, proven = true)
    }

    /**
     * Which money column is which, judged by how many rows use each.
     *
     * The busier one is paid-out. Not a guess about layout — a fact about
     * accounts: a month holds dozens of card payments and direct debits
     * against a salary and the odd refund. Where the running balance proves
     * nothing, this is the only evidence that covers a whole file at once.
     *
     * Position was tried here and was a coin toss, because banks disagree
     * about whether paid-out or paid-in comes first. How busy a column is does
     * not depend on that convention.
     *
     * It does depend on the kind of account, which is why this verdict is
     * marked unproven. A savings account is mostly money arriving, so on a
     * saver this rule points the wrong way and anything a row says about
     * itself is believed ahead of it.
     *
     * No margin is required beyond one being busier than the other. That would
     * once have been reckless, since losing the call inverts the statement —
     * but "Swap all" on the review screen now undoes an inversion in a single
     * tap, while having no verdict at all leaves every row to be corrected one
     * at a time. Being wrong costs a tap; saying nothing costs two hundred.
     */
    private fun byHowBusy(lines: List<ReadLine>, moneyColumns: List<Int>): Directions {
        if (moneyColumns.size < 2) return Directions(null, null, proven = false)
        val uses = moneyColumns.associateWith { column ->
            lines.count { line -> line.figures.any { near(it.endsAt, column) } }
        }
        val ranked = moneyColumns.sortedByDescending { uses[it] ?: 0 }
        // A tie is genuinely no evidence, and inventing one here would be the
        // coin toss again.
        if (uses[ranked[0]] == uses[ranked[1]]) return Directions(null, null, proven = false)
        return Directions(ranked[0], ranked[1], proven = false)
    }

    /**
     * Which way the money went according to what the line calls itself.
     *
     * Weaker than the balance and weaker than a column the balance proved, but
     * far stronger than a guess — a direct debit is not income, whatever
     * column its figure landed in. Outgoings are tested first because "credit
     * card payment" is money leaving, and the words for money arriving are
     * kept narrow for the same reason.
     */
    /**
     * On a card statement, a payment *to* the card — "Direct Debit Payment -
     * Thank You", "Payment received" — is money in: it pays the card off.
     * "Direct debit" there is how the card was paid, not money going out.
     * Null when the line says nothing of the kind.
     */
    internal fun cardDirectionFromWording(description: String): Boolean? =
        if (CARD_PAYMENT_IN.containsMatchIn(description)) false else null

    internal fun directionFromWording(description: String): Boolean? {
        val text = description.lowercase()
        // "Returned direct debit" is the direct debit's money coming back,
        // so it is tested before "direct debit" can call it money out.
        if (RETURNED_WORDS.containsMatchIn(text)) return false
        if (OUTGOING_WORDS.containsMatchIn(text)) return true
        if (INCOMING_WORDS.containsMatchIn(text)) return false
        return null
    }

    /** Money coming back: a payment the bank returned or reversed. */
    private val RETURNED_WORDS = Regex("""(?i)\b(returned|reversal|reversed|unpaid|recalled)\b""")

    /** A payment made to a card, as its statement words it. */
    private val CARD_PAYMENT_IN = Regex(
        """(?i)\b(payment\s*[-–]?\s*thank\s*you|thank\s*you\s+for\s+your\s+payment|payment\s+received|direct\s+debit\s+payment|paid\s+by\s+direct\s+debit|payment\s+thankyou|card\s+repayment|repayment\s+received)\b""",
    )

    /** How a statement writes "money left the account". */
    private val OUTGOING_WORDS = Regex(
        """(?i)\b(direct debit|standing order|card payment|contactless|debit card|""" +
            """cash withdrawal|withdrawal|atm|cash machine|bill payment|payment to|""" +
            """purchase|pay at pump|faster payment to|transfer to|charge|fee|""" +
            """overdraft interest|interest charged|debit interest|transfer out|fpo)\b""",
    )

    /**
     * And "money arrived". Kept to wordings that cannot mean an outgoing:
     * "credit" alone is in half the card payments on a statement.
     *
     * "Interest" is here because on a savings account it is most of the file,
     * and the ways it can mean money leaving — overdraft interest, interest
     * charged — are named above, where they are tested first.
     */
    private val INCOMING_WORDS = Regex(
        """(?i)\b(salary|wages|payroll|refund|refunded|reimbursement|rebate|cashback|""" +
            """dividend|bacs credit|credit from|credit interest|interest paid|""" +
            """transfer from|paid in|deposit|bgc|giro|payment received|""" +
            """faster payment received|credit transfer|bank credit|credited|""" +
            """received from|receipt|receipts|interest|transfer in|credit in|fpi)\b""",
    )

    /** Markers meaning the money arrived rather than left. */
    private val CREDIT_MARKERS = setOf("CR", "C")

    private fun near(position: Int, column: Int): Boolean =
        kotlin.math.abs(position - column) <= COLUMN_TOLERANCE

    /** How far apart two figures can end and still be the same column. */
    private const val COLUMN_TOLERANCE = 3

    /**
     * The date a statement line starts with.
     *
     * UK statements write it as `01 Mar 2026`, `01/03/2026`, `1 March 2026` or
     * `01 Mar` with the year implied by the statement period; the last of those
     * is rejected here rather than guessed, since a wrong year files a
     * transaction in the wrong month.
     */
    internal fun leadingDate(line: String, fallbackYear: Int? = null): LocalDate? {
        NUMERIC_DATE.find(line)?.let { match ->
            val (d, m, y) = match.destructured
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            return runCatching { LocalDate.of(year, m.toInt(), d.toInt()) }.getOrNull()
        }
        NAMED_DATE.find(line)?.let { match ->
            val (d, name, y) = match.destructured
            val month = MONTHS[name.lowercase().take(3)] ?: return null
            val year = y.toInt().let { if (it < 100) 2000 + it else it }
            // A two-digit "year" more than a year from the statement's is the
            // start of the description ("01 Mar 24 HOUR GARAGE" on a 2026
            // statement), not a year. Within a year it's taken as one: an annual
            // statement's first rows are the year before, in any month.
            val stray = y.length == 2 && fallbackYear != null && fallbackYear != ANY_YEAR &&
                !twoDigitYearFits(year, month, fallbackYear)
            val actualYear = if (stray) fallbackYear!! else year
            return runCatching { LocalDate.of(actualYear, month, d.toInt()) }.getOrNull()
        }
        // "01 Mar" with the year in the statement heading. Only read when a
        // year was found in the document: guessing one files transactions in
        // the wrong year, which is worse than declining the row.
        if (fallbackYear != null) {
            SHORT_DATE.find(line)?.let { match ->
                val (d, name) = match.destructured
                val month = MONTHS[name.lowercase().take(3)] ?: return null
                return runCatching { LocalDate.of(fallbackYear, month, d.toInt()) }.getOrNull()
            }
        }
        return null
    }

    /** A two-digit year is the statement's, or the one either side of it. */
    @Suppress("UNUSED_PARAMETER")
    private fun twoDigitYearFits(year: Int, month: Int, statementYear: Int): Boolean =
        kotlin.math.abs(year - statementYear) <= 1

    /**
     * A year for rows that do not carry one, taken from anywhere in the
     * document — the statement period, a printed-on date, a fully dated row.
     *
     * The latest year present is used, since a statement covering a year end
     * mentions both and the later one is where most of its rows sit.
     */
    internal fun inferYear(lines: List<String>, thisYear: Int = LocalDate.now().year): Int? {
        // Never a year still to come: "Registered in England and Wales No.
        // 2065" in a Lloyds footer was taken as the statement's year, and
        // every row dated "26" was then thrown out as not belonging to it.
        val plausible = FIRST_PLAUSIBLE_YEAR..(thisYear + 1)
        // A year written as part of a date — "12 June 2026", "June 2026",
        // "01/03/2026" — says far more than a four-digit number anywhere.
        // Not the year of a date still to come — "Payment due 18 January
        // 2025" on December's card statement put every row a year late.
        val inDates = lines.filterNot { DUE_LINE.containsMatchIn(it) }
            .flatMap { line -> YEAR_IN_DATE.findAll(line).map { it.groupValues[1].toInt() } }
            .filter { it in plausible }
        if (inDates.isNotEmpty()) return inDates.max()
        val anywhere = lines.flatMap { YEAR.findAll(it).map { match -> match.value.toInt() } }
            .filter { it in plausible }
            .maxOrNull()
        if (anywhere != null) return anywhere
        // Capital One writes the year in two digits and nowhere in full:
        // "Statement date 26 February 26", "as at 26/02/26". Only in a whole
        // date, so the "26" in "26 Jan 130.89" is never taken for one.
        return lines.flatMap { line -> SHORT_YEAR_IN_DATE.findAll(line).map { 2000 + it.groupValues[1].toInt() } }
            .filter { it in plausible }
            .maxOrNull()
    }

    /**
     * The run of figures at the end of a line, in order.
     *
     * Only a trailing run counts. A description can hold digits of its own —
     * `TESCO STORES 3294`, `CARD 1234` — and those are part of the payee, not
     * money. Requiring pence, brackets or a sign keeps them out.
     */
    /**
     * A figure and where it ended on the line.
     *
     * Money columns are right-aligned, so the end position is what stays put
     * from row to row. That position is what says which column a figure is in
     * — the one piece of evidence that survives when a row has no balance to
     * reconcile against.
     */
    internal data class Figure(val endsAt: Int, val minor: Long)

    /** [trailingAmounts], but keeping each figure's column position. */
    internal fun trailingFigures(line: String): List<Figure> {
        val text = line.trimEnd()
        val figures = mutableListOf<Figure>()
        var end = text.length
        while (end > 0) {
            val start = text.lastIndexOf(' ', end - 1) + 1
            val token = text.substring(start, end)
            if (token.isEmpty()) {
                end = start - 1
                continue
            }
            if (token.uppercase() in DIRECTION_MARKERS) {
                end = start - 1
                continue
            }
            if (!looksLikeMoney(token)) break
            val minor = Money.parseOrNull(token) ?: break
            val signed = if (token.startsWith("-") || token.endsWith("-") ||
                (token.startsWith("(") && token.endsWith(")"))
            ) {
                -kotlin.math.abs(minor)
            } else {
                minor
            }
            figures += Figure(endsAt = end, minor = signed)
            end = start - 1
        }
        return figures.asReversed()
    }

    /**
     * The debit/credit letter among a line's trailing figures, if it has one.
     *
     * Banks that mark direction this way state it outright — "42.15 D",
     * "1,862.23 CR" — which is better evidence than any amount of reasoning
     * about columns. It was being stepped over to get at the figures and then
     * thrown away.
     */
    internal fun trailingMarker(line: String): String? {
        val tokens = line.trim().split(WHITESPACE)
        val start = trailingRunStart(tokens)
        return tokens.drop(start).firstOrNull { it.uppercase() in DIRECTION_MARKERS }?.uppercase()
    }

    /**
     * Where a line's trailing run of figures begins.
     *
     * Markers belong to that run only when a figure sits to their left inside
     * it: in "42.15 D 1,957.85" the D marks the 42.15, but in "CARD PAYMENT C
     * 2.10" the C is the last word of the payee. Without that distinction a
     * description ending in a single letter has it eaten off the name and, far
     * worse, is read as a credit — "C" being how some banks write one.
     */
    private fun trailingRunStart(tokens: List<String>): Int {
        var index = tokens.size
        while (index > 0) {
            val token = tokens[index - 1]
            if (!looksLikeMoney(token) && token.uppercase() !in DIRECTION_MARKERS) break
            index--
        }
        // Markers at the left edge of the run have no figure of their own to
        // mark, so they are part of the description after all.
        while (index < tokens.size && tokens[index].uppercase() in DIRECTION_MARKERS) {
            index++
        }
        return index
    }

    internal fun trailingAmounts(line: String): List<Long> {
        val amounts = mutableListOf<Long>()
        for (token in line.trim().split(WHITESPACE).asReversed()) {
            // Some banks mark the direction with a letter beside each figure
            // rather than by column — "42.15 D   1,957.85". The marker sits
            // between the figures, so it is stepped over rather than only
            // trimmed off the end. The balance still decides the direction.
            if (token.uppercase() in DIRECTION_MARKERS) continue
            if (!looksLikeMoney(token)) break
            val minor = Money.parseOrNull(token) ?: break
            amounts += if (token.startsWith("-") || token.endsWith("-") ||
                (token.startsWith("(") && token.endsWith(")"))
            ) {
                -kotlin.math.abs(minor)
            } else {
                minor
            }
        }
        return amounts.asReversed()
    }

    /**
     * A figure, rather than a reference number that happens to sit at the end.
     *
     * Money on a statement is written with pence, so two decimal places are
     * required. `CARD 1234` therefore stays in the description where it belongs.
     */
    private fun looksLikeMoney(token: String): Boolean =
        MONEY.matches(token) && Money.parseOrNull(token) != null

    /**
     * Everything between the date and the figures.
     *
     * The tail is dropped by the same rule that read it — figures and any
     * direction markers among them — rather than by counting tokens, so a
     * stray "D" cannot leave part of the payee behind or eat a word of it.
     */
    private fun describe(line: String): String {
        val tokens = line.trim().split(WHITESPACE)
        var text = tokens.take(trailingRunStart(tokens)).joinToString(" ")
        // Then the date from the front, whichever form it took. First match
        // wins: the forms overlap, and "01 Mar 2026" must not be trimmed to
        // "2026" by the short form running afterwards.
        for (pattern in DATE_PATTERNS) {
            val match = pattern.find(text)
            if (match != null) {
                text = text.removeRange(match.range)
                break
            }
        }
        // Capital One adds the day it was bought: "Ebay O*02-14164 London GBR
        // on 26 Jan". The row is already dated; the payee is the rest.
        text = text.replace(TRAILING_ON_DATE, "")
        return text.trim(' ', '-', '–', '\t')
    }

    /**
     * Wording that means "this is the balance", not "this is a payment".
     * Statements open and close with one, and some repeat it per page.
     */
    /**
     * A line adding up a column: "STATEMENT TOTALS", "Totals", "Total paid
     * out". Not "Total purchase interest", which is a charge like any other.
     */
    private val TOTALS_LINE = Regex(
        """(?i)^(statement\s+totals?|totals?|total\s+(paid|money)\s+(in|out)|total\s+(debits|credits|payments\s+in|payments\s+out|receipts))\s*:?$""",
    )

    /** " on 26 Jan" at the end of a description: the day it was bought, again. */
    private val TRAILING_ON_DATE = Regex("""(?i)\s+on\s+\d{1,2}\s+(jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?$""")

    /** The balance a statement ends on: "Your new balance", "Closing balance", "Carried forward". */
    private val CLOSING_LINE = Regex(
        """(?i)\b(new\s+(closing\s+)?balance|closing\s+balance|carried\s+forward|c/f)\b""",
    )

    /** A credit card's statement: a limit, and a minimum to pay. */
    private val CARD_STATEMENT = Regex("""(?i)\b(credit\s+limit|minimum\s+payment)\b""")

    /** The balance a statement starts from: "Previous balance", "Brought forward", "Opening balance". */
    private val OPENING_LINE = Regex(
        """(?i)\b(previous(\s+statement)?\s+balance|opening\s+balance|brought\s+forward|b/f|balance\s+from\s+previous)\b""",
    )

    /**
     * A balance line, by its wording — never "balance transfer" or a fee,
     * which are money moving, not where the account stands.
     */
    private fun isBalanceLine(text: String): Boolean =
        BALANCE_LINE.containsMatchIn(text) && !NOT_A_BALANCE.containsMatchIn(text)

    private val NOT_A_BALANCE = Regex("""(?i)\bbalance\s+transfer|\btransfer\b|\bfee\b""")

    private val BALANCE_LINE = Regex(
        """(?i)\b(balance|brought forward|carried forward|b/?f|c/?f|opening|closing)\b""",
    )

    /** A line about a payment still to be made: its date says nothing about the rows. */
    private val DUE_LINE = Regex("""(?i)\b(due|pay by|payment date|minimum payment|direct debit will be taken)\b""")

    /** At least this many transaction lines before a PDF counts as a statement. */
    private const val MIN_ROWS = 2

    private val WHITESPACE = Regex("\\s+")

    /** Letters some banks put after a figure to mean debit or credit. */
    private val DIRECTION_MARKERS = setOf("CR", "DR", "C", "D")

    /** `01 Mar`, `1 March` — no year, which comes from the statement heading. */
    private val SHORT_DATE = Regex("""^(\d{1,2})\s+([A-Za-z]{3,9})\.?(?!\s*\d{2,4})""")

    /** Longest form first, so a fuller date is never mistaken for a shorter one. */
    private val DATE_PATTERNS by lazy { listOf(NUMERIC_DATE, NAMED_DATE, SHORT_DATE) }

    private val YEAR = Regex("""\b(19|20)\d{2}\b""")

    /** A year inside a date: `12 June 2026`, `June 2026`, `01/03/2026`. */
    private val YEAR_IN_DATE = Regex(
        """(?i)(?:\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?\s+|\b\d{1,2}[/.-]\d{1,2}[/.-])((?:19|20)\d{2})\b""",
    )
    /**
     * A two-digit year closing a whole date: `26 February 26`, `24 Mar 26`,
     * `26/02/26`. Not followed by more digits or by pence, so `26 Jan 130.89`
     * — a date and an amount — has no year in it.
     */
    private val SHORT_YEAR_IN_DATE = Regex(
        """(?i)(?:\b\d{1,2}\s+(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\.?\s+|\b\d{1,2}[/.-]\d{1,2}[/.-])(\d{2})(?!\d|[.,]\d)""",
    )

    private const val FIRST_PLAUSIBLE_YEAR = 1990
    private const val LAST_PLAUSIBLE_YEAR = 2100

    /** `01/03/2026`, `1-3-26`, `01.03.2026` — at the start of the line. */
    private val NUMERIC_DATE = Regex("""^(\d{1,2})[/.-](\d{1,2})[/.-](\d{2,4})""")

    /**
     * `01 Mar 2026`, `1 March 2026`, and Lloyds' `01 Jun 26`. A two-digit
     * year must stand alone — `01 Mar 12.50` is a date and an amount, not
     * the year 2012.
     */
    private val NAMED_DATE = Regex("""^(\d{1,2})\s+([A-Za-z]{3,9})\.?\s+(\d{4}|\d{2})(?![\d.,])""")

    /**
     * A money token: optional sign or bracket, digits with two decimal places,
     * with or without thousands separators. A trailing minus is included
     * because some banks print debits that way.
     *
     * Both groupings have to be accepted. Requiring the separator meant
     * "1862.23" was not money at all — so any amount of a thousand or more
     * printed without a comma was not merely misread, it was invisible, and
     * the row carrying it was dropped from the import without a word. Plenty
     * of statements print salaries and transfers exactly that way.
     *
     * Separated groups still have to be groups of three, so "1,23.45" is
     * rejected rather than quietly read as some other number.
     */
    private val MONEY =
        Regex("""^[(\-+]?[£$€]?(?:\d{1,3}(?:,\d{3})+|\d+)(?:\.\d{2})[)\-]?$""")

    private val MONTHS = mapOf(
        "jan" to 1, "feb" to 2, "mar" to 3, "apr" to 4, "may" to 5, "jun" to 6,
        "jul" to 7, "aug" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dec" to 12,
    )
}
