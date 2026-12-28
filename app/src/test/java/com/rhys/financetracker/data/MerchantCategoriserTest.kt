package com.rhys.financetracker.data

import com.rhys.financetracker.data.importer.MerchantCategoriser
import com.rhys.financetracker.data.importer.TransactionFingerprint
import com.rhys.financetracker.domain.model.TransactionType
import com.rhys.financetracker.domain.model.TransactionType.INCOME
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Filing a thousand imported rows by hand is a spending history nobody builds,
 * so the descriptions a UK statement actually contains have to be recognised —
 * including the ones where a shorter rule would grab the wrong category first.
 */
class MerchantCategoriserTest {

    private fun categoryFor(
        description: String,
        type: TransactionType = TransactionType.EXPENSE,
        learned: Map<String, String> = emptyMap(),
    ) = MerchantCategoriser.categoryFor(description, type, learned)

    private fun learned(vararg pairs: Pair<String, String>): Map<String, String> =
        pairs.associate { (merchant, category) ->
            TransactionFingerprint.normaliseDescription(merchant) to category
        }

    @Test
    fun `money moved to a saver is savings, not spending`() {
        // The payment that starts the saving was the one thing never counted
        // as saving: a standing order to a saver at another bank looked like
        // ordinary spending, so a household saving every month was shown as
        // having saved nothing.
        assertEquals("Savings", categoryFor("TRANSFER TO SAVER"))
        assertEquals("Savings", categoryFor("REGULAR SAVER 12345678"))
        assertEquals("Savings", categoryFor("NATIONWIDE ISA 998812"))
        assertEquals("Savings", categoryFor("MONEYBOX"))
        assertEquals("Savings", categoryFor("NS AND I PREMIUM BONDS"))
        assertEquals("Savings", categoryFor("STANDING ORDER TO SAVINGS"))
        // Nationwide's saver, and the one that was still coming through as
        // ordinary spending: "Transfer to START TO SAVE".
        assertEquals("Savings", categoryFor("Transfer to START TO SAVE"))
        assertEquals("Savings", categoryFor("Transfer to START TO SAVE ISA 998812"))
    }

    @Test
    fun `money coming back out of a saver is savings, not income`() {
        // The half that was missing. Only payments into a saver were counted,
        // so a month that emptied its savings was reported as a month that
        // saved nothing — rather than one that took money out.
        assertEquals("Savings", categoryFor("Transfer from START TO SAVE", INCOME))
        assertEquals("Savings", categoryFor("SAVINGS WITHDRAWAL", INCOME))
        assertEquals("Savings", categoryFor("TRANSFER FROM SAVINGS", INCOME))
        assertEquals("Savings", categoryFor("NS AND I", INCOME))
        // And a real wage is still a wage.
        assertEquals("Salary", categoryFor("SALARY ACME LTD", INCOME))
    }

    @Test
    fun `cash out of a machine is cash, not spending`() {
        // Taking £50 out spends nothing — it is £50 in a pocket. Counted as
        // spending it inflates the month twice: once at the machine and again
        // when the cash is actually spent.
        assertEquals("Cash", categoryFor("CASH WITHDRAWAL"))
        assertEquals("Cash", categoryFor("ATM 4432 CARDIFF"))
        assertEquals("Cash", categoryFor("LINK CASH MACHINE"))
        assertEquals("Cash", categoryFor("CASHPOINT HIGH ST"))
        assertEquals("Cash", categoryFor("NOTEMACHINE LTD"))
        assertEquals("Cash", categoryFor("COUNTER WITHDRAWAL"))
        // And cash going back in is the same words the other way.
        assertEquals("Cash", categoryFor("CASH DEPOSIT", INCOME))
        assertEquals("Cash", categoryFor("BRANCH DEPOSIT", INCOME))
    }

    @Test
    fun `savings wins over cash when a withdrawal names the saver`() {
        // "Withdrawal" alone is cash; a withdrawal from savings is savings.
        // The order of the two rules is what decides it.
        assertEquals("Savings", categoryFor("SAVINGS WITHDRAWAL", INCOME))
        assertEquals("Cash", categoryFor("WITHDRAWAL", INCOME))
    }

