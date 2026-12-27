package com.rhys.financetracker.data

import com.rhys.financetracker.data.importer.MerchantCategoriser
import com.rhys.financetracker.data.live.BankAlertParser
import com.rhys.financetracker.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Banking app alerts in the shapes banks send them. The exact wording varies
 * by bank and changes over time, so these cover the shapes rather than one
 * bank's sentence.
 */
class BankAlertParserTest {

    private fun read(title: String?, text: String?) = BankAlertParser.parse(title, text)

    @Test
    fun `card spending at a shop`() {
        val alert = read("Nationwide", "You've spent £12.50 at TESCO STORES 3012 on your card ending 1234.")!!
        assertEquals(1_250L, alert.amountMinor)
        assertEquals(TransactionType.EXPENSE, alert.type)
        assertEquals("TESCO STORES 3012", alert.payee)
        assertEquals("1234", alert.ending)
    }

    @Test
    fun `amount first`() {
        val alert = read("Card payment", "£4.20 at Costa Coffee")!!
        assertEquals(420L, alert.amountMinor)
        assertEquals("Costa Coffee", alert.payee)
    }

    @Test
    fun `the balance after is not the payment`() {
        val alert = read("Lloyds", "£12.50 has gone out of your account ending 5678 to SHELL WAKEFIELD. Your balance is now £840.10")!!
        assertEquals(1_250L, alert.amountMinor)
        assertEquals(TransactionType.EXPENSE, alert.type)
        assertEquals("SHELL WAKEFIELD", alert.payee)
    }

    @Test
    fun `thousands and pence`() {
        assertEquals(125_000L, read(null, "You paid £1,250.00 to Halifax Mortgage")!!.amountMinor)
        assertEquals(125_000L, read(null, "You paid £1250 to Halifax Mortgage")!!.amountMinor)
        assertEquals(1_250L, read(null, "You paid £12.5 to Ann")!!.amountMinor)
    }

    @Test
    fun `money in from a person`() {
        val alert = read("Money in", "You've received £250.00 from H PAYNE.")!!
        assertEquals(TransactionType.INCOME, alert.type)
        assertEquals(25_000L, alert.amountMinor)
        assertEquals("H PAYNE", alert.payee)
    }

    @Test
    fun `someone paid you`() {
        val alert = read("Monzo", "Hannah Payne paid you £20.00")!!
        assertEquals(TransactionType.INCOME, alert.type)
        assertEquals("Hannah Payne", alert.payee)
    }

    @Test
    fun `payment received is money in, not out`() {
        val alert = read(null, "Payment received: £45.00 from EMPLOYER LTD")!!
        assertEquals(TransactionType.INCOME, alert.type)
        assertEquals("EMPLOYER LTD", alert.payee)
    }

    @Test
    fun `a refund is money in`() {
        assertEquals(TransactionType.INCOME, read(null, "Refund of £9.99 from Amazon")!!.type)
    }

    @Test
    fun `sending money to a person`() {
        val alert = read(null, "You sent £30.00 to Ross Evans from your account")!!
        assertEquals(TransactionType.EXPENSE, alert.type)
        assertEquals("Ross Evans", alert.payee)
    }

    @Test
    fun `a time is not the shop`() {
        val alert = read(null, "You spent £3.10 at 10:23 at Greggs")!!
        assertEquals("Greggs", alert.payee)
    }

