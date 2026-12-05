package com.rhys.financetracker.domain

import com.rhys.financetracker.domain.claude.ClaudeModel
import com.rhys.financetracker.domain.claude.ClaudeText
import com.rhys.financetracker.domain.claude.TokenUsage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What goes to Claude has no account numbers; what comes back is shown as it was meant. */
class ClaudeTextTest {

    @Test
    fun `account numbers and sort codes are masked, shop numbers left alone`() {
        assertEquals("Transfer to •••••• ••6684", ClaudeText.maskNumbers("Transfer to 070806 21646684"))
        assertEquals("FPO ••-••-•• ••6684 REF HOLIDAY", ClaudeText.maskNumbers("FPO 07-08-06 21646684 REF HOLIDAY"))
        assertEquals("Card ••4321", ClaudeText.maskNumbers("Card 4929123412344321"))
        assertEquals("TESCO STORES 2231", ClaudeText.maskNumbers("TESCO STORES 2231"))
        assertEquals("Zopa Credit Card ••1486", ClaudeText.maskNumbers("Zopa Credit Card ••1486"))
    }

    @Test
    fun `numbers are masked however the bank writes them`() {
        assertEquals("••••••-••6684", ClaudeText.maskNumbers("070806-21646684"))
        assertEquals("TFR •••••• A/C ••6684", ClaudeText.maskNumbers("TFR 070806 A/C 21646684"))
        assertEquals("REF••5678", ClaudeText.maskNumbers("REF12345678"))
        assertEquals("SC ••-••-•• AC••6684", ClaudeText.maskNumbers("SC070806 AC21646684"))
        assertEquals("Card ••9012", ClaudeText.maskNumbers("Card 4462 1234 5678 9012"))
        assertEquals("Sort code ••-••-••", ClaudeText.maskNumbers("Sort code: 07-08-06"))
        // Money, dates and shop numbers are left alone.
        assertEquals("£1,234.56 on 2026-10-04 at TESCO 2231", ClaudeText.maskNumbers("£1,234.56 on 2026-10-04 at TESCO 2231"))
        assertEquals("DISCOUNT 123456", ClaudeText.maskNumbers("DISCOUNT 123456"))
    }

    @Test
    fun `bullets, bold and headings are read into lines`() {
        val lines = ClaudeText.lines("## Last month\nYou spent **£2,980** in total.\n- Groceries: **£512**\n* Fuel: £180\n\nThat's all.")
        assertEquals(6, lines.size)
        assertEquals(ClaudeText.Line(false, listOf(ClaudeText.Part("Last month", true))), lines[0])
        assertEquals(
            listOf(ClaudeText.Part("You spent ", false), ClaudeText.Part("£2,980", true), ClaudeText.Part(" in total.", false)),
            lines[1].parts,
        )
        assertTrue(lines[2].bullet)
        assertEquals(listOf(ClaudeText.Part("Groceries: ", false), ClaudeText.Part("£512", true)), lines[2].parts)
        assertTrue(lines[3].bullet)
        assertTrue(lines[4].parts.isEmpty())
    }

    @Test
    fun `an unmatched star pair is shown as written`() {
        assertEquals(listOf(ClaudeText.Part("2 ** 3 is 8", false)), ClaudeText.lines("2 ** 3 is 8")[0].parts)
    }

    @Test
    fun `a reply's cost comes from its tokens`() {
        val usage = TokenUsage(input = 10_000, output = 1_000, cacheRead = 20_000, cacheWrite = 5_000)
        // 10k × $4 + 1k × $20 + 20k × $0.20 + 5k × $5, per million.
        assertEquals(0.089, ClaudeModel.OPUS.costOf(usage), 1e-9)
        assertEquals(0.0445, ClaudeModel.SONNET.costOf(usage), 1e-9)
        assertEquals("under 1¢", ClaudeModel.describe(0.004))
        assertEquals("about 9¢", ClaudeModel.describe(0.089))
        assertEquals("about $0.12", ClaudeModel.describe(0.1234))
        assertEquals(ClaudeModel.OPUS, ClaudeModel.byId("no-such-model"))
        assertEquals(ClaudeModel.HAIKU, ClaudeModel.byId("claude-haiku-5-5"))
    }

    @Test
    fun `numbers written in other ways are masked too`() {
        assertEquals("GB•• ••6819", ClaudeText.maskNumbers("GB29 NWBK 6016 1331 9268 19"))
        assertEquals("To GB•• ••6819", ClaudeText.maskNumbers("To GB29NWBK60161331926819"))
        assertEquals("Acc ••6684", ClaudeText.maskNumbers("Acc 2164 6684"))
        assertEquals("A/C ••6684", ClaudeText.maskNumbers("A/C 2164-6684"))
        assertEquals("Amex ••8431", ClaudeText.maskNumbers("Amex 3714 496353 98431"))
        assertEquals("FPS SAM ••••••", ClaudeText.maskNumbers("FPS SAM 070806"))
        // Money and dates stay as they are.
        assertEquals("£120000 saved, 1,200.00 out, 2025 to 2026", ClaudeText.maskNumbers("£120000 saved, 1,200.00 out, 2025 to 2026"))
    }
}