    @Test
    fun `the everyday wordings a saver actually uses are all recognised`() {
        listOf(
            "TRANSFER TO SAVER", "REGULAR SAVER 12345678", "TRIPLE ACCESS SAVER 15",
            "FLEX INSTANT SAVER", "ONLINE SAVER", "HELP TO SAVE", "Transfer to START TO SAVE",
            "NATIONWIDE ISA 998812", "CASH ISA 4432", "LIFETIME ISA", "FIXED RATE BOND",
            "NS AND I PREMIUM BONDS", "MONEYBOX", "VANGUARD INVESTMENTS",
            "HARGREAVES LANSDOWN", "MONZO POT", "EMERGENCY FUND", "SAVINGS ACCOUNT 88",
            "STANDING ORDER TO SAVINGS",
        ).forEach { description ->
            assertEquals(description, "Savings", categoryFor(description))
        }
    }

    @Test
    fun `a shop and a person are not savings for starting the same way`() {
        // Keywords match at the start of a word, so "saver" reaches SAVERS the
        // shop and "isa" reaches ISABELLAS. Both are ordinary spending.
        listOf(
            "SAVERS HEALTH AND BEAUTY 204", "ISABELLAS FLOWERS", "LISA EVANS",
            "SAVE THE CHILDREN", "CHIP SHOP", "THE CHIPPY", "POT NOODLE CO",
            "GOALS SOCCER CENTRE", "SPACE NK APOTHECARY", "ATMOSPHERE BAR",
        ).forEach { description ->
            assertNotEquals(description, "Savings", categoryFor(description))
            assertNotEquals(description, "Cash", categoryFor(description))
        }
    }

    @Test
    fun `a payee cut short by the bank is still recognised`() {
        // Statements truncate to the width of the column, and every one of
        // these came through uncategorised because the full name never
        // appeared: "SAMSUNGFINAN", "DWR CYMRU WE", "NCC COLLECTI".
        assertEquals("Credit & loans", categoryFor("Direct debit SAMSUNGFINAN"))
        assertEquals("Water", categoryFor("Direct debit DWR CYMRU WE"))
        assertEquals("Car insurance", categoryFor("Direct debit PC/GOSKIPPY INS"))
        assertEquals("Groceries", categoryFor("COSTCO WHOLESALE #120"))
    }

    @Test
    fun `a short word is never treated as a truncation`() {
        // The tolerance only applies to words long enough to name one payee.
        // At five characters a cut-off word is half the alphabet.
        assertNull(categoryFor("SAMS"))
        assertNull(categoryFor("COST"))
    }

    @Test
    fun `matching a phrase's first word is not a truncation of the phrase`() {
        // What the truncation rule cost on its first outing: "SAINSBURYS" is
        // the whole of the first word of "sainsburys petrol", so the weekly
        // shop was read as a cut-off petrol station and filed under Fuel. A
        // real truncation runs past the space, as "SAMSUNGFINAN" does.
        assertEquals("Groceries", categoryFor("SAINSBURYS LOCAL 42"))
        assertEquals("Groceries", categoryFor("SAINSBURYS 0421"))
        // And the phrase itself still wins where it genuinely applies.
        assertEquals("Fuel", categoryFor("SAINSBURYS PETROL 88"))
    }

    @Test
    fun `recognises the everyday shops`() {
        assertEquals("Groceries", categoryFor("TESCO STORES 3294"))
        assertEquals("Groceries", categoryFor("ALDI 812 CARDIFF"))
        assertEquals("Fuel", categoryFor("SHELL FILLING STN"))
        assertEquals("Coffee & snacks", categoryFor("GREGGS PLC 1042"))
        assertEquals("Subscriptions", categoryFor("NETFLIX.COM"))
        assertEquals("Council tax", categoryFor("CARDIFF COUNCIL TAX"))
        assertEquals("Shopping", categoryFor("AMAZON.CO.UK*A12BC"))
    }

    @Test
    fun `a longer rule wins over the shorter one it contains`() {
        // Each of these would be filed wrongly if the broader rule ran first.
        assertEquals("Mobile", categoryFor("TESCO MOBILE LTD"))
        assertEquals("Takeaways", categoryFor("UBER EATS"))
        assertEquals("Energy", categoryFor("SHELL ENERGY RETAIL"))
        assertEquals("Fuel", categoryFor("SAINSBURYS PETROL 41"))
    }

    @Test
    fun `income is read separately from spending`() {
        assertEquals("Salary", categoryFor("ACME LTD SALARY", TransactionType.INCOME))
        assertEquals("Refunds", categoryFor("REFUND ASOS", TransactionType.INCOME))
        // The same words mean nothing on the spending side.
        assertNull(categoryFor("SALARY", TransactionType.EXPENSE))
    }