    @Test
    fun `wallet style puts the shop in the title`() {
        val alert = read("Tesco Express", "£8.40 with Visa •••• 4321")
        // No direction word: from a bank, read nothing rather than guess.
        assertNull(alert)
        // From Google Wallet, a tap is a card payment.
        val tap = BankAlertParser.parse("Tesco Express", "£8.40 with Visa •••• 4321", assumeSpending = true)!!
        assertEquals(840L, tap.amountMinor)
        assertEquals(TransactionType.EXPENSE, tap.type)
        assertEquals("Tesco Express", tap.payee)
        assertEquals("4321", tap.ending)
        val short = BankAlertParser.parse("Costa Coffee", "£3.10 with Mastercard ••1234", assumeSpending = true)!!
        assertEquals("Costa Coffee", short.payee)
        assertEquals("1234", short.ending)
        // Even from Wallet, a refund is money back, and a card being added is nothing.
        assertEquals(
            TransactionType.INCOME,
            BankAlertParser.parse("ASOS", "Refund of £20.00 to Visa •••• 4321", assumeSpending = true)!!.type,
        )
        assertNull(BankAlertParser.parse("Google Wallet", "Your Visa •••• 4321 is ready to use", assumeSpending = true))
        // Wallet's own name is not the shop.
        assertEquals(
            "Card payment",
            BankAlertParser.parse("Google Wallet", "£5.00 with Visa •••• 4321", assumeSpending = true)!!.payee,
        )
        val paid = read("Tesco Express", "Paid £8.40 with Visa •••• 4321")!!
        assertEquals("Tesco Express", paid.payee)
        assertEquals("4321", paid.ending)
    }

    @Test
    fun `no name falls back to a plain description`() {
        assertEquals("Card payment", read("Nationwide", "Card payment of £5.00")!!.payee)
    }

    @Test
    fun `things that are not payments are ignored`() {
        assertNull(read("Nationwide", "Your one-time passcode is 123456. Never share it."))
        assertNull(read(null, "Your card payment of £50.00 at ASOS was declined"))
        assertNull(read(null, "A Direct Debit of £45.00 to British Gas will be taken tomorrow"))
        assertNull(read(null, "Your balance is £840.10"))
        assertNull(read(null, "Hannah requested £10.00 from you"))
        assertNull(read(null, "Your statement is ready to view"))
        assertNull(read(null, "Approve your payment of £20.00 to Amazon in the app"))
        assertNull(read("Lloyds", "Log in to see your latest offers"))
    }

    @Test
    fun `an overpayment goes to the borrowing`() {
        val alert = read("Nationwide", "You've made a £100.00 overpayment to your mortgage.")!!
        assertEquals(10_000L, alert.amountMinor)
        assertEquals(TransactionType.EXPENSE, alert.type)
        assertEquals("mortgage", alert.toBorrowing)
        assertEquals("Overpayment to mortgage", alert.payee)
        assertEquals("loan", read(null, "Overpayment of £50.00 made towards your car loan")!!.toBorrowing)
        assertEquals("credit card", read(null, "You paid £200.00 to your credit card")!!.toBorrowing)
        assertNull(read(null, "You spent £4.20 at Costa")!!.toBorrowing)
    }

    @Test
    fun `confirmations from payment apps and shops`() {
        val klarna = read("Klarna", "You've paid £25.00 to ASOS with Klarna")!!
        assertEquals("ASOS", klarna.payee)
        assertEquals(TransactionType.EXPENSE, klarna.type)
        val paypal = read("PayPal", "You sent £10.00 to Ross Evans")!!
        assertEquals("Ross Evans", paypal.payee)
        val order = read("Order confirmed", "Your order of £18.40 from Deliveroo is confirmed")!!
        assertEquals(1_840L, order.amountMinor)
        assertEquals("Deliveroo", order.payee)
    }

    @Test
    fun `statement ready alerts`() {
        assertEquals(true, BankAlertParser.isStatementReady("Nationwide", "Your statement is ready to view"))
        assertEquals(true, BankAlertParser.isStatementReady("Lloyds", "A new statement is available in the app"))
        assertEquals(false, BankAlertParser.isStatementReady("Lloyds", "You spent £4.20 at Costa"))
        assertNull(read("Nationwide", "Your statement is ready to view"))
    }

    @Test
    fun `a wallet tap names the card it was paid with, never as the shop`() {
        val zopa = BankAlertParser.parse("Tesco Express", "£31.38 with Zopa Credit Card ••1486", assumeSpending = true)!!
        assertEquals("Tesco Express", zopa.payee)
        assertEquals("Zopa Credit Card", zopa.card)
        assertEquals("1486", zopa.ending)
        assertEquals(TransactionType.EXPENSE, zopa.type)
        // Spending on a Zopa card is not paying Zopa off.
        assertEquals(null, zopa.toBorrowing)
        val flex = BankAlertParser.parse("Greggs", "£1.25 with Nationwide FlexDirect ••1302", assumeSpending = true)!!
        assertEquals("Greggs", flex.payee)
        assertEquals("Nationwide FlexDirect", flex.card)
        // A network alone names no card.
        assertEquals(null, BankAlertParser.parse("Costa Coffee", "£3.10 with Mastercard ••1234", assumeSpending = true)!!.card)
    }

