package com.rhys.financetracker.data.releases

import java.time.LocalDate

/**
 * What changed in each version, in plain words, newest first: shown once
 * after an update, and all of it under Settings → What's new.
 *
 * Every release adds its entry at the top. A test checks the top one is the
 * version being built, so an update never arrives without saying what's in it.
 */
object ReleaseNotes {

    data class Release(
        val version: String,
        val date: LocalDate,
        /** The one line that sums it up. */
        val headline: String,
        val changes: List<String>,
    )

    /** Every release, newest first. */
    val ALL: List<Release> = listOf(
        Release(
            "2.19.0", LocalDate.of(2026, 12, 29), "Two phones: a new link, encrypted by the app",
            listOf(
                "Two phones finds and connects to the other phone in a new way, the one Tickit uses. Pairing, one phone waits and the other looks for it. If a try fails, it starts again by itself for up to two minutes instead of giving up.",
                "Everything the phones send each other is now encrypted by the app itself, on top of the encryption the connection already has. The keys are made new for every sync and never sent or kept, so only your two phones can read it.",
                "Pairing shows a six-digit code instead of four. It's the same on both screens only if the two phones are talking straight to each other; if it differs, say No. Nothing is sent until you've both said Yes.",
                "Anything changed, cut short or repeated on the way is refused, and the sync stops.",
                "If the phones can't connect, it says what to turn on or allow, and what the last problem was. Send that on if it keeps failing.",
                "Put 2.19 on both phones: it can't talk to older versions. Phones already paired stay paired.",
            ),
        ),
        Release(
            "2.18.0", LocalDate.of(2026, 12, 28), "Every statement kept, and sorted for you",
            listOf(
                "Statements are kept: the file itself and every line on it. Open an account and tap a statement to see each line ticked off against your payments, or to open the file. They stay on this phone, in the app's own storage; opening one hands that file to the app you view it in.",
                "Double check goes by every line. A line that isn't in the app is shown with Add it, and a payment that's on no line is shown too, so everything on a kept statement is accounted for.",
                "Statements from before this version weren't kept. Import each one again, once: it says Keep it, adds nothing twice, and from then on its lines are checked as well.",
                "Sort everything and Double check now run by themselves: after a statement or a bank alert comes in, when you open the app, and once a day. What needs you is in Needs a look.",
                "Bills in twice are put right. A car loan set up for the 1st but taken by the bank on the 18th was counted on both days. The one the app had guessed gives way to the bank's, and after two months running the bill moves to its real day.",
                "A bill the app added that never went out is put away once your statements cover those days and don't show it. Needs a look says which, and Put it back undoes it. Payments the bank told of, and ones you typed or changed, are never put away for you.",
                "Uncategorised no longer lists money moved between your own accounts: paying a card, a loan or a saver has nothing to be sorted.",
                "The app knows many more shops, pubs, holiday parks and pet shops, and a payment named after your card takes its shop's name from the statement.",
            ),
        ),
        Release(
            "2.17.0", LocalDate.of(2026, 12, 27), "Double check, and safer syncing",
            listOf(
                "Each person's page has a Double check everything button, under Statements. It goes over all that's been uploaded for them and says what's missing, what's in twice, and what doesn't add up.",
                "Where two statements print a balance, it checks every payment between them against the bank's own figures. When they agree, that stretch is proved: nothing missing, nothing twice. When they don't, it says how much is out and between which dates.",
                "It also finds months with no statement, the same statement on two accounts, payments counted here that the statement never showed, regular payments that didn't go out, and payments deleted since a statement came in.",
                "Nothing changes until you say. An extra copy is put away, not deleted, with its category, receipt and breakdown moved to the one that's kept, and Undo puts it back. Say Both are real or It's right and it isn't pointed out again.",
                "Payments from alerts are recognised as statement lines are: Tesco Pay at Pump is Fuel, not an uncategorised \"Pump\", and shops like Card Factory, 3 Mobile and George at Asda keep their names. Cash, refunds, interest and money sent to somebody say what they are. Ones already in are sorted the first time you open the app.",
                "When your bank's alert doesn't name the shop and Google Wallet's does, the payment takes the shop's name and category. Before, whichever came second was ignored.",
                "Filing one shop no longer files another whose name starts the same: Tesco Mobile isn't Tesco, and Uber Eats isn't Uber.",
                "Two phones: put 2.17 on both before you sync again. A sync now goes in whole or not at all, and says when it can't. Before, a name used for two things on the two phones could make it say Synced with nothing changed.",
                "What one phone keeps up by itself (when a bill is next due, a balance from the bank, its own sorting) no longer undoes what you changed on the other. A category you chose, a breakdown, a receipt and a statement's own figures aren't lost to a later edit on the other phone.",
                "A payment alerted on one phone and on the other's statement is one payment, so is a bill you each set up, and two people's payments in the same minute stay two. An account deleted on one phone but used since on the other stays.",
                "A phone has to prove it's the paired one before anything at all is sent. Restoring a backup, undoing one or clearing all data stops the phones syncing until you pair them again, so two different sets of records can't mix.",
                "Syncing tries harder to connect, keeps the screen on, can be stopped, and says what to do when the other phone isn't found.",
            ),
        ),
        Release(
            "2.16.0", LocalDate.of(2026, 12, 7), "Two phones",
            listOf(
                "Settings → Two phones keeps both your phones up to date with each other. Hold them close, open the page on both and tap the same button: they talk over Bluetooth and Wi-Fi, never the internet, and receipt pictures come across too.",
                "The first time, you pair them: tap This phone has our money on the phone with your records and Take the other phone's on the other, then check both show the same four digits. The other phone's records are replaced; a copy is kept for a week.",
                "After that, Sync now on both whenever you're together. Each phone gets what the other added, changed or deleted; if you both changed the same payment, the later change is kept. A regular bill the app adds on both phones is still one payment.",
                "Behind it, every record now has a name that's the same on both phones, and the database notes each change and deletion itself. A restore or Delete everything on one phone isn't sent to the other as deletions.",
            ),
        ),
        Release(
            "2.15.0", LocalDate.of(2026, 12, 5), "Safe to spend, first",
            listOf(
                "Home says what's safe to spend until payday at the top, under your name, so the answer you open the app for is the first thing you see.",
                "A wage the app pays in itself lands on the working day before a weekend or bank holiday, as the bank pays it, so \"Safe to spend\" doesn't count on money that hasn't come yet.",
                "Breakdowns: a category opened from Spending counts the rest of the shop under the payment's own category (Fuel showed £0 before); Spending's pace line and a category tapped on Home count a broken-down payment by its parts, as Spent does.",
                "Spending compares this month with last month by the same day, not with the whole of last month.",
                "Sort spending opens on all time, so it shows the same payments Home and Needs a look count. After an import, the ones it couldn't sort are a tap away: Sort them now.",
                "Savings: two goals on one saver count its balance once in All goals together; Put by each month is now Planned each month, since it's what you planned.",
                "Privacy: Delete everything also removes the copy kept to undo a restore, which goes by itself after a week, and exported files waiting to be shared. Statement text copied to send on has its numbers masked and is marked private. IBANs, Amex numbers, split account numbers and sort codes on their own are masked before anything goes to Claude, and its note says plainly what it sees. On Android 12 and older, the recent-apps preview is hidden while the lock is on.",
                "Balances: the app now keeps when each balance was read, so on that day only bank alerts that came after it move the balance on. A statement later replacing one of that day's alerts, or a balance typed in the next morning, no longer counts a payment twice or drops one. A card paid off from the bank is matched by the same rule.",
                "A payment broken down and then filed as savings or a transfer counts as that, whole — not as savings and spending both.",
                "Advice: a shortfall asks for the least a month, from now on, that keeps the balance above nothing — not the whole of the lowest point in one go. The forecast's part-first-month check looks at the person or account shown.",
                "Statements: two-digit years within a year of the statement's are read as years again, so an annual statement's first rows are right; only ones further off (\"24 HOUR GARAGE\" on a 2026 statement) are taken as the payee.",
                "A bill on the joint account that's one person's isn't taken off the other's Left to spend. An older statement imported later doesn't change what Needs a look says about the latest, and undoing an import clears its note.",
                "Examples and hints in the app use made-up names.",
            ),
        ),
        Release(
            "2.14.0", LocalDate.of(2026, 12, 3), "The last of the check-over",
            listOf(
                "Pay day moves to the Friday before when it falls on a weekend or bank holiday, so \"Safe to spend until\" and the wage's day are right.",
                "Advice only says a category is down near the month's end, when the month can fairly be compared, and a coming shortfall says how much a month would close it.",
                "Breakdowns count the same everywhere: money in and out, the category list and reports all count a split payment by its parts. A category opened from Spending stays on the person you were looking at and totals only that category's part.",
                "Bank alerts: a payment alerted after the bank told you the balance comes off it, rather than waiting a day.",
                "A statement that doesn't add up stays in Needs a look after you import it, until a statement that does comes in or you say it's fine. Needs a look and Sort spending give the same count of payments to sort.",
                "The forecast leaves out a first month you only have part of; a payee starting with two numbers (\"24 HOUR GARAGE\") no longer moves the date a year; an account named like a loan that you set back to money held stays as you set it.",
                "The PIN wait gets longer each time it runs out, and Clear all data is all or nothing. A category's \"Warn me over\" is now called that, so it isn't mixed up with the Budget tab. \"Left to spend\" on a past month says what was left, and bills are only taken off the person they're for.",
                "TalkBack: headings are marked, rows read as one, ▲ ▼ → × are said in words, advice says how serious it is in words, card spending says \"On a card\" and a chart's chosen key is announced.",
            ),
        ),
        Release(
            "2.13.0", LocalDate.of(2026, 12, 3), "More from the check-over",
            listOf(
                "Needs a look tells you when a bank alert couldn't be added, with a way to choose its account, so the money isn't quietly missing.",
                "What you owe on a card or loan is typed as a plain amount — £250 owed is 250 — instead of a minus.",
                "Importing: picking a person never guesses which of their accounts; the wage is matched with your salary, not a transfer the day before; a card's own export (purchases as plain figures) is read as spending; turning one row round keeps your other ticks; a payment read from a PDF and then a CSV isn't added twice; pay by Bank Giro Credit from a two-word employer counts as income.",
                "Sorting: a run of Sort everything you start can be put back from Needs a look; the count says only what it can put back; Tesco Bank card payments aren't groceries and PrettyLittleThing isn't Pret.",
                "Live payments: two banks' alerts are only made one move when something says it's a move; a regular payment is matched to one alert, once, so a £50 cash withdrawal after a £50 standing order is still added.",
                "Figures: progress reports' \"left over\" is the same as Home's, and says \"More went out\" rather than \"Needs improving\"; the spending pace counts what Spent counts; Home and Spending move on when a new month starts while the app is open; account totals ignore archived accounts.",
                "Smaller things: the cash pot can't go below nothing; deleting a savings goal unlinks its payments; a picture that can't be added says why; a CSV export can't run spreadsheet formulas; Clear all data also removes shared receipt copies; line graphs work with TalkBack.",
            ),
        ),
        Release(
            "2.12.0", LocalDate.of(2026, 12, 3), "The whole app checked over",
            listOf(
                "Statements always go into the account you chose for them — two of you each with a \"Current account\" no longer get mixed up — and the review says \"Going into Alex · Current account\" with a way back if it's wrong.",
                "Reading statements: card refunds and payments to the card are money in, balance transfers are payments, December rows aren't put a year out, dates like \"1 Mar 2026\" are read, a £25,000 spreadsheet figure stays an amount, and card balances are what you owe.",
                "Importing: new spending isn't skipped for matching an old transfer, shopping at Tesco isn't taken for paying a Tesco card, and setting the columns by hand still checks for what's already in.",
                "Backups: restoring keeps a copy of what was there, with \"Undo the restore\"; receipts and import history stay where they still fit; a sub-category made after its group no longer stops a restore. Automatic backup asks for a folder when you turn it on, shows when it last ran, and tells you if it can't.",
                "Regular payments: resuming one carries on from today instead of filling in every month it was paused; changing how often moves its next date; nothing is added twice overnight; an early or bigger Christmas wage isn't added again; deleting or archiving an account pauses its payments.",
                "Live payments: an alert hours later only counts as the same payment if it's the same account or shop; a bank's balance only goes on an account it's sure of; \"American Golf\" isn't American Express; pending, on-hold and returned payments aren't added.",
                "Home: \"Safe to spend until 28 Dec\" — what's in the bank less regular bills before payday, worked out from your wage, not Child Benefit — and \"Usually left each month\". Tiles grow with large text instead of cutting off balances.",
                "Payments: Undo after deleting brings back the breakdown and receipt; \"Make a copy for today\" and \"Put away (not counted)\" say what they do; changing a category asks \"Just this one\" or all from that payee.",
                "Savings goals: \"Take out\" works, and a goal on a saver no longer counts what's saved twice. Editing an archived account or category keeps it archived.",
                "The app lock: fingerprint or face, with your PIN to fall back on — the phone's own unlock code no longer gets in. Locking keeps your place, and the recent-apps preview shows nothing while locked.",
                "Ask Claude: leaving mid-answer keeps the answer, and errors are in plain words. Receipts without a readable date look back further for their payment.",
                "Easier with TalkBack and large text: switches, tabs, dates and errors read properly; month changes are announced. The currency setting, which changed nothing, is gone.",
            ),
        ),
        Release(
            "2.11.0", LocalDate.of(2026, 12, 2), "A careful look over the budget and your privacy",
            listOf(
                "Tap a figure on the budget sheet to see the payments behind it — someone's own, or everyone's for the line — with a button to change their part or the line.",
                "The sheet's sums are exact: everyone's parts add up to the line to the penny, a joint part scales with the rest, and a line not yet split is shared evenly.",
                "Changing a line's usual amount counts from this month on. Months already scored keep the budget they had, so raising the food budget now doesn't rewrite how June did.",
                "The page updates as soon as payments come in, and a month with nothing imported yet says so instead of scoring it. A line with nothing chosen to count isn't scored until it has.",
                "Clearer score wording — \"Kept to 5 of 6 lines\" and how much over in total — and \"went over\" now means over by more than the aims allow. Each figure has a mark (✓ ≈ △ ▲ ▼) so colour isn't the only way to tell, and works with TalkBack and larger text.",
                "Deleting a line, and leaving the spreadsheet check without saving, now ask first. A typo in an amount is pointed out rather than ignored, and £0 just for this month leaves a line out of that month's score.",
                "Privacy: account numbers, sort codes and card numbers are masked before anything goes to Claude. Security codes from bank alerts are never kept in the alerts log, and notifications keep amounts off the lock screen.",
                "Settings → Clear all data now clears everything: the budget, the cash pot, receipts, the alerts log, card endings, reports and the Claude chat.",
            ),
        ),
        Release(
            "2.10.0", LocalDate.of(2026, 11, 19), "The budget as a sheet, and its own tab",
            listOf(
                "Budget is now the fourth tab along the bottom, and Accounts has moved to More → Accounts.",
                "The budget is laid out like your spreadsheet: a row for each line, a column for each of you and one for the total. Each figure is what was spent, with the budget under it, green, amber or red by how it's going — with the spent and score rows at the bottom.",
                "Set up from your spreadsheet, each person's column goes to them by name, so Rhys's figures are Rhys's. Each of you is measured against your own part by your own accounts' spending. Joint account spending is shared between you; the menu can give it a column of its own instead.",
                "Tap someone's figure to change their part of a line; the total follows.",
                "A graph of each month's budget against what was spent, the months that went over in red. Tap a month to see it.",
            ),
        ),
        Release(
            "2.9.0", LocalDate.of(2026, 11, 19), "A budget, from your spreadsheet",
            listOf(
                "New: More → Budget. Choose the household spreadsheet you started with and its outgoings become your monthly budget — everyone's figures added up, each matched to the category its spending lands in, or the loan or saver it's paid into. You check them all before anything is saved. Or start from what you've spent lately.",
                "Each month gets a score for how well you kept to it, with the months before alongside, a streak for months within budget, and what's left to spend.",
                "Bills are limits: keep under them. Fuel and the food shop are aims: going over isn't a big problem — a fifth over still counts, and more than that only costs half marks. An aim can follow what you usually spend, and any line can be changed for one month only — a long trip, Christmas.",
                "When a budget keeps not fitting — a bill that's gone up, an aim that's always beaten — the page suggests a better amount, to take or leave.",
                "Saving and paying off count too: a line for the saver or the car loan is met when the money goes in.",
                "Ask Claude can see the budget, so you can ask how you're doing against it.",
            ),
        ),
        Release(
            "2.8.1", LocalDate.of(2026, 11, 11), "Fixes",
            listOf(
                "Money between the two of you — \"EVANS RHYS\" — is recognised as a move even when the app only knows your first names.",
                "A statement recognised by its account number still keeps the name it's addressed to, so filing it under someone teaches the app that name.",
                "Sort everything counts card payments it moves under \"Card payments put on their card\", not as older mistakes.",
                "Ask Claude: if the phone's secure storage can't be read — after restoring a phone, say — it asks for the key again instead of not opening. The whole conversation, look-ups and follow-ups included, is now tested on every build.",
            ),
        ),
        Release(
            "2.8.0", LocalDate.of(2026, 11, 11), "Ask Claude about your money",
            listOf(
                "Ask Claude, under More, is now a conversation: ask anything about your money — where it went last month, what subscriptions you pay, how to save £200 a month — and Claude looks through your accounts, payments and bills in the app to answer, with the figures to back it up.",
                "Claude can only look: it can't move money or change anything, and account, sort code and card numbers are never sent. Each answer shows roughly what it cost.",
                "It uses your own Claude API key from platform.claude.com, kept encrypted on the phone, paid for by what you ask — usually a few pence a question. The page explains how to get one. Choose Opus, Sonnet or Haiku in its settings.",
                "Sharing a month's summary with the Claude app is still there, in Ask Claude's settings, and needs no key.",
            ),
        ),
        Release(
            "2.7.0", LocalDate.of(2026, 11, 10), "Card payments on their card, statements where they belong",
            listOf(
                "Fixed: a Google Wallet tap — \"£31.38 with Zopa Credit Card ••1486\" — took the card's name for the shop, put the tap on the first current account, and with a Zopa or Capital One card called it paying the card off. Taps now go on the card they were paid with, and older ones are moved there when Home opens.",
                "Fixed: statements went to whoever they were addressed to, so a joint Nationwide statement addressed to one of you could go to that person's Lloyds account. Each statement's sort code and account number, or card number, is now remembered against the account it went to, and the next one from that account goes there by itself. The bank named at the top is used too, and with more than one account to choose from the app asks rather than picking the first.",
                "Fixed: \"One-off\" was offered beside regular bills like the energy and the TV licence. A bill paid by direct debit or standing order, or paid in more than one month, now says Regular instead.",
                "Sort everything has been reworked: card payments go on their card, older mistakes are put right, money between the two of you — \"EVANS RHYS\" — is a move rather than spending, and a payment naming the sort code and account number of a statement you've brought in becomes a move to that account. The results list only what changed.",
                "New: Ask Claude, under More, shares a summary of the month with the Claude app to ask what stands out and where you could cut back. You see exactly what's shared first — totals, categories and payees, never an account or card number.",
            ),
        ),
        Release(
            "2.6.0", LocalDate.of(2026, 10, 27), "Spending by group, and price rises",
            listOf(
                "\"Where it went\" on Spending, and Spending by category on Home, show your spending by group — Food, Transport, Shopping — each with everything in it, so the picture is clear at a glance. Tap a group to see all its payments, or Every category to see them all apart.",
                "When a bill or subscription goes up — Netflix from £10.99 to £12.99 — Bills & subscriptions says by how much, and what that comes to over a year. Needs a look says so once, with OK to put it away.",
                "Search by amount: type 12.50 in Payments to find every payment of exactly £12.50, as well as any with it in the name.",
                "A balance below nothing reads \"−£250.00\", the way a bank writes it, rather than \"£-250.00\".",
                "New marks point out each of these where it is.",
            ),
        ),
        Release(
            "2.5.0", LocalDate.of(2026, 10, 27), "Tips, and New where things are new",
            listOf(
                "Each page has a short tip about what you can do there, one at a time — \"Got it\" brings the next, and \"Turn tips off\" stops them.",
                "Anything new is marked New, with a note saying where it is: whose account first, One-off on a payment, Left over a month, Sort them out, categories in groups. New marks stay on even with tips off, and things added in later updates are always pointed out once.",
                "Settings → Tips & reminders puts every tip and pop-up in one place: tips, New marks, the How you're doing and Needs a look pop-ups, the back-up reminder, statement-ready reminders, and Show every tip again.",
                "Fixed: money boxes now open a number keyboard, and on many phones it has no minus. An account's balance has a ± button for overdrawn, or what's owed on a card; anywhere else a stray minus is ignored.",
                "Fixed: \"a statement is missing\" no longer nags about savings, ISAs and loans, which get a statement once a year — and a month whose statement had nothing in it can be marked \"It was empty\".",
                "Fixed: a new payment starts on your default account, or your first everyday account, rather than whichever came first — sometimes a saver or a card.",
                "Fixed: where there's no account to choose yet, the payment form says so instead of leaving a blank space.",
            ),
        ),
        Release(
            "2.4.1", LocalDate.of(2026, 10, 22), "Payments from alerts added once",
            listOf(
                "A payment told by two apps at once — Google Wallet and your card's own app a second apart — is added once. Alerts are now read one at a time, so the second always sees the first.",
                "Money moved between two of your own banks, told by both (sent from one, received by the other), is one move between your accounts — not spending at one and income at the other.",
                "A payment you typed in, or added from a receipt, just before the bank's alert came is matched to the alert instead of being added again.",
                "Payments added twice like this before are tidied when Home opens: the extra one is put away with a note, and a move told by both banks becomes one move.",
            ),
        ),
        Release(
            "2.4.0", LocalDate.of(2026, 10, 20), "One-offs, and accounts under your names",
            listOf(
                "Mark a payment as a one-off — buying a car, a holiday paid in full, a windfall — and it's left out of spending, money in, left over, the averages and the progress reports, so one big payment doesn't make the month look broken. Your balances still count it.",
                "Every payment has a One-off switch. Tap \"Left over a month\" and each of the biggest payments has a One-off button beside it; one-offs are listed apart there, with Count it to put one back. They're tagged One-off in Payments.",
                "Choosing an account is whose first, then which: the payment editor (and From and To on a move), regular payments, importing a statement and a savings goal's linked account all show a tab for each of you and Joint, then only that person's accounts. The one already chosen is never hidden.",
                "In Settings → bank alerts, two accounts with one name say whose each is: \"Lloyds Current Account · Rhys\".",
            ),
        ),
        Release(
            "2.3.0", LocalDate.of(2026, 10, 19), "Categories in groups, and left over put right",
            listOf(
                "Choosing a category opens a list of groups — Food, Transport, Shopping, Health, Money and the rest — and each opens up to what's inside, with a search across the lot. \"Just Food\" is there when nothing more specific fits. More → Categories opens and closes the same way.",
                "New categories where things didn't fit: Takeaways and Coffee & snacks under Food, Taxis, Parking and Breakdown cover under Transport, TV licence, Pet insurance, Vets, Pharmacy, Dentist & opticians, Hair & beauty, Electronics and Bank charges. Clothes and Household now sit under Shopping, Hobbies and Holidays under Entertainment, and card payments, payment apps and fees under Money. Payments the app filed itself move into the new ones — Undo on Home puts them back.",
                "\"Left over a month\" counted paying off a card from the bank as spending, on top of what was spent on the card. A bank payment that names one of your cards or loans is now a move between your own accounts, with a note saying why. Tap the tile to see how it's worked out month by month, and the biggest payments counted as spending — tap one to put it right.",
                "Cards and loans set up as an ordinary account — a Capital One card, car finance — are set up as what's owed, with a note.",
                "Money boxes fill in like a till: type 2, 4, 9, 9 and it reads 24.99, with the comma put in from a thousand. No hunting for the point.",
                "Subscriptions has Sort them out: one at a time, say you pay it, you've cancelled it, it isn't yours, or it's the same as another — two names for one subscription become one, and a payment in both is counted once. Sort the list by cost, name or next payment.",
                "Bills found in a statement that aren't bills can be turned down with \"None of these are bills\", and any left unticked aren't offered again.",
            ),
        ),
        Release(
            "2.2.1", LocalDate.of(2026, 10, 16), "Whose money, then which account",
            listOf(
                "Adding a receipt now asks whose money it was first — a tab for each of you, then Joint — and then offers only that person's accounts. Two accounts both called \"Lloyds Current Account\" can no longer be mixed up.",
                "Only accounts a payment comes out of are offered — current accounts and cards — with savings, ISAs and loans behind \"Show savings and loans too\". Choosing a person picks their account straight away.",
                "The same for a screenshot of a list of payments, and payments offered as a match say whose account they're in when two share a name.",
            ),
        ),
        Release(
            "2.2.0", LocalDate.of(2026, 10, 16), "Receipts from emails and websites",
            listOf(
                "Select a receipt's words in an email or on a website, tap Share and choose Add as a receipt: the shop, total and date are read exactly, then matched to the bank's payment or added as a new one.",
                "PDF receipts and invoices — an Amazon invoice, an emailed receipt, an order saved as a PDF — can be shared or opened with the app, or chosen on the receipt screen. One that reads like a receipt goes straight there; one that isn't a statement offers Keep it as a receipt.",
                "Online receipts are read properly: the total including VAT, \"Order Total (2 items)\", dates like \"October 14, 2026\", a greeting at the top, and who a PayPal payment went to. Dozens of online shops are known by name.",
                "A receipt matched to a payment the bank named vaguely, like \"PAYPAL *4029357733\", files the payment by the receipt's shop.",
            ),
        ),
        Release(
            "2.1.1", LocalDate.of(2026, 10, 16), "Lloyds statements from the app",
            listOf(
                "Statements downloaded from the Lloyds app are read properly: they print the headings again above every payment, and every payment is now read, with which way it went taken from its heading and checked against the balance.",
                "The summary at the top of one (\"Money In… Balance on…\") is no longer taken for payments. Where an earlier version did, those are put away by themselves, and the payment it read with jumbled words in its name is tidied — import the statement again and the wage and anything else it missed are added, without doubling the rest.",
                "A statement with no payments in it says so, instead of saying the layout can't be read.",
            ),
        ),
        Release(
            "2.1.0", LocalDate.of(2026, 10, 16), "How you're doing",
            listOf(
                "At the start of every month, and again halfway through, a pop-up says how it's going against the month before — for the two of you together and for each of you: doing better, much the same, or needs improving.",
                "Each report compares spending, what was put aside, money in, what was left over and what's owed on cards and loans, names the categories that rose or fell most, and says what would help. Halfway through, it says where the month is heading.",
                "Every report is kept under More → Progress reports.",
                "A + after the tabs on Home adds someone straight away. With one person set up, it says \"Add someone\".",
                "Payments has tabs along the top: Everyone, each person, and Joint.",
                "A new icon and opening animation in Vision 2's colours: a glowing bubble whose line climbs into a little bubble of its own.",
                "Charts and bars draw themselves in: lines from the left, bars growing to their length, and again whenever the figures change. The tabs spring between choices, and the bubble in the bar along the bottom pops up out of the tab you tap.",
            ),
        ),
        Release(
            "2.0.0", LocalDate.of(2026, 10, 15), "Vision 2",
            listOf(
                "A whole new look. Midnight ink and lavender in dark mode, porcelain and lavender in light, with bolder figures and rounder everything.",
                "Home's tiles are glowing gradient bubbles — ocean for what you have, sunset for what you owe, mint for what's saved, violet for what's left over — with bubbles drifting off their edges.",
                "The bar along the bottom floats, and the tab you're on is lifted into a glowing bubble. An account's balance sits in a bubble too.",
                "Charts redrawn: smooth lines that glow, and never pass a month's real figure; slim rounded bars with a gap between the parts of a stacked bar; a ring of rounded pills for where it went.",
                "Chart colours checked so they can be told apart by colour-blind eyes, in both light and dark.",
            ),
        ),
        Release(
            "1.59.0", LocalDate.of(2026, 10, 11), "Regular payments right on every card",
            listOf(
                "A regular payment from a credit card is a Card payment, never a Direct debit or Standing order. Ones already set up are put right by themselves.",
                "Subscriptions you set up yourself count as subscriptions on the Spending charts too.",
                "Set up by you and Home's coming-up bills show card payments in yellow and paying a card off in green, like everywhere else.",
                "A standing order to a person, like rent to a landlord, is listed under Bills & services. A fixed sum to someone every month counts; sending money now and then doesn't.",
                "Each subscription and bill says how it's paid: Direct debit, Standing order or Card payment.",
                "Junk lines an older version read from a Capital One statement (\"New transactions\", \"Dear Mr …\") are put away, and \"Payment – Thank You\" read as money out is turned into paying the card off. No need to undo and import again.",
            ),
        ),
        Release(
            "1.58.0", LocalDate.of(2026, 10, 11), "Subscriptions that end, and cards on the charts",
            listOf(
                "Subscriptions that have stopped or been cancelled are hidden, like Uber One. A line at the bottom shows them if you want.",
                "Tap a subscription to say when it started and how long it's for. The app works out when it ends and shows how many payments are left. \"I've cancelled it\" hides it straight away.",
                "Audible on the Zopa card shows as still being paid. A payment read a year ahead had made the card's statements look as if they ran to December.",
                "Card spending an older version read as money in, like Audible in May and June, is turned back into spending.",
                "Spending → Month by month splits money out into the bank (red), credit cards (yellow) and subscriptions (purple). Categories over time always has a line for subscriptions.",
                "Bills & subscriptions shows each subscription as its own colour in the monthly bars.",
                "A card's page has a Spent and paid off chart: spending in yellow, paying it off in green.",
            ),
        ),
        Release(
            "1.57.0", LocalDate.of(2026, 10, 11), "Credit in yellow, paid off in green",
            listOf(
                "Anything spent on a credit card is yellow, so it stands apart from spending from your current account, which stays red. That's on the card's page, in Money, on Home and on the payment itself.",
                "Paying a card off is green and marked \"Paid off\" — on the card, and on the account it was paid from.",
            ),
        ),
        Release(
            "1.56.0", LocalDate.of(2026, 10, 11), "Credit cards that work like credit cards",
            listOf(
                "On a credit card's page, paying it off shows in yellow, marked \"Paid off\". Spending on it stays red, because it adds to what you owe.",
                "The card's page shows what you owe — \"£130.89 owed\" and what's left to spend of your limit — and the month-end graph is what's owed, in yellow, instead of a balance falling below zero.",
                "\"Direct Debit Payment – Thank You\" on a card statement is money in, paying the card off. It used to be read as money out.",
                "A card statement's summary and small print — \"Payments received\", \"New transactions\", your name and address — are no longer read as payments. The any-layout reader now only steps in when the usual one reads nothing.",
                "A card payment that's on both your bank and card statements counts once, as money moved from your bank to the card: not spending, and not income.",
                "Paying a card off is filed under Transfers & payments, so it isn't counted as money in.",
            ),
        ),
        Release(
            "1.55.0", LocalDate.of(2026, 10, 10), "Statements in any layout",
            listOf(
                "A new statement reader for any layout: dates at the start, the end or the middle of a line, in any common form (27/01/2026, 27 Jan, Jan 27, 2026, 2026-01-27), amounts with £, minus, brackets, CR or DR, a date heading several payments, and payees or amounts on the line below. It takes over whenever the usual reader can't make sense of a PDF.",
                "Capital One's PDF statements are read. They only give the year in two figures (\"26 February 26\"), which stopped every row being dated.",
                "On a card statement, the balance going up is spending — the balance check now reads it that way, so card payments aren't flagged to check.",
                "Lines adding up a column (\"STATEMENT TOTALS\") are no longer taken for a payment, and the starting balance is the previous one, not the new one.",
            ),
        ),
        Release(
            "1.54.0", LocalDate.of(2026, 10, 10), "What's left over each month",
            listOf(
                "The tile beside Owed now shows what's left over in a month on average — what came in, less what went out, was put aside and paid off loans — over your last three full months.",
                "Until there's a full month to go on, it shows take-home a month instead.",
            ),
        ),
        Release(
            "1.53.0", LocalDate.of(2026, 10, 10), "Your pay and your money, worked out for you",
            listOf(
                "Your wage is found in your statements — the same employer paying in each month — and set up by itself. It's added on payday, and the statement puts in the exact figure.",
                "Take-home is worked out from what's really paid in. A yearly figure that was really one month's pay is put right.",
                "When your bank's alert says what your balance is, that's what your account shows — nothing to type in.",
                "Money in says when your wage is due, instead of £0.00 before payday.",
                "Left to spend is now Left until payday: what's in your account, less the bills that go out before payday.",
            ),
        ),
        Release(
            "1.52.0", LocalDate.of(2026, 10, 10), "What's new, and no more doubled bills",
            listOf(
                "After each update, this note shows the new version and what changed. Every version's notes are in Settings → What's new.",
                "A regular payment the bank renamed — \"VIRGIN MEDIA\", then \"VIRGIN MEDIA PYMTS\" — shows once, under the name it goes by now. A price rise doesn't split it either.",
                "Two payments to one company, like two insurance policies, stay two.",
                "A bill you've set up isn't suggested again under a slightly different name.",
                "When a bill's price changes, the statement replaces the copy the app added on its day, so the month doesn't count it twice.",
                "Live payments: Test it checks the app can read your alerts, and What it heard lately shows each banking alert and what was done with it.",
            ),
        ),
        Release(
            "1.51.0", LocalDate.of(2026, 10, 10), "Receipts broken down into groups",
            listOf(
                "Each item on a receipt goes into Groceries, Food, Drinks, Clothes, Household, Personal, Health, Children, Pets or Fuel.",
                "The breakdown shows a bar of what went on each group, then each group with its items. Tap ⇄ to move an item; it's remembered next time.",
                "A new Drinks category, and Food is orange so it stands apart from Groceries.",
            ),
        ),
        Release(
            "1.50.0", LocalDate.of(2026, 10, 10), "Receipts read better",
            listOf(
                "Shops are found by name — B&M, Home Bargains, Tesco, Aldi and many more — never the slogan under the logo.",
                "The total is found even when a creased receipt puts it a line away from \"Visa\", then from the subtotal, then from what the items add up to.",
                "Pet food, kitten milk, Oreos, Ribena, brushes and carrier bags are sorted into the right groups.",
            ),
        ),
        Release(
            "1.49.0", LocalDate.of(2026, 10, 3), "Make any payment regular",
            listOf(
                "Open a payment and tap Set up on Happens regularly? to make it a direct debit, standing order or savings move, on its day.",
                "It's added by itself each time, no statement needed — and never twice: the statement or a bank alert is matched to it.",
                "Payment lists show the type: Direct debit, Standing order, To savings.",
            ),
        ),
        Release(
            "1.48.0", LocalDate.of(2026, 10, 3), "Needs a look pops up",
            listOf(
                "Things that need a look pop up when you open the app. Hide them for a week if you like.",
                "Payments added from a bank alert are marked Live until the statement replaces them.",
                "Subscriptions (Netflix, Audible, Claude) are kept apart from bills and services (insurance, phone, TV).",
                "When payments are re-sorted, a note says how many, with Undo.",
            ),
        ),
        Release(
            "1.47.0", LocalDate.of(2026, 10, 3), "A simpler layout",
            listOf(
                "Five tabs: Home, Spending, Payments, Accounts and More.",
                "One + button for everything you add: a payment, a receipt, a statement or a move.",
                "Needs a look, Bills & subscriptions, and a page for each payment with its receipt.",
            ),
        ),
        Release(
            "1.46.0", LocalDate.of(2026, 10, 3), "Split a payment across categories",
            listOf("A shop can count as food, clothes and household at once, filled in from its receipt."),
        ),
        Release(
            "1.45.0", LocalDate.of(2026, 10, 3), "Screenshots of payment lists",
            listOf("A screenshot of Google Wallet's or a banking app's list is read row by row, each row its own payment."),
        ),
        Release(
            "1.44.0", LocalDate.of(2026, 10, 3), "Receipts",
            listOf("Scan a receipt or a screenshot to add a payment, and keep photos with any payment."),
        ),
        Release(
            "1.43.0", LocalDate.of(2026, 10, 3), "Google Wallet backs up your bank's alerts",
            listOf("A tap to pay is added even if the bank's alert is slow, and only once if both arrive."),
        ),
        Release(
            "1.42.0", LocalDate.of(2026, 10, 3), "Live payments",
            listOf(
                "Payments added the moment your banking app's alert says money moved — switch on in Settings → Live payments.",
                "Overpayments come off what you owe; PayPal and Klarna confirmations are read too; a reminder when a statement is ready.",
            ),
        ),
        Release(
            "1.41.0", LocalDate.of(2026, 10, 2), "Change month from the bottom",
            listOf("The month bar sits at the bottom with arrows either side, and you can swipe to change month."),
        ),
        Release(
            "1.40.0", LocalDate.of(2026, 10, 2), "Easier loans and mortgages",
            listOf("Set a loan or mortgage up with its rate, time left and monthly payment, and see when it'll be paid off."),
        ),
    )

    /**
     * What's new since [seen] up to [current], newest first. Without a
     * version seen — the first update since this was added — just [current].
     */
    fun since(seen: String?, current: String): List<Release> {
        if (seen == null) return ALL.filter { it.version == current }
        return ALL.filter { compare(it.version, current) <= 0 && compare(it.version, seen) > 0 }
    }

    /**
     * The version a build's name is, as these notes name it: "1.52.0" from
     * "1.52.0 (build 123)" off the build server, or "1.52.0-debug".
     */
    fun versionOf(buildName: String): String =
        Regex("""^\d+(\.\d+)*""").find(buildName.trim())?.value ?: buildName.trim()

    /** "1.52.0" against "1.9.3", part by part as numbers. */
    fun compare(one: String, other: String): Int {
        val a = one.split('.').map { it.toIntOrNull() ?: 0 }
        val b = other.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }
}