    @Test
    fun `paying a credit card off is a transfer, not income`() {
        val transfers = MerchantCategoriser.PEOPLE_IN
        assertEquals(transfers, categoryFor("Direct Debit Payment - Thank You", INCOME))
        assertEquals(transfers, categoryFor("PAYMENT RECEIVED - THANK YOU", INCOME))
        assertEquals(transfers, categoryFor("Thank you for your payment", INCOME))
        // A refund on the card is still a refund.
        assertEquals("Refunds", categoryFor("REFUND AMAZON", INCOME))
    }

    @Test
    fun `what you decided before beats the built-in guess`() {
        // Sainsbury's is groceries by default, but this one was filed as Fuel
        // and should stay there on every later import.
        val history = learned("SAINSBURYS SPRUCE HILL" to "Fuel")
        assertEquals("Fuel", categoryFor("SAINSBURYS SPRUCE HILL", learned = history))
        assertEquals("Groceries", categoryFor("SAINSBURYS LOCAL 42"))
    }

    @Test
    fun `a remembered payee still matches when the reference changes`() {
        // Banks add and drop trailing numbers between exports.
        val history = learned("VIRGIN MEDIA PAYMENTS" to "Broadband")
        assertEquals(
            "Broadband",
            categoryFor("VIRGIN MEDIA PAYMENTS 998812", learned = history),
        )
    }

    @Test
    fun `a keyword buried inside a longer word does not match`() {
        // "tfl" sits inside "neTFLix", which filed every Netflix payment under
        // public transport until matching was anchored to the start of a word.
        assertEquals("Subscriptions", categoryFor("NETFLIX.COM"))
        // The anchor must not cost us the fragment matching it is there for:
        // "sainsbury" still has to match "sainsburys".
        assertEquals("Groceries", categoryFor("SAINSBURYS 0421"))
    }

    @Test
    fun `a card payment is spending, even unnamed`() {
        // The bank says only that a card was used. It is still spending, and
        // saying that much beats leaving it as nothing at all — but it comes
        // last, so anything that names a real payee wins first.
        assertEquals("Card spending", categoryFor("Contactless Payment"))
        assertEquals("Card spending", categoryFor("CARD PAYMENT"))
        assertEquals("Groceries", categoryFor("CARD PAYMENT TESCO STORES"))
    }

    @Test
    fun `paying a person for work is recognised by what the work is`() {
        // A name matches nothing and never will. What can be read is the
        // service beside it.
        assertEquals("People & services", categoryFor("WINDOW CLEANER"))
        assertEquals("Hair & beauty", categoryFor("Standing order HAIRDRESSER"))
        // A bare name is still left alone — guessing at one is worse.
        assertNull(categoryFor("PETER ROCHE"))
    }

    @Test
    fun `the new groups' categories are found`() {
        assertEquals("Takeaways", categoryFor("DELIVEROO CO UK"))
        assertEquals("Takeaways", categoryFor("JUST EAT.CO.UK LTD"))
        assertEquals("Takeaways", categoryFor("DOMINOS PIZZA"))
        assertEquals("Coffee & snacks", categoryFor("STARBUCKS CARDIFF"))
        assertEquals("Eating out", categoryFor("PIZZA EXPRESS"))
        assertEquals("Taxis", categoryFor("UBER *TRIP"))
        assertEquals("Taxis", categoryFor("BOLT.EU/O/2610"))
        assertEquals("Public transport", categoryFor("TRAINLINE.COM"))
        assertEquals("TV licence", categoryFor("Direct debit TV LICENCE MBP"))
        assertEquals("Pet insurance", categoryFor("Direct debit PETPLAN LTD"))
        assertEquals("Vets", categoryFor("VETS4PETS NEWPORT"))
        assertEquals("Pets", categoryFor("PETS AT HOME"))
        assertEquals("Pharmacy", categoryFor("WELL PHARMACY"))
        assertEquals("Dentist & opticians", categoryFor("SPECSAVERS OPTICIANS"))
        assertEquals("Electronics", categoryFor("CURRYS ONLINE"))
        assertEquals("Bank charges", categoryFor("NON-STERLING TRANSACTION FEE"))
        assertEquals("Bank charges", categoryFor("INTEREST"))
        assertEquals("Bank charges", categoryFor("UNARRANGED OVERDRAFT FEE"))
        // Interest earned is still money in, not a charge.
        assertEquals("Interest", categoryFor("GROSS INTEREST", TransactionType.INCOME))
    }