    @Test
    fun `a security message is known for one, so it is never kept`() {
        assertEquals(true, BankAlertParser.isSecurityMessage("Barclays", "Your code is 482913. Never share it."))
        assertEquals(true, BankAlertParser.isSecurityMessage("Approve this payment", "£45.00 at Amazon — tap to approve"))
        assertEquals(true, BankAlertParser.isSecurityMessage("Monzo", "Someone logged in to your account"))
        assertEquals(false, BankAlertParser.isSecurityMessage("Monzo", "You spent £4.20 at Pret"))
        assertNull(BankAlertParser.parse("Barclays", "Use one-time passcode 482913 to pay £45.00"))
    }

    @Test
    fun `money not settled yet or undone isn't a payment`() {
        assertNull(BankAlertParser.parse("Lloyds", "Pending transaction of £100.00 at SHELL"))
        assertNull(BankAlertParser.parse("Nationwide", "Your payment of £30.00 to EE was returned unpaid"))
        assertNull(BankAlertParser.parse("Monzo", "Your refund of £20.00 is on its way"))
        assertNull(BankAlertParser.parse("Barclays", "£45.00 is on hold at HOTEL"))
    }

    @Test
    fun `a shop with at, to or with in its name is read whole, and filed as its statement line is`() {
        fun wallet(title: String) = BankAlertParser.parse(title, "£40.00 with Visa •••• 1234", assumeSpending = true)!!.payee
        assertEquals("Tesco Pay at Pump 3012", wallet("Tesco Pay at Pump 3012"))
        assertEquals("George at Asda", wallet("George at Asda"))
        assertEquals("Food to Go", wallet("Food to Go"))
        assertEquals("Fuel", MerchantCategoriser.categoryFor(wallet("Tesco Pay at Pump 3012")))
        assertEquals("Shopping", MerchantCategoriser.categoryFor(wallet("George at Asda")))
        // Banks that put the shop in the title.
        assertEquals("Tesco Pay at Pump", BankAlertParser.parse("Tesco Pay at Pump", "You spent £40.00")!!.payee)
        assertEquals("TESCO PAY AT PUMP 3012", BankAlertParser.parse("Card payment", "You spent £40.00 at TESCO PAY AT PUMP 3012")!!.payee)
        // Cut to "Pump" by an earlier version.
        assertEquals("Fuel", MerchantCategoriser.categoryFor("Pump 3012"))
        assertEquals(null, MerchantCategoriser.categoryFor("Pumpkin Patch Farm"))
    }

    @Test
    fun `a title that tells of the payment still gives only the name`() {
        assertEquals("Alex", BankAlertParser.parse("Transfer to Alex", "£20.00 sent")!!.payee)
        assertEquals("Tesco", BankAlertParser.parse("Payment at Tesco", "£12.00 spent")!!.payee)
        assertEquals("TESCO", BankAlertParser.parse("You've spent £9.00 at TESCO", null)!!.payee)
        assertEquals("Boots", BankAlertParser.parse("Contactless at Boots", "£4.00 spent")!!.payee)
    }

    private fun name(title: String, text: String?, wallet: Boolean = false) =
        BankAlertParser.parse(title, text, assumeSpending = wallet)?.payee

    @Test
    fun `a payment that couldn't be taken isn't one, however the apostrophe is written`() {
        assertNull(BankAlertParser.parse("Lloyds", "Your payment of £50.00 to British Gas couldn\u2019t be taken"))
    }

