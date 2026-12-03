package com.rhys.financetracker.data

import com.rhys.financetracker.data.importer.FlexibleStatementReader
import com.rhys.financetracker.data.importer.PdfStatementParser
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Two credit card statements, as their PDFs read out. */
class CardStatementTest {

    private fun lines(name: String): List<String> =
        requireNotNull(javaClass.classLoader?.getResourceAsStream("statements/$name")) { "missing $name" }
            .bufferedReader().readLines()

    @Test
    fun `Capital One - the year only in two digits, and the rows read`() {
        val text = lines("capital-one.txt")
        // "Statement date 26 February 26", "as at 26/02/26": nowhere in full.
        assertEquals(2026, PdfStatementParser.inferYear(text, thisYear = 2026))
        val rows = PdfStatementParser.parse(text)
        val ebay = rows.single()
        assertEquals(LocalDate.of(2026, 1, 27), ebay.date)
        // The day it was bought, " on 26 Jan", is not part of the payee.
        assertEquals("Ebay O*02-14164-34703 London GBR", ebay.description)
        assertEquals(13_089L, ebay.moneyOutMinor)
        assertNull(ebay.moneyInMinor)
        // What's owed after it — not the "Previous Balance 0.00" printed under it.
        assertEquals(13_089L, ebay.balanceMinor)
        assertNull(ebay.problem)
        assertNotNull(PdfStatementParser.toSheet(text, "Capital One"))
    }

    @Test
    fun `Zopa - spending out, payments in, interest and fees kept`() {
        val rows = PdfStatementParser.parse(lines("zopa.txt"))
        assertEquals(7, rows.size)
        assertEquals(listOf(4_999L, 2_706L, 899L, 1_200L, 162L), rows.mapNotNull { it.moneyOutMinor })
        assertEquals(listOf(999L, 1_200L), rows.mapNotNull { it.moneyInMinor })
        assertEquals("Total purchase interest", rows.last().description)
        assertEquals(8_766L, rows.last().balanceMinor)
        assertTrue(rows.all { it.problem == null })
    }

    @Test
    fun `a column's totals are not a payment`() {
        val text = lines("capital-one.txt")
        assertTrue(PdfStatementParser.parse(text).none { "TOTALS" in it.description })
    }

    @Test
    fun `Capital One - paying it off by Direct Debit is money in, and the summary is not a row`() {
        val text = lines("capital-one-repaid.txt")
        val rows = PdfStatementParser.parse(text)
        assertEquals(
            listOf("Tesco Stores 3294 Newport GBR", "Direct Debit Payment - Thank You", "Amazon.co.uk*AB12C London GBR"),
            rows.map { it.description },
        )
        assertEquals(listOf(4_560L, null, 4_350L), rows.map { it.moneyOutMinor })
        assertEquals(listOf(null, 3_999L, null), rows.map { it.moneyInMinor })
        val sheet = requireNotNull(PdfStatementParser.toSheet(text, "Capital One"))
        assertEquals(3, sheet.rows.size - 1) // under the headings
    }

    @Test
    fun `Capital One - the any-layout reader finds only the payments too`() {
        val rows = FlexibleStatementReader.parse(lines("capital-one-repaid.txt"), LocalDate.of(2026, 4, 1))
        // Not "Protect Your Identity", "is", "New transactions", "Payments
        // received", "Mr A Customer at" or "Dear Mr A Customer, Your Direct Debit".
        assertEquals(
            listOf("Tesco Stores 3294 Newport GBR", "Direct Debit Payment - Thank You", "Amazon.co.uk*AB12C London GBR"),
            rows.map { it.description },
        )
        assertEquals(listOf(4_560L, null, 4_350L), rows.map { it.moneyOutMinor })
        assertEquals(listOf(null, 3_999L, null), rows.map { it.moneyInMinor })
    }

    @Test
    fun `a card's payment wording`() {
        assertEquals(false, PdfStatementParser.cardDirectionFromWording("Direct Debit Payment - Thank You"))
        assertEquals(false, PdfStatementParser.cardDirectionFromWording("PAYMENT RECEIVED - THANK YOU"))
        assertNull(PdfStatementParser.cardDirectionFromWording("Tesco Stores"))
    }

    @Test
    fun `a statement of December's rows printed in January dates them last December`() {
        // Only the new year is written anywhere, so the guess for "15 Dec"
        // was next December — in the future — and every subscription on the
        // card looked stopped, judged against a day that hasn't come.
        val rows = PdfStatementParser.parse(
            listOf(
                "Statement date 3 January 2026",
                "Credit limit £1,000.00",
                "Date   Description                Amount",
                "15 Dec AUDIBLE UK                  8.99",
                "20 Dec AMAZON.CO.UK                24.50",
            ),
            today = LocalDate.of(2026, 1, 10),
        )
        assertEquals(listOf(LocalDate.of(2025, 12, 15), LocalDate.of(2025, 12, 20)), rows.map { it.date })
    }

    @Test
    fun `a two-digit year is only read from a whole date`() {
        // "26 Jan 130.89" is a date and an amount, with no year in it.
        assertNull(PdfStatementParser.inferYear(listOf("27 Jan EBAY on 26 Jan 130.89"), thisYear = 2026))
        assertEquals(2025, PdfStatementParser.inferYear(listOf("Statement date 3 March 25"), thisYear = 2026))
    }

    @Test
    fun `a payment due next year doesn't make December's rows next year's`() {
        val text = listOf(
            "Statement date 22 December 2024",
            "Payment due 18 January 2025",
            "15 Dec TESCO STORES 12.50",
        )
        assertEquals(2024, PdfStatementParser.inferYear(text, thisYear = 2026))
    }

    @Test
    fun `a balance transfer is money moving, not the balance`() {
        val text = listOf(
            "Credit card statement",
            "Statement date 22 January 2026",
            "Previous balance 0.00",
            "03 Jan TESCO STORES 20.00",
            "12 Jan BALANCE TRANSFER 2,500.00",
            "13 Jan Balance transfer fee 75.00",
            "20 Jan AMAZON 10.00",
        )
        val rows = PdfStatementParser.parse(text)
        assertEquals(4, rows.size)
        assertEquals(250_000L, rows.single { it.description == "BALANCE TRANSFER" }.moneyOutMinor)
        assertEquals(7_500L, rows.single { it.description == "Balance transfer fee" }.moneyOutMinor)
    }
}