    @Test
    fun `an unknown payee is left alone rather than guessed at`() {
        // An empty category is obvious and quick to fix; a wrong one is neither.
        assertNull(categoryFor("J SMITH"))
        assertNull(categoryFor("FPO 88213"))
        assertNull(categoryFor(""))
        assertNull(categoryFor("   "))
    }

    @Test
    fun `pay from an employer with a two-word name isn't money from a person`() {
        assertFalse(MerchantCategoriser.isMoneyWithAPerson("BGC ACME HEALTH", com.rhys.financetracker.domain.model.TransactionType.INCOME))
        assertTrue(MerchantCategoriser.isMoneyWithAPerson("H PAYNE", com.rhys.financetracker.domain.model.TransactionType.INCOME))
    }

    @Test
    fun `a shop's bank isn't the shop, and Pret isn't PrettyLittleThing`() {
        assertEquals("Credit & loans", MerchantCategoriser.ruleCategory("TESCO BANK CARD PAYMENT"))
        assertEquals("Groceries", MerchantCategoriser.ruleCategory("TESCO STORES 3294"))
        assertNotEquals("Coffee & snacks", MerchantCategoriser.ruleCategory("PRETTYLITTLETHING"))
        assertEquals("Coffee & snacks", MerchantCategoriser.ruleCategory("PRET A MANGER"))
    }

    @Test
    fun `what was filed for one shop isn't used for another whose name starts the same`() {
        fun filed(vararg rows: Pair<String, String>) = MerchantCategoriser.learnedFrom(rows.toList())
        assertEquals("Groceries", MerchantCategoriser.categoryFor("Tesco", learned = filed("TESCO MOBILE 8823" to "Mobile")))
        assertEquals("Taxis", MerchantCategoriser.categoryFor("Uber", learned = filed("UBER EATS HELP" to "Takeaways")))
        assertEquals("Subscriptions", MerchantCategoriser.categoryFor("AMAZON PRIME*2K3", learned = filed("Amazon" to "Shopping")))
        assertEquals(null, MerchantCategoriser.categoryFor("COS", learned = filed("COSTA COFFEE 221" to "Coffee & snacks")))
        // The same shop still is, whatever the apostrophe and accents.
        assertEquals("Treats", MerchantCategoriser.categoryFor("McDonald's", learned = filed("MCDONALDS 1022 LEEDS" to "Treats")))
        assertEquals("Treats", MerchantCategoriser.categoryFor("MCDONALDS 1022 LEEDS", learned = filed("McDonald\u2019s" to "Treats")))
        assertEquals("Coffee & snacks", MerchantCategoriser.categoryFor("Caff\u00e8 Nero"))
        assertEquals("Clothes", MerchantCategoriser.categoryFor("Hobbs", learned = filed("HOBBS LEEDS" to "Clothes")))
        // The commonest filing counts, and a nameless payment teaches nothing.
        assertEquals("Fun", MerchantCategoriser.categoryFor("HOBBS", learned = filed("HOBBS" to "Fun", "HOBBS" to "Clothes")))
        assertEquals("Card spending", MerchantCategoriser.categoryFor("Card payment", learned = filed("Card payment" to "Groceries")))
    }

    @Test
    fun `short names count only when they're the whole of it`() {
        assertEquals("Fuel", MerchantCategoriser.categoryFor("Pump 3012"))
        assertEquals("Mobile", MerchantCategoriser.categoryFor("Three"))
        assertNotEquals("Fuel", MerchantCategoriser.categoryFor("The Pump House"))
        assertNotEquals("Mobile", MerchantCategoriser.categoryFor("Three Horseshoes"))
    }

    @Test
    fun `shops that were left uncategorised, as the bank and Google Wallet write them`() {
        fun filed(what: String) = MerchantCategoriser.categoryFor(what)
        assertEquals("Fuel", filed("PUMP 3752 from"))
        assertEquals("Eating out", filed("Riverside Sports Bar"))
        assertEquals("Eating out", filed("Windsor Castle"))
        assertEquals("Eating out", filed("MAB RETAIL - ONLINE APP"))
        assertEquals("Pets", filed("PETWISE AQUATICS LIMITED"))
        assertEquals("Holidays", filed("BUTLINS 0330 100 6648"))
        assertEquals("Hair & beauty", filed("SumUp *Joes Barbers"))
        // A person who shares a word with a shop is still a person.
        assertEquals("Transfers & payments", filed("Faster payment to Amy Barr"))
        assertEquals("Transfers & payments", filed("Transfer to Zara Khan"))
    }
}