    @Test
    fun `the shop is the first name after to or at, and may start with a card's word or a number`() {
        assertEquals("Greggs at Leeds Station", name("Starling", "You paid £4.00 to Greggs at Leeds Station"))
        assertEquals("George at Asda", name("Starling", "You paid £15.00 to George at Asda"))
        assertEquals("Costa", name("Chase", "Thanks to Chase, you spent £4.00 at Costa"))
        assertEquals("CARD FACTORY 221", name("Nationwide", "You've spent £4.50 at CARD FACTORY 221 on your card ending 1234."))
        assertEquals("KLARNA", name("Lloyds", "£45.00 has gone out of your account ending 5678 to KLARNA. Your balance is now £10.00"))
        assertEquals("3 MOBILE", name("Barclays", "You paid £10.00 to 3 MOBILE"))
        assertEquals("Greggs", name("Monzo", "You spent £4.00 at 10:23 at Greggs"))
        assertEquals("EG On The Move", name("Monzo", "You spent £40.00 at EG On The Move on 12 Dec"))
        assertEquals("STOKE ON TRENT COUNCIL", name("Lloyds", "£85.00 has gone out of your account to STOKE ON TRENT COUNCIL."))
        assertEquals("YO! Sushi", name("Lloyds", "You've spent £12.00 at YO! Sushi"))
        assertEquals("Tesco", name("Google Wallet", "Paid £3.00 to Apple Pay card at Tesco"))
    }

    @Test
    fun `a name ends at a new line or the words after it`() {
        assertEquals("TESCO STORES 3012", name("Nationwide", "You've spent £12.50 at TESCO STORES 3012\nYour balance is £840.10"))
        assertEquals("Hobbs", name("Chase", "You spent £22.50 at Hobbs today"))
        assertEquals("Pret A Manger", name("Chase", "You spent £4.50 at Pret A Manger and earned £0.04 cashback"))
    }

    @Test
    fun `a wallet's card is never the shop, with or without its digits`() {
        assertEquals("Tesco Express", name("Tesco Express", "£8.40 with Zopa Credit Card", wallet = true))
        assertEquals("Tesco Express", name("Zopa Credit Card ••1486", "Tesco Express £8.40", wallet = true))
        assertEquals("Tesco Express", name("Samsung Wallet", "Tesco Express £8.40 Visa ****1234", wallet = true))
        assertEquals("Tesco Express", name("You've spent £8.40", "Tesco Express"))
        assertEquals("Card payment", name("You've spent £8.40", "Tap to see details"))
        assertEquals("Card payment", name("HSBC UK", "Card payment of £5.00"))
    }

    @Test
    fun `cash, refunds, interest and wages keep the word that says so`() {
        assertEquals("Cash withdrawal at SAINSBURYS LEEDS", name("Nationwide", "Cash withdrawal of £50.00 at SAINSBURYS LEEDS"))
        assertEquals("Cash", MerchantCategoriser.categoryFor("Cash withdrawal at SAINSBURYS LEEDS"))
        assertEquals("Refund from ASOS", name("Lloyds", "Refund of £9.99 from ASOS"))
        assertEquals("Interest", name("Nationwide", "Interest of £1.20 has been paid into your account"))
        val wage = BankAlertParser.parse("You've been paid", "You\u2019ve been paid £1,850.00 by ACME LTD")!!
        assertEquals(TransactionType.INCOME, wage.type)
        assertEquals("ACME LTD", wage.payee)
        val deposit = BankAlertParser.parse("Lloyds", "You paid a £100.00 deposit to Haven Holidays")!!
        assertEquals(TransactionType.EXPENSE, deposit.type)
        assertEquals("Haven Holidays", deposit.payee)
        // Money in that names nobody isn't money with a person, left out of income.
        assertNull(MerchantCategoriser.categoryFor("Money in", TransactionType.INCOME))
    }

    @Test
    fun `money sent to somebody is told from money spent with them`() {
        assertEquals(true, BankAlertParser.parse("Monzo", "You sent £30.00 to Alex Smith")!!.sentToSomebody)
        assertEquals(true, BankAlertParser.parse("Santander", "You transferred £30.00 to Alex Smith")!!.sentToSomebody)
        assertEquals(false, BankAlertParser.parse("Starling", "You paid £30.00 to Alex Smith")!!.sentToSomebody)
    }
}
