# User guide

Written for everyday use, not for a developer. Nothing here needs any technical
knowledge.

---

## Tips, New marks and reminders

Each page has a short tip about what you can do there, shown one at a time.
**Got it** puts it away and brings the next; **Turn tips off** stops them.

Anything new in an update is marked **New**, with a note saying where it is —
on Home, a payment, Bills & subscriptions and so on. A New mark stays until
you've seen its note. New marks are on even when tips are off, and anything
added in a later update is always pointed out once.

**Settings → Tips & reminders** has every tip and pop-up in one place:

* **Tips on each page**, and **Point out what's new**.
* **Show every tip again**, including ones already seen.
* The pop-ups when the app opens: **How you're doing** (the reports are still
  kept in More → Progress reports), **Needs a look** (still listed on Home),
  and the **back up reminder**.
* **Statement ready** reminders from your bank's alerts, and a link to the
  bill, overdue and low-balance reminders under Notifications.

Pop-ups only open once each time the app starts, and never on top of each
other.

## Budget

The **Budget** tab — the fourth along the bottom — is the household budget:
what each thing should cost a month, and how well you keep to it. (Accounts,
which used to be that tab, are under **More → Accounts**.)

**The sheet.** It's laid out like your spreadsheet: a row for each line, a
column for each of you, and one for the total. Each figure is what was spent,
with the budget under it ("£58 of £60"), green when it's fine, amber for an
aim gone well over or money still to put aside, red when a limit is broken.
Each has a mark too, so the colour isn't the only way to tell: ✓ reached,
≈ a little over an aim (still counts), △ over an aim, ▲ over a limit, ▼ short
of what to put aside. A line changed for the month says **Set for** that
month. The **Spent** row adds the spending up, and the **Score** row says how
well each of you kept to it.

Tap a line's name to change it. Tap a figure to see the payments behind it —
someone's own, or everyone's for the line — with **Change Sam's part** (their
usual part, every month; the total follows) or **Change** the line. The page
updates as payments come in.

**Whose is whose.** Set up from your spreadsheet, each person's column goes to
them by name — Rhys's figures to Rhys — and each of you is measured against
your own part by what your own accounts spent. Spending from a joint account
is shared between you; **Give joint money its own column** in the menu shows
it apart instead. A line set up without a split is shared evenly.

**The graph.** Each month's budget beside what was spent, the months that went
over in red, and a line naming them. Tap a month to look at it.

**Setting it up from your spreadsheet.** Tap **Choose my spreadsheet** and
pick the household spreadsheet you started with. Its outgoings block becomes
the budget: each row is a line, with everyone's figures added together (never
the "both" column, which already is that). Each line is matched to where its
money goes — "fuel" to Fuel, "food shop" to Groceries, "car" to the car loan
if you have one — and you see them all before anything is saved: untick what
you don't want, change an amount, or choose a different category. **Start
from what we spend** does the same from your last few months instead.

**Three kinds of line.**

* **Limits** — bills and the like. Keep under them; over is over.
* **Aims** — fuel, the food shop: something to aim for that changes month to
  month, where going over isn't a big problem. Up to a fifth over still
  counts as hit; more than that only costs half marks. An aim can **follow
  what we usually spend**: its amount each month is the average of the last
  three.
* **Putting aside** — a saver or a loan. Met when the money goes in.

**The score.** Each month shows a percentage — every line kept to scores in
full, an aim up to a fifth over still counts, further over scores half — with
Excellent, Good, Getting there or Needs work, how many lines were kept to,
and what was spent against the budget in total. Over in total but within what
the aims allow says so; a month only counts as **went over** when it's over by
more than that. You also see how many months in a row you've stayed within
it. Tap a month on the graph to look back. The month you're in says **so
far**, and a month with no payments imported yet says **Nothing in for this
month** rather than scoring it. A line with nothing chosen to count isn't
scored until it has.

**Changing things.** Tap a line to change its usual amount, its kind or what
counts towards it. A new usual amount counts from this month on: months
already scored keep the budget they had, so their scores don't change. Or
change it **just for** the month you're looking at — a long trip, Christmas —
after which the usual amount comes back; £0 leaves it out of that month's
score. Deleting a line asks first. When checking lines from the spreadsheet,
any line that doesn't count anything yet is marked, and leaving without
saving asks first. When a line keeps not fitting — a
bill that's gone up, an aim you always beat — the page suggests a better
amount: **Raise it**, **Lower it**, or **Leave it**.

Ask Claude can see the budget too, so you can ask "how are we doing against
the budget?"

## Ask Claude

**More → Ask Claude** is a conversation with Claude about your money. Ask
anything — "where did our money go last month?", "what subscriptions do we
pay for?", "how could we save £200 a month?", "is our food shopping going
up?" — and Claude looks through your accounts and balances, payments,
spending by category, month-by-month totals and regular bills in the app to
answer, with the figures to back it up. Ask a follow-up and it carries on
from there; the refresh button starts a new conversation.

**Setting it up.** It needs your own key for the Claude API, which is
separate from a Claude Pro or Max plan:

1. Sign up at platform.claude.com.
2. Add some credit under Billing — $5 goes a long way.
3. Create an API key and paste it into Ask Claude.

You pay Anthropic only for what you ask, usually a few pence a question, and
each answer shows roughly what it cost. In Ask Claude's settings (the cog)
you can choose **Claude Opus 5.5** (the best answers), **Sonnet 5.5** (about
half the cost) or **Haiku 5.5** (a fraction of the cost), and remove the key.

**What Claude sees.** Your first names, the accounts and whose they are,
balances, payees, amounts, dates and categories, your budget and regular
bills, and whatever you type — looked up only when you ask, and sent to
Anthropic to answer. Never account, sort code or card numbers (sort codes,
IBANs and card numbers however they're written): they're masked before
anything leaves the phone — in your questions as well as in what the app
looks up. Copying the money summary marks it as private, so the phone's
clipboard preview doesn't show it. Claude can only look; it can't move money or change a
thing. Anthropic doesn't train its models on API conversations. Your key is
kept encrypted on the phone, never backed up and never exported.

**Without a key**, Ask Claude's settings can still share a summary of the
month — money in, spent, left over, saved, spending by category, the biggest
payments — with the Claude app, or copy it. You see it in full first.

Claude's own personal finance feature, which links straight to your bank, is
only in the US for now; Ask Claude works anywhere, using the payments already
in the app.

## Your data and privacy

**Settings → Clear all data** removes everything the app holds about you —
payments, accounts, people, the budget, the cash pot, receipts, the
statements kept, the alerts
log, card endings, reports, exported files waiting to be shared, the copy
kept to undo a restore and the Ask Claude conversation — keeping only how the
app looks and locks. Backup files you've saved elsewhere aren't touched, and
the Ask Claude key stays until you remove it. Notifications never show amounts on the lock screen;
security codes in bank alerts are never kept.

## After an update

The first time you open the app after an update, a note says which version
you now have and what's new in it, covering every update since the one you
last used (the last three in full). Tap **Got it** and it won't show again
for that version. Every version's notes are in **Settings → What's new**,
with the one on your phone marked. **Settings → About** shows the version
number, version code and build date.

## Finding your way around

### The look: Vision 2

Version 2.0 is **Vision 2**: midnight ink and lavender in dark mode, porcelain
and lavender in light. Home's four tiles are gradient bubbles — **ocean** for
what you have, **sunset** for what you owe, **mint** for what's saved and
**violet** for what's left over. The bar along the bottom floats, with the tab
you're on lifted into a glowing bubble. Charts draw smooth lines that never pass
a month's real figure, slim rounded bars, and a ring of rounded pills for where
the money went; their colours are chosen so they can be told apart by
colour-blind eyes in both themes.

Since 2.1 the icon and the opening animation match: a glowing violet-to-pink
bubble whose line climbs into a little bubble of its own. Charts and bars draw
themselves in — lines from the left, bars growing to their length — and again
whenever the figures change. The tabs spring between choices, and the bubble in
the bar along the bottom pops up out of the tab you tap. With the phone's
animations switched off, everything simply appears.

Along the bottom of the screen are five tabs:

| Tab | What it is for |
|---|---|
| **Home** | This month at a glance: what you have, what came in and went out, what needs a look, who you sent money to, what is coming up |
| **Spending** | Where the money went — by category (split payments counted part by part), month by month, who it went to — with shortcuts to **Bills & subscriptions**, **Money with people** and **Ideas to save** |
| **Payments** | Every payment, searchable and filterable. Tabs along the top show **Everyone**, one person, or **Joint** (what's held jointly) |
| **Budget** | The household budget as a sheet — a column for each of you — with each month's score and a graph of the months that went over. See **Budget** below |
| **More** | **Accounts** (where the money is kept: current accounts, savings, cards, loans and the mortgage), People, Bills & subscriptions, Needs a look, Progress reports, Reports & exports, Settings |

**The + button** on Home, Spending and Payments opens one **Add** sheet with
every way to add money: **A payment**, **Scan a receipt or screenshot**,
**Import a statement**, and **Move money** (between your own accounts, or to or
from a person).

**Needs a look** gathers everything that wants your attention — payments to
sort or check, payments from bank alerts still waiting for a statement, a
missing statement month, a regular payment that seems to have stopped, the
backup reminder — each with one tap to deal with it. It pops up when the app
opens; **Not now** closes it until next time, **Hide for a week** keeps it away
for seven days. Home keeps a slim **N things need a look** line; tap it (or
**More → Needs a look**) for the full list and the tidying-up tools. The
pop-up can be turned off in **Settings → Tips & reminders**.

A **missing statement** is only looked for on current accounts and cards,
which get a statement every month — savings, ISAs and loans usually get one a
year. A statement with no payments in it adds nothing, so its month can look
missing: tap **It was empty** and it won't be asked about again.

**Live** on a payment means it was added from a bank or Google Wallet alert,
the moment it happened. When that month's statement is imported, the bank's
line replaces it and the mark goes.

**Re-sorting.** When an update teaches the app more shops, it re-files the
payments it sorted itself (never ones you chose) and says so briefly — "Re-sorted
12 payments into better categories" — with **Undo** to put them all back.

**Get set up** on Home is a short checklist — people, accounts, a statement,
live payments, a backup — ticked off as you do each. It goes once they are all
done, or when you hide it.

**Tapping a payment** opens its own page: the amount, date, category, account,
where it came from, its receipts and photos, and any split. **Edit** and
**Split across categories** are on that page.

The month sits in a bar at the bottom of month-by-month pages — swipe left or
right anywhere to change it.

---

## Setting up, in the right order

Doing this in order takes about ten minutes and means everything afterwards
works by itself.

### 1. Start with a person

Everything is built around a person. A new install opens on a welcome page
with one round button; it sets up the first person in four short steps:

1. **Who is this?** A name and a colour.
2. **Their pay** — yearly pay before tax and take-home after tax (optional).
3. **Their accounts** — current accounts, savings, cards. Each goes under
   their name as it is added.
4. **Loans to pay** — pick **Loan**, **Mortgage** or **Car finance**, then
   fill in how much is left, the **interest rate** (% a year, from the
   agreement or statement), the **time left** in years and months, and what
   you **pay each month**. Don't know the monthly figure? Fill in the time
   left and tap **Use £X a month** — it is worked out for you. As you type, a
   summary shows when it will be clear, how many payments that is and how
   much of it is interest. Pick which account it comes from. With a
   payment set, each month's payment comes off what is owed by itself, and
   **when a loan is paid off it disappears** — put away with its history, and
   its payment stopped. Credit cards stay, since £0 is normal for a card.

Add everyone else the same way: **More → People → +**.

**Each person has their own page** (tap them on People, or their picture on
Home): their pay, their **pay history**, their accounts and their loans.

**Pay rises**: on a person's page, **Add a pay rise**. Say why (Yearly review,
Pay rise, Promotion, New job), how it was given — **a percentage**, **an amount
a year**, or **the new yearly pay** — and when it starts. Take-home is optional;
left blank it is estimated from what they take home now, and marked as an
estimate. A rise dated in the future is kept and applied on its day. The
history shows each change as before → after with the percentage.

### 2. Add the accounts

**Accounts → +**

Add every place your money sits: current accounts, savings, cash, the coin jar,
credit cards, loans, the mortgage.

For each one:

- **Starting balance** — what is in it right now. Everything else is worked out
  from this plus the transactions you record, so if this is right, your balances
  stay right.
- **Balance as at** — today, unless you are entering historic transactions.
- **Warn me below** — the app will tell you when the balance drops under this.
- **Count towards net worth** — leave on unless it is something you do not
  consider yours.

Credit cards, loans and mortgages are money you owe. Enter their balance as a
**negative** number, and the app will show it as a debt and subtract it from
your net worth.

### 3. Add the regular bills and salary

**More → Bills & subscriptions → Set up by you → +**

This is the step that removes most of the work. Set up each thing that repeats:

- Salary and any other regular income
- The mortgage or rent, council tax, energy, water, broadband, mobile
- Insurance, car finance, road tax, subscriptions
- The amount you put into savings each month

For each one, choose how often it repeats, when it is next due, which account it
comes from and who is responsible.

Two options are worth understanding:

- **"The amount changes each time"** — turn this on for energy, fuel and food.
  The app still posts the payment on time, but marks it "Check" so you can
  correct the figure when the real bill arrives.
- **"When it falls due"** — *Post automatically* is the default and is what you
  want for a fixed direct debit. *Ask me to confirm* posts it but leaves it
  flagged. *Remind me only* raises a notification without recording anything.

From then on, the app records these for you. You do not have to open it on the
1st of the month; the next time you do, everything you missed is already there.

### 4. Add your savings goals

**Savings → +**

Give each goal a name, a target, how much you are putting by each month, and
when you would like it by.

A goal can either be **linked to an account** — in which case that account's
balance is the goal's balance — or **tracked by hand**, where you add to it
yourself. Use a linked account when the money really does sit somewhere
separate, and a hand-tracked goal when you are saving inside a general account.

Each goal tells you not just how far along it is, but whether what you are
putting by will actually get you there in time.

---

## Day to day

### Recording something

Tap **+** (on Home, Spending or Payments) and choose **A payment**, or **Move money** for a transfer.

- **Expense** — money leaving.
- **Income** — money arriving.
- **Transfer** — money moving between two of your own accounts. This is not
  spending, and the app does not count it as such. Use it for money you put into
  savings, and for paying a credit card off.

Only the description, amount, date and account are needed. Everything else is
optional.

**Whose money, then which account.** Wherever an account is chosen — a
payment, a move (From and To), a regular payment, a statement being imported,
a savings goal — there's a tab for each of you and Joint, and under it only
that person's accounts. A payment shows the accounts money comes out of
(current accounts and cards), with **Show savings and loans too** for the
rest; a move, a statement or a goal shows them all. Tapping a person picks
their main account straight away.

**One-off.** Something bought once — the car, a holiday paid in full — or
money that came in once, like an inheritance: turn on **One-off** and it's left
out of spending, money in, left over, the averages and the progress reports, so
it doesn't make the month look broken. It still counts in your balances, and is
tagged **One-off** in Payments. Turn it off to count it again.

**Typing an amount** works like a till: the digits fill in from the pence, and
the comma and the point go in by themselves. Type 2, 4, 9, 9 and it reads
24.99; 1, 2, 3, 4, 5, 6 reads 1,234.56. The last key typed is the first taken
off. Every money box in the app works this way. An account that's overdrawn
can be below nothing, so its balance has a **±** button: type the amount, then
tap ± to make it a minus. For a card, loan or mortgage you just type **how
much you owe** — £250 owed is 250 — and the app keeps it as owed. Anywhere
else a minus is ignored, as a payment's way is set by Expense or Income.

**Choosing a category** opens the groups — Food, Transport, Shopping, Health,
Money and the rest — each saying what's inside. Tap one to open it up and pick
from inside it, or **Just Food** when nothing more specific fits. The search at
the top finds a category in any group ("park" finds Transport › Parking). The
box then reads "Food › Takeaways".

| Group | What's inside |
|---|---|
| Food | Groceries, Drinks, Eating out, Takeaways, Coffee & snacks |
| Transport | Fuel, Car finance, Road tax, MOT & servicing, Public transport, Taxis, Parking, Breakdown cover |
| Housing | Mortgage, Rent, Council tax, Repairs, Home (furniture, the garden) |
| Utilities | Energy, Electric, Gas, Water, Broadband, Mobile, TV licence |
| Insurance | Car, Home, Life and Pet insurance |
| Entertainment | Days out, Subscriptions, Hobbies, Holidays |
| Shopping | Clothes, Household, Electronics, Gifts |
| Health | Pharmacy, Dentist & opticians, Fitness, Hair & beauty |
| Pets | Vets |
| Personal | Education, Charity |
| Money | Credit & loans, Bank charges, Payment apps, Card spending, People & services |

**More → Categories** shows the same groups closed, with how many are inside
each; the arrow opens one. Categories from before 2.3.0 were moved into their
groups once — move one back out and it stays where you put it.

### Confirming a variable bill

When a bill whose amount varies falls due, it appears with a **Check** tag. Tap
it, correct the amount, and save. Until you do, your figures are based on last
month's amount, which is why the tag is there.

### Finding something

The search box at the top of **Payments** looks at names, notes, tags, categories,
accounts and people — so "hannah fuel" or "birthday" will find it, whichever
field you typed it in. Type just an amount — 12.50 or £1,250 — and it finds
every payment of exactly that, too.

For anything more specific, tap the filter icon: date range, amount range, type,
category, person, account, and whether to include archived entries. The number
on the filter icon tells you how many filters are active.

### Correcting a mistake

Everything can be edited. Tap any entry to open it.

**Money with people is a transfer, not spending.** Money you send to someone and
money they send you — "Faster payment to Hannah Payne", "Bank credit H Payne",
a standing order to a person — goes under **Transfers & payments**, a transfer
category. It still moves your balance the right way, but it isn't counted in
spending or income, the Spending tab or the category charts. **Money with
people** is where it's added up, person by person.

In the editor it shows on the **Transfer** tab as **With a person**, with **I
sent** or **They sent me**; **Between my accounts** is the usual move from one
of your own accounts to another. PayPal, Revolut and card readers are mostly
shopping, so they're **Payment apps** — spending — unless the payment is plainly
to a person. Older "Bank credit" payments saved as money out are turned round
the first time you open this version, even ones you've edited.

**Your category goes for the whole payee.** Change the category of one
payment and every other payment to the same payee moves with it — the edit
screen says how many before you save ("the other 14 move too"). The bank's
branch and reference numbers don't matter: "TESCO PFS 3012" and "TESCO PFS
4471" are the same payee. New statements file that payee the same way, and
your choice always beats the app's own list of shops — the app never moves
it back. Payments with no payee name at all
("Contactless payment" on its own) are left alone, as they could be anything.

The three-dot menu on any row offers:

- **Make a copy for today** — a new payment like this one, dated today. Handy
  for an irregular payment you make often.
- **Put away (not counted)** — hides it from lists and leaves it out of the
  totals, without deleting it. **Bring back** undoes it.
- **Delete** — removes it. The message that follows has **Undo** for a few
  seconds, which puts it back exactly as it was, breakdown and receipt too.

Changing a payment's category asks whether it's **just this one** or every
payment from that payee.

**Clearing out a statement that went in wrong:** filter the Money list down to it
(the account and the dates), then **⋮ → Delete these N**. It is only offered
while a filter or search is narrowing the list, so it can never mean everything.

Archived goals and regular payments are not lost: **Show archived** at the
bottom of Savings goals and of Bills & subscriptions → Set up by you lists them, with **Restore**.

---

## Making sense of the numbers

### "Safe to spend until payday"

For the month you're in, Home works out what you can spend before you're next
paid — shown at the very top, under your name, and again with its working as
**Safe to spend until 28 Dec**:

> what's in your current accounts now, less the bills, savings standing orders
> and loan payments that go out of them before payday

It counts from what is really in your account, not from what came in this
month, so it doesn't sink below nothing in the days before your wage lands.
Bills after payday are left for that pay to cover. Payday comes from your
wage — not from smaller regular money in like Child Benefit. If no wage is set
up, it runs to the end of the month instead (**Safe to spend this month**). It
only takes off regular bills you've set up; when there are none it says so.

Pay due on a Saturday, Sunday or bank holiday arrives on the working day
before, as banks pay it, so a wage due Sunday the 28th makes payday Friday the
26th. England and Wales bank holidays are worked out for any year — Easter,
the May and August Mondays, Christmas, Boxing Day and New Year, moved to the
Monday when they fall at a weekend.

**Money in** says when your wage is due ("Wage due 28 Oct") rather than
showing £0.00 before payday. Once it has arrived it shows what came in, and
any more still due.

Earlier months show **Left over**: what came in, less what went out, was put
aside and paid off loans.

**Usually left each month** — the tile beside Owed — is that same
figure averaged over the last three full months that had pay in them, so
months before your statements began don't drag it down. Until there's a full
month to go on, the tile shows your take-home a month instead.

**Tap the tile to see how it's worked out**: each month's money in, spending,
what was put aside and what paid off loans, and what was left. Under that are
the biggest payments counted as spending. If one isn't spending — a move to
your own saver, paying off a card — tap it and change it to a transfer, and
the figure comes right. If it's something bought once, like a car, tap
**One-off** beside it: it moves down to **Left out as one-offs**, and the
figure is worked out without it. **Count it** puts it back. A regular bill —
paid by direct debit or standing order, or paid in more than one month — says
**Regular** instead, since a bill is never a one-off.

A bank payment that names one of your cards or loans ("CAPITAL ONE", "CAR
FINANCE") is a move to it, not spending: the card's own spending is already
counted once. Before 2.3.0 those could be counted twice — once leaving the
bank and once on the card — which pulled the figure far below zero. Opening
2.3.0 turns them into moves, each with a note saying why.

### Balances

An account's balance is always its starting balance plus every transaction on
it. It is never stored as a number that can drift out of step with the entries
that are meant to explain it. If a balance looks wrong, a transaction is wrong,
and the entries are all there to check.

### Choosing what is on the home screen

**Settings → What Home shows** turns each card on or off and changes the order.
Cards that repeat what the top of Home already shows — Left to spend, Savings,
Spending by category, Income against spending, Accounts this month — start
switched off; switch any back on here.

Home also has a **+** button for adding a payment, a **People** card only when
there's money with people that month, **Needs a look** offers the payments to file
only while there are some, and the cash pot only on tabs that count it (the
Shared tab, or everybody).
Each card is listed under the name it has on Home ("Coming up", "This month's
payments", "Spending by category"…). The tiles and the month's figures at the
top are always shown.

If a card you expected is missing, that is where to switch it on.

### Looking back at an earlier month

The month sits in a bar pinned to the bottom of the screen, just above the
tabs, with an arrow on each side — so it's under your thumb wherever you've
scrolled to. Tap the left arrow, or **swipe right anywhere on the page**, to
step back through history; swipe left to come forward again. (A swipe across a
graph or a sideways-scrolling row of chips still belongs to that graph or row.)
The same bar and swipe work on **Spending**, **Money with people** and
**Advice**. The tiles then show
each balance **as it stood at the end of that month** ("Balances at the end of
August 2026"), so they match that month's money in and out. **Today** jumps back.

Tile figures are exact to the penny.

### Available and Saved

Home splits your money three ways: **Available** is what there is to spend,
**Saved** is what is set aside, and **Owed** is cards, loans and mortgages.

Which one an account lands in is one setting on the account, **Counts as**:
**To spend**, **Set aside** or **Owed**. Nothing else decides it. It is shown
as three buttons under every account on the Accounts screen, so moving a saver
into Saved is one tap, and on the account form under **Where this money
counts**.

When an account is made, the setting is suggested from its type and name — a
savings account, ISA, "saver" or "Start to Save" is set aside; a card or loan
is owed; everything else is to spend. After that it is yours: change the type
or the name and the setting stays as you left it.

**Saved** is only balances: every set-aside account, plus the cash pot when
you are looking at the whole household. Every account is in exactly one of
the three, and nothing is counted twice.

**Money moved into savings is not spending, and money back out is not income.**
The month's Money in and Money out leave savings movements out entirely. They
appear on the **Savings** card instead, and are taken off **Left to spend** —
£200 in a saver has not been spent, but it is not there to spend either.

### Home and the person tabs

Home opens on **your** tab: "Hello Rhys", your picture top right (tap it for
your page), and four tiles — **Available**, **Saved**, **Owed on loans and
cards**, and **Take-home a month** (from yearly pay, or money in this month if
none is set). Under them is the month as a short list — money in, money out,
put aside, left to spend — then your loans with how far each is paid off, and
then the cards you have chosen.

With two or more people there is a **tab for each person** and a **Shared**
tab. Shared adds together **only the people you choose** — tap the pencil
beside it — plus anything held jointly. Everybody keeps their own tab whoever
Shared covers. The cash pot counts on Shared, never on one person's tab.

**Adding someone.** The **+** after the tabs starts adding a person — their
name, then their accounts. With only one person set up, Home shows an **Add
someone** button in its place.

The ≡ button opens Settings; the sliders button chooses which cards appear.
The colours are the app's own; to use your wallpaper's instead, turn on dynamic
colour in **Settings → Appearance**.

### Setting up in one go

Adding an account is the whole of setting up. On the add-account form:

* **Whose it is** comes first. With nobody set up yet it asks for your name
  and makes you as a person. With one person it simply says "Belongs to …" —
  there is nobody else it could be. With two or more you pick, or tap
  **Someone new**.
* **Type of account** fills in a name ("Current account") until you type your
  own. The name is what the bank calls it — "Nationwide current", "Start to
  Save" — never the person's name; the app says so if you try.
* **Where this money counts** — To spend, Set aside or Owed — follows the type
  and the name until you choose.
* **Also add a savings account** makes a second account called Savings under
  the same name at the same time, set aside.

So a current account, a savings account and the person who owns them are one
form and one Save.

### Getting savings counted

If a saver is showing under Available, go to **Accounts** and tap **Set aside**
under it. That is all. Everything already on it — the money that arrived from
your current account — is filed as savings at the same time, other than
interest, so it stops being counted as income.

Any account whose name says savings while it is counted as money to spend also
gets a red line under it with a **Count it as set aside** button.

**The one it cannot read from the name**: a second current account holding a
little money in case you lose access to your main one. Tap **Set aside** under
it the same way.

### Whose account is it

Everything the app does per person — the Hannah / Rhys / Joint tabs on Home,
the totals under each name on Accounts — works off who owns the account. An
account under nobody's name holds its money perfectly well but appears in
**nobody's** tab, so picking a person shows an empty screen while the money
sits in a group called "Not assigned" on the Accounts screen.

If that has happened, open **Accounts**. Anything unassigned is at the bottom,
with the names listed beside it: tap one and the account moves under it, along
with all its history. Do not add a new account instead — that makes a second
copy and the same money is counted twice.

The idea is one name per person and as many accounts under it as they have:
bank 1, bank 2, saver 1, saver 2. You never pick between them — every tab and
every total adds up whatever is under the name.

### The month's transactions on Home

The card at the foot of Home holds every transaction in the month you are
looking at, newest first. It shows eight and then a **Show all** button;
**Show less** closes it again. After importing a statement that is two hundred
rows, which is why it closes.

Home opens on the current month. If you have imported older statements that
month may be empty, and the card says which month your latest entries are in
with a button to jump straight there.

### Savings and cash

**Savings** are money moved to where it is being kept, rather than spent. They
are recognised on import from the wording on the statement, **in both
directions**: "Transfer to START TO SAVE" is money into savings and "Transfer
from START TO SAVE" is money back out of it.

The **Savings** card on Home has two halves:

* **Where it is kept** — every set-aside account with its balance and how much
  it changed this month, plus the cash pot for the whole household. These add
  up to exactly the Saved tile.
* **This month** — what left your spending accounts for savings, what came
  back, and what that nets to. This is read from the spending side only, so a
  saver at another bank still counts, and a saver whose statement you have also
  imported is not counted twice.

**Cash is spending.** £50 out of a machine is £50 gone from the account, and
that is how it counts everywhere. The Cash category exists so the month can say
how much of its spending left as notes.

You can also set either by hand on any entry: open it and pick **Savings** or
**Cash** as the category.

### Whose statement is it

Every statement carries the account holder at the top — "MR R M W EVANS" — and
the importer reads it. When the name matches somebody in the app and only
one person fits, it says so on the import card and starts the account picker on
that person's account. It never decides alone: a joint account carries both
names and post gets forwarded, so two matches means it asks rather than guesses.

Matching is on the **surname plus a first initial**, because statements almost
never print a full first name.

**The account number settles it.** A joint statement is addressed to one of
you too, so the name alone can't tell the joint account from your own. Each
statement's sort code and account number — or a card statement's last four
digits — is remembered against the account it went to, and the next statement
from that account goes there by itself. If one came from an account number
that went somewhere else before, the import card says so, with **Put it
there**. The bank named at the top ("Nationwide", "Lloyds") narrows the choice
too, and with more than one account to choose from the app asks rather than
picking the first. A statement filed in the wrong place before can be taken
back out from the account's page and brought in again.

### Importing from a person's page

Each person's page has **Import a statement**. The name printed on the
statement is checked against that person:

* **It matches** — "✓ The name on the statement matches Rhys", and only
  Rhys's accounts are offered.
* **It's somebody else's** — "This statement is addressed to Hannah, not
  Rhys", with **Add it to Hannah's accounts** or **It's Rhys's — keep it
  here**. Nothing can be read in until you choose.
* **It's somebody the app doesn't know** — **Start a new person for them**
  (made from the name on the statement, which you can edit later), or pick the
  person it belongs to. Picking someone **teaches the app that name**: their
  next statement addressed "MRS H JONES" is recognised as theirs without
  asking. A person's page lists the names they are recognised by.
* **No name could be read** — it says whose accounts it's going to, with
  **Someone else's?** to change it.

If the person has no account of the statement's kind, it offers to add one
for them there and then.

### Double check everything

On a person's page, under Statements, **Double check everything** goes over
all that's been uploaded for them, on every account that's theirs. The top
says how much it went over, and what's proved right.

**The proof.** Where two statements print a balance, one's closing balance
plus every payment after it should come to the next one's. When it does,
that stretch gets a ✓: nothing in it is missing or in twice. It needs two
statements with balances on the account, the older one imported first.

**Line by line.** Every statement you import is kept whole: its file, and
every line on it. Each line is matched with one payment, and each payment
with one line, so two coffees on the statement need two in the app. Tap a
statement on its account's page to see its lines, each ticked off or marked
*not in the app*, and to open the file.

Statements imported before 2.18 weren't kept. Import each of them again,
once: the button says **Keep it**, nothing goes in twice, and its lines are
checked from then on. The files stay on this phone, in the app's own storage;
**Open the file** hands that one to the app you view it in. They aren't in a
backup, Two phones doesn't send them, and a restore that replaces an account
removes its statements, which undoing the restore can't bring back: import
them again.

**By itself.** The check runs in the background too, after a statement or a
bank alert comes in, when the app opens and once a day. **Needs a look** says
how many things don't match, and takes you here.

What it points out:

* **On a statement, not in the app** — the bank says it happened and it isn't
  counted. **Add it**, put it back if it was put away, or **Leave it out**.
* **Doesn't add up** — how much is out, and between which dates. If one
  payment going the other way explains it, that payment is named.
* **Statements missing** — months with none in. **Import** one, or say it was
  empty.
* **On two accounts** — much of one account's statement is on another too, so
  it probably went into both. Open the wrong one and undo that import.
* **In twice** — one payment held two times, such as one you typed in and the
  same one off the statement. **Put the extra away** keeps the statement's.
* **Maybe in twice** — alike, but they could be two real payments. Look, then
  put one away or say **Both are real**.
* **Not on the statement** — counted here, but the bank's statement for that
  day doesn't show it: an alert for a payment that never went through, or one
  typed in on the wrong account. The last few days of a statement are left
  out, as card payments take a while to reach it.
* **Regular payments missing** — usually there, and not on a day a statement
  covers.
* **Deleted since** — payments a statement brought in that aren't here now.

Nothing changes until you choose. Putting a payment away stops it counting
but doesn't delete it; its category, receipt and breakdown go to the copy
that's kept, and **Undo** puts everything back. Whatever you say is right
isn't pointed out again.

### Bills the app added, and what the bank says

A regular payment is added on the day it's set up for. If the bank takes it
on another day, the bank's own payment replaces it, so it counts once: the
same amount to the penny in the same month, or the same loan, card or saver.
For a card, whose payment is different every month, it's whatever went to the
card that month. When the bank has taken a monthly one on another day two
months running, the bill moves to that day.

One that never went out is put away once your statements cover the days
around it and don't show it. **Needs a look** lists these, with **Put it
back**. Only bills the app added by itself, and that you haven't touched, are
ever put away for you.

### Account balances and statements

An account's balance is **the money in it on a day you give** — "on 21
October there was £2,964.81". From then on:

* **Anything dated before that day is already in the figure.** Importing an
  older statement adds its rows to the history (spending, categories, reports)
  but does **not** change the balance.
* **Anything after that day moves it** — new entries, and rows from a newer
  statement.
* **A statement that reaches that day or later sets the balance to the
  statement's own closing figure**, as of the statement's last day. So after
  each import the balance is exactly what the bank says. The finished screen
  tells you: "Current's balance is now the statement's: £1,164.45 on 30 Sep".

An account made at £0 by an import, never given a balance, simply takes its
balance from its statements.

To set it by hand: open the account, type **Money in it** and **On this day**.

### Did it read the whole statement?

The review screen starts with a check: how many rows were read, the dates they
cover, and the money in and out. Where the statement prints a running balance,
every row is checked against it:

* **✓ Every row adds up to the statement's own balance** — from the start
  balance to the end balance. Nothing is missing.
* **⚠ £45.00 isn't accounted for between 1 Sep and 5 Sep** — if one row being
  the wrong way round explains it exactly, it's named with a **Swap it**
  button. Otherwise a row there wasn't read: look on the statement for a payment
  of that amount. **Show what was read** opens every line the app got from the
  file, full screen and numbered (for a spreadsheet or CSV, every row), with
  **Copy all text** at the top to send on so the reader can be fixed. If a payment isn't
  in those lines, the file itself didn't hold it as text.

The whole review page scrolls — the check, the counts and every row, each with
its date, category and the statement's balance after it.

A statement without a running balance can't be checked this way; compare the
totals shown with the statement's own.

A statement imported with a gap stays in **Needs a look** ("Current account:
the last statement didn't add up") with what looked missing, so it isn't
forgotten once you press Import. **Open** goes to the account; **It's fine**
clears it, and so does the next statement for that account that adds up.

### Several statements at once, and taking one back out

Pick as many statements as you like in the file chooser — a year of monthly
PDFs — and they are gone through one after another: after each one, **Next
statement (2 of 12)** opens the next, filed against the same account unless
you change it. **Stop here** leaves the rest.

Every statement imported into an account is recorded. The finished screen has
**Undo this import**: the payments it added are taken out, and the account's
balance goes back to what it was before (unless a later statement has set it
since). Entries the statement updated keep the statement's version.

### An account's own page

Tap an account (in Accounts, or on a person's page) to open its page:

* its balance, and the given balance it's counted from;
* **Statements** — the last year of months, each ✓ or *missing*, so a gap is
  obvious, and every statement imported with what it added and an **Undo**;
* the balance at each of the last six month ends;
* its latest payments, with **All payments** opening Payments on just
  this account.

The pencil at the top edits the account; **Import statements** adds to it.

### Statements in any layout

Most banks print a statement the same way: a date at the start of each row
and the amounts down the right. When a PDF isn't laid out like that, the app
reads it a second way. It looks for a date and an amount wherever they are on
each line:

* **Dates** at the start, the end or the middle, in any common form:
  27/01/2026, 27-Jan-26, 27 Jan, 27th January 2026, 2026-01-27, or month first
  (Jan 27, 2026) as Revolut and American Express write it. A card statement
  printing two dates (when it was bought and when it went through) is read by
  the first.
* **Amounts** with or without £, with a minus, in brackets, or marked CR or DR.
* **Rows over several lines**: a date printed once with the day's payments
  under it, a payee carried onto the next line, or an amount on a line of its
  own.

Lines the statement uses to describe itself are left out: due dates,
limits, minimum payments, rates, page numbers and totals. So is anything dated
far from the rest.

Which way the money went is taken from, strongest first:
1. A sign or CR/DR on the amount.
2. The running balance.
3. The words ("Payment received", "Refund", "Direct debit").
4. Otherwise it's money out.

On a card it's the other way round: a minus is a payment or refund.

This second reader is only used when the usual one reads nothing at all, so
statements that already read well (Nationwide, Lloyds, Capital One) read
exactly as before. It only takes a line as a payment when it reads like a
payee — not a sentence from the small print, a greeting ("Dear Mr …"), or
your name and address. If neither can read it, **Show what was read** shows the
text so the layout can be added.

### Credit card statements (Capital One, Zopa and others)

A card statement reads like any other, with three differences the app allows
for:

* The year may only be printed in two figures, as on Capital One's ("Statement
  date 26 February 26"), and the rows show just the day and month. The year
  is taken from the statement's own dates.
* The balance is what you owe, so it goes **up** when you spend. Spending is
  money out and payments to the card are money in, and the balance check
  works that way round.
* Lines that only add up a column ("STATEMENT TOTALS") aren't payments. A
  "Previous balance" printed under the transactions is where they started
  from, not where they ended.
* "Direct Debit Payment – Thank You", "Payment received – thank you" and the
  like are you paying the card off: money in on the card, filed under
  **Transfers & payments** so it isn't counted as income.

#### Paying a card off, and the card's page

Spending on a card is **yellow**, so it stands apart from spending from your
current account, which is **red**. That's the same everywhere: the card's
page, Money, Home and the payment itself. Paying a card off is **green**,
marked **Paid off** — on the card's page and on the account it was paid from.
The card's page shows what's owed ("£130.89 owed") and what's left to spend
of the limit, and the month-end graph is what was owed at the end of each
month, in yellow.

The payment usually shows on both statements: money out of your bank to the
card, and money in on the card. With both imported, it counts once — as money
moved from the bank to the card, so it's neither spending nor income (the
spending was counted when the card was used). This is checked after every
import and whenever Home opens, whichever statement came in first. If you
undo the bank statement's import, the card keeps its payment.

#### Put right by themselves

When the app gets better at reading statements, what was read before is put
right too, with nothing to undo or import again. After every import and
whenever Home opens:

* A payment dated in the future, a year ahead by mistake, goes back a year.
* On a card, lines of the statement's own writing taken for payments ("New
  transactions", "Dear Mr …") are put away, and "Payment – Thank You" read as
  money out becomes paying the card off.
* Spending on a card read as money in (a subscription at its usual amount, on
  its usual day) becomes spending again.
* A regular payment from a card called a direct debit becomes a card payment.
* On a Lloyds statement downloaded from the app, the summary at the top taken
  for payments ("Money In… Balance on…") is put away, and jumbled heading
  words in a payee are taken out — so importing the statement again adds what
  was missed without doubling what was already there.
* An account named like a card or a loan — "Capital One", "Barclaycard",
  "Car finance", a mortgage — but set up as an ordinary account is set up as
  what it is: money owed. A name that could be savings ("Zopa Smart Saver")
  is left alone.
* A payment from the bank that names one of your cards or loans becomes
  paying it off — a move, not spending.

Each one changed has a note saying why.

### Statements printed newest first (Lloyds and others)

Some banks — Lloyds among them, especially statements printed in a branch —
list the newest payment at the top and write dates as "01 Jun 26". The app
turns them the right way round before reading, so the running balance still
proves which way each payment went, and a row that the PDF splits over two
lines (the description on one, the date and balance on the next) is put back
together.

Statements downloaded from the Lloyds app print the column headings again
above every payment — "Date Description Type Money In (£) Balance (£)" — and
the heading says which way that payment went, so the app reads it from there
and checks it against the balance. The bank's codes are turned into words the
app understands: **DD** stays a Direct debit, **SO** a standing order, **FPO**
and **FPI** read as a faster payment, **BGC** as a bank credit (a wage, often).

A statement for a stretch when nothing went in or out ("You have no
transactions to display for this period") says just that — there's nothing to
add — rather than that the layout can't be read.

### Statements with a side panel (Nationwide and others)

Some statements print account details down the right-hand side — IBAN, sort
code, "Average credit balance" — and a day's later payments with no date or
balance of their own. The reader cuts the side panel off, reads those payments
as the day above, and takes a card payment's shop from the line underneath, so
"Contactless Payment" becomes "Contactless Payment FRIERS STORE NEWPORT" and can
be put in the right category. Returned direct debits and standing orders count
as money coming back.

**Already imported a statement before this?** Import it again. Payments already
held are recognised — ones now read with their shop's name are updated in
place, not added twice — and the payments that were missed are added.

### Receipts, photos and screenshots

**Scan a receipt** (**+ → Scan a receipt or screenshot**, or **Scan a receipt instead** when
adding a payment): take a photo of a paper receipt, or choose a picture or a
screenshot — an online order, a bank app, a till receipt. The shop, the total
and the date are read off it on your phone (nothing is sent anywhere) and
shown for you to check or correct. Then:

* **Is it one of these?** — payments of that amount from around that date are
  listed; tap the right one and the receipt is kept with it.
* **Add as a new payment** — if it isn't there yet, it is added from the
  receipt, filed into a category like any other payment, and opened so you
  can check it. When the statement comes in, it is matched to the bank's line,
  not added twice.

**How the shop and total are found.** The shop's logo is a picture, so the
name comes from the words: a shop the app knows (B&M, Home Bargains, Tesco,
Aldi and many more) wherever it is printed — "B&M Retail Ltd" under the logo,
"Thank you for shopping at…" at the bottom — never the slogan ("Big Brands
Big Savings"). The total is the line that says TOTAL; failing that, what was
paid by card, even when a creased receipt puts the amount a line away from
"Visa"; then the subtotal; and if none of those can be read, what the items
add up to. When the date has been torn off or wasn't printed, it is today's
date — change it if you're scanning an older receipt.

**Paid from.** When a receipt is added as a new payment, choose whose money it
was — the people are tabs along the top, then **Joint** — and then the account.
Only that person's current accounts and cards are offered, so two accounts with
the same name ("Lloyds Current Account") are never confused; tap **Show savings
and loans too** for the rest. Choosing a person picks their account to pay from
straight away. Payments that might be the receipt's say whose account they're in
when two share a name.

**A screenshot of a list of payments.** Take a screenshot of Google Wallet's
payments on a card (or a banking app's list) and scan or share it: each row is
read as its own payment — shop, amount and date (the year worked out when the
list leaves it off). Ones already in the app are marked and left unticked; tick
or untick any, pick the account they were paid from, and **Add** them in one
go. A row cut off at the bottom of the screen, with no date showing, is left
out. When the statement comes, each is matched to the bank's line and
replaced by it, so nothing is counted twice.

**Share a screenshot in.** From the gallery or any app, share a picture and
choose **Add as a receipt**.

**Receipts from emails and websites.** An order confirmation, a takeaway
receipt, an invoice: they come in the same way as a paper one, read exactly
rather than from a picture.

* **From an email or a web page:** select the receipt's words (press and hold,
  then drag, or **Select all**), tap **Share**, and choose **Add as a
  receipt**. Include the shop's name and the total.
* **A PDF** — an Amazon invoice, an emailed receipt, an order saved with
  **Print → Save as PDF**: share it or open it with Finance Tracker, or choose
  **+ → Scan a receipt or screenshot → Choose a PDF receipt or invoice**. A PDF
  that reads like a receipt goes straight to the receipt screen; one that turns
  out not to be a statement offers **Keep it as a receipt**.
* **A screenshot** of the order page works too, as ever.

The shop, the total (the one **including VAT**, the **order total**) and the
day it was placed are read off it — for online shops too: Amazon, eBay,
Deliveroo, Just Eat, Uber, Apple, Google Play, Netflix, Spotify, Audible,
Trainline and many more. A PayPal receipt names who was paid. Then match it to
the bank's payment or add it as a new one, as with any receipt. Matched to a
payment the bank only named vaguely — "PAYPAL *4029357733", a card payment
with no category — the payment is filed by the receipt's shop, unless you
filed it yourself.

Sharing only a link to a page doesn't work: the app can't open your accounts
on websites. Share the words, a PDF or a screenshot instead.

**On any payment.** Open a payment and, under **Receipts and photos**, tap
**Take a photo** or **Add a picture** to keep one with it. Tap a picture to see
it full size — pinch to zoom — or to remove it.

Pictures are kept in the app's own storage, so deleting them from your gallery
doesn't lose them. They aren't part of a backup file, so they stay on this
phone. Reading needs Google Play services, which fetches the reading part the
first time; if a receipt can't be read, just type what it says.

### Breaking a payment down by category

One shop can be several kinds of spending: food at Tesco, but a T-shirt and
washing-up liquid too; fuel at the pump, but a drink and crisps with it.
Break the payment down and each part counts in its own category. Spending,
the graphs and Advice all see £45.40 of Fuel, £1.85 of Drinks and £1.35 of
Food, not £48.60 of Fuel. The payment itself is unchanged. Money in and out
on Home, Spending's totals and its pace line, a category tapped on Home, and
reports count it the same way, so they agree with the category list. Opened
from Spending, a category shows only the person you were looking at, and its
total counts only the part of a broken-down payment in that category — the
rest of the shop under the payment's own category. A payment's own list (the
budget's "what's behind this figure", Ask Claude's search) still shows each
payment's whole amount.

**The groups.** Every item on a receipt is put into one of these:

| Group | What goes in it |
|---|---|
| **Groceries** | Food for meals: meat, bread, milk, fruit and veg, tins, frozen, curry kits, noodles |
| **Food** | Snacks and treats: crisps, chocolate, biscuits, sweets, food on the go |
| **Drinks** | Pop, energy drinks, juice, water, coffee and tea, alcohol |
| **Clothes** | Clothes, shoes and accessories |
| **Household** | Cleaning, kitchen foil, brushes, bags, bulbs and batteries |
| **Personal** | Toiletries, cotton wool, make-up |
| **Health** | Medicine and first aid |
| **Children** | Nappies, baby things, toys |
| **Pets** | Pet food, kitten milk, litter, treats |
| **Fuel** | Fuel, screenwash, engine oil |
| **Other** | Anything it can't tell. It stays in the payment's own category |

The app checks the groups in an order that stops mix-ups: Dr Pepper is a
drink, not groceries because of "pepper"; milk chocolate is food, not
groceries because of "milk"; baby potatoes are groceries, not children.

**From a receipt.** Scan a receipt with several items and keep it with a
payment, and the app goes straight to the breakdown:

* A coloured bar shows what went on each group, with each group's total and
  how many items are in it.
* Below it, each group is listed with its items and prices. Tap a group's
  name to fold it away.
* Something in the wrong group? Tap **⇄** beside it and pick the right group.
  The app remembers it, so the same item goes to the same group next time.
* Tap an item to change its name or amount, put it in any other category, or
  remove it.
* **Save the breakdown** when it looks right.

Discounts on the receipt ("2 for £3 −£0.30") come off the item above them.
**Sort the receipt again** starts again from the receipt.

**By hand.** Open a payment and tap **Break down by category**, then **Add a
part** for anything in another category. Whatever the parts don't cover stays
in the payment's own category, under Other. The parts can't come to more than
the payment.

**Seeing the breakdown.**
* **In the list of payments:** a payment that has one shows **Breakdown · 12
  items**. Tap it to drop down each group's total.
* **On the payment itself:** it is under **Breakdown by category**. Tap a
  group there to see its items.
* **On Spending:** tapping a category shows every payment with a part in it.

If you change the payment's amount, Other takes up the difference. **Don't
break this payment down** puts it back to one category. Drinks is a new
category for this, next to Groceries under Food. Food now has its own orange
so it stands apart from Groceries. Breakdowns are kept in backups.

### Two phones

**Settings → Two phones** keeps both your phones up to date with each other.
They sync side by side, over Bluetooth and Wi-Fi: nothing goes through the
internet or anyone's server. Receipt pictures come across too.

**Pairing, once.** Turn Bluetooth and Wi-Fi on, hold the phones close and open
Two phones on both. On the phone with your household's records tap **This
phone has our money**; on the other, **Take the other phone's**. Both screens
show the same six digits — check they match, and tap **Yes, the same** on
both. If they differ, tap **No**: nothing has been sent. The other phone's own
records are replaced by the household; a copy is kept first, and Backup and
restore can put it back for a week. The app asks to find nearby devices: it
needs that to see the other phone, and doesn't read your location.

**Syncing.** Whenever you're together, open Two phones on both and tap **Sync
now**. Each phone gets what the other added, changed or deleted since. If you
both changed the same payment, the later change is kept — but never over the
bank's own figures from a statement, or a category one of you chose. Something
deleted on one phone and changed on the other after that comes back, and so
does an account the other phone has used since.

What you both have becomes one: a regular bill the app adds on both phones, a
payment alerted on one that's on a statement on the other, or a person or
category added on both. If you each used one name for two different
categories, one of them becomes "Holiday (2)"; rename it as you like.

**Kept private.** The app encrypts everything the phones send each other, on
top of the encryption the connection has itself. Pairing, each phone works out
the same secret, which is never sent; the six digits show nobody is in between.
Every sync then makes new keys from that secret and forgets them afterwards. A
phone without the secret gets nothing, and anything changed on the way is
refused.

**If they can't find each other.** The app keeps trying for two minutes, then
says why. Check that Bluetooth and Wi-Fi are on for both phones, that both have
the same version of the app, and that Nearby devices is allowed (Android's
settings → Apps → Finance Tracker → Permissions). On Android 11 and older,
Location has to be on as well.

Keep the page open until both phones say **Synced**. If it stops part-way,
just sync again: nothing goes in twice. Both phones need the same version of
the app, and their clocks right (Android's automatic time), because the later
change is the one that's kept.

What stays on each phone: the PIN and lock, the Ask Claude key, which banking
apps' alerts are read, and how the app looks. A restore, **Undo the restore**
or **Clear all data** on one phone stops the two syncing, so one phone's old or
empty records can't mix with the other's; pair them again to carry on. **Stop
syncing with this phone** does the same and leaves both as they are.

### Live payments from your bank's alerts

Rather than waiting for the statement, the app can add a payment the moment
your banking app's alert says money moved — "You spent £12.50 at Tesco",
"£250 received from H Payne". Turn it on in **Settings → Live payments**:

1. Switch on **Add payments from bank alerts**.
2. Tap **Allow notification access**, find Finance Tracker in Android's list,
   turn it on and come back. (Payment alerts also have to be switched on in
   your banking app.)

Each payment is filed into a category just like a statement line, goes into
the right account, and shows on Home and Spending straight away.

**Is it working?** Tap **Test it** on the Live payments page. The app posts a
pretend alert and checks that it can read it. **Working** means payment alerts
from your banking apps are read the same way. Nothing is added. If the test
alert isn't heard:
1. Turn notification access off and on again for Finance Tracker, then test
   again.
2. If that doesn't fix it, set Finance Tracker's battery use to
   **Unrestricted**. Some phones stop apps running in the background.

The test needs the app's own notifications allowed. If Android lets go of the
alert reader, the app asks for it back.

**What it heard lately.** The page lists the last 20 alerts from your banking
apps and what was done with each:
* **Added** — with the amount and payee.
* **Already in** — told twice, or already added on its day.
* **Not added** — it couldn't tell which account; choose one below.
* **Not read as a payment** — the alert mentions a £ amount but wasn't read as
  a payment. Its words are shown so you can see what was missed. Send a
  screenshot and the reading can be taught that wording.

**Clear this list** empties it.

**Which account.** By default a payment goes to an account with the card's
last four digits in its name, then one named after the bank ("Nationwide"),
then your main account. To choose, pick an account next to each banking app
on the Live payments page.

**Overpayments and paying things off.** "You've made a £100 overpayment to
your mortgage", or a payment to Klarna, American Express or another lender
you have an account for, is a move into that account rather than spending: it
comes off what you owe straight away, and the loan's **Paying it off** card
moves with it.

**PayPal, Klarna and other payment apps.** Their "you paid" and order
confirmations are read too, into an account named after them if you have one
(a Klarna pay-later account, say). If your bank also tells you about the same
amount within a day, it is added once, not twice.

**Google Wallet as a back-up.** When you tap your phone or watch to pay,
Google Wallet tells you the shop and "£12.50 with Visa •••• 1234". That is read
as a card payment too, so a tap is added even if your bank's alert is slow or
never comes. If both arrive, it is added once. Wallet only says which card was
used, so the app learns which account each card belongs to from your bank's
alerts — see **Your cards** on the Live payments page, where you can set or
change the account for each card. And if Wallet's alert came first and went to
the wrong account, your bank's alert moves it to the right one. Wallet names
the card too — "with Zopa Credit Card ••1486" — and the tap goes on the
account whose name matches it, so a credit card tap goes on the card, never as
paying it off. Taps older versions filed wrong are moved when Home opens.

**Told by two apps at once.** Alerts are read one at a time, so Wallet's and
your card app's alert for the same tap — often a second apart — are added
once. Money moved between two of your own banks, told by both ("£100 sent"
from one, "£100 received" by the other, within 20 minutes), is one move
between your accounts rather than spending at one and income at the other.
A payment you typed in, or added from a receipt, just before the bank's alert
came is matched to it instead of being added again. Payments older versions
added twice this way are tidied when Home opens: the extra one is put away
with a note.

**Statement ready.** When your bank's app says a new statement is out, the
app reminds you to bring it in. Switch **Tell me when a statement is ready**
off if you'd rather not.

**When the statement comes.** Import it as usual. Each live payment is matched
to the bank's line for it and replaced by that line — the bank's date and
wording win — so nothing is counted twice.

**Good to know.**
* Nationwide, Lloyds, Halifax, Bank of Scotland, Barclays, HSBC, first direct,
  NatWest, RBS, Santander, Monzo, Starling, Revolut, Chase, American Express,
  Google Wallet, Samsung Wallet, PayPal, Klarna and Curve are read. Another app whose alert looks like a payment is
  listed under **Other apps that sent payment alerts**, and is only read if
  you switch it on. Text messages, WhatsApp and email are never read.
* Direct Debits and standing orders often send no alert; they still come in
  with the statement.
* Security codes, declined payments, reminders about payments still to come
  and balance alerts are ignored.
* Two alerts for the same amount within a few minutes (your bank and Google
  Wallet telling you about one payment) are added once.
* Everything happens on the phone. Nothing is sent anywhere. Only banking
  apps' alerts are noted in **What it heard lately**, and only the last 20.
  An alert's words are kept only when it mentions a £ amount but wasn't read
  as a payment. Switch it off, or take the access away in Android's settings,
  to stop.
* A payment the app already added on its day as a regular payment (see
  **Making a payment regular**) isn't added again when the bank's alert for
  it comes.

### Bills found in statements

After a statement is imported, the finished screen lists **regular payments
found**, ticked, to add as bills with one tap:

* **Direct Debits and standing orders** ("DD", "S/O" on the statement) —
  Utility Warehouse, Samsung Finance, DVLA car tax — from a single payment,
  taken as monthly.
* **The same payee paid again and again** at a steady rhythm (weekly, every
  4 weeks, monthly, quarterly, yearly) — if the amount is steady or it's a
  bill-type category. Weekly shopping at varying amounts isn't a bill.

Bills already set up aren't suggested again. A bill whose amount moves about
asks to be confirmed each time; a fixed one is added on its day. Either way,
when that month's statement is imported it updates the entry rather than adding
a second one.

**More → Bills & subscriptions → Set up by you → Find bills** looks through every statement imported so far.

A payment that was **returned, refunded or unpaid** ("RETURNED DD") is never
offered as a bill. Bills seen only once are listed but left unticked — check
they're real before adding them.

**Not bills?** Tap **None of these are bills** and none of them is offered
again. Untick the ones that aren't and add the rest: the unticked ones aren't
offered again either.

### Wage and overtime

**Found for you.** When a statement shows the same employer paying into
someone's account each month (at least two months running, more than £300,
and still being paid), the app sets their wage up by itself. That's the amount
it usually is, on the day it usually lands, into that account. Home says so
when it does. Their take-home is worked out from it too. If the yearly
take-home given was less than two months of what really arrives (a month's
pay typed in as a year's), it's put right. A wage you've stopped is never set
up again.

**Your balance from your bank's alerts.** When your banking app's alert gives
your balance ("Your balance is £840.10"), that becomes what the account holds,
so Available and Left until payday are the bank's figures. This needs Live
payments switched on. It's only for accounts you spend from or save in, never
a card's balance, which is what you owe.

The app keeps when each balance was read — from an alert, a statement, or
typed in. On that day, only alerts that came in after it move the balance on:
the ones before are already inside the bank's figure, and stay so even when a
statement later replaces them.

**Setting it yourself.** On a person's page, **Wage**: choose the account it's
paid into, the take-home each month, and the day (**Last day** of the month or
a date). It's then paid in by itself on that day, so the month is right before
any statement arrives. A pay rise updates it.

When the statement comes, **its wage replaces the app's** at the bank's own
figure — even if it's different because of overtime, a bonus or a tax change —
so the month never counts two wages.

**Add overtime or extra pay** records it straight away. When the statement's
wage arrives with the overtime in it, the overtime entry is folded into it
(kept in history, not counted twice).

### Cards, loans and pay later

Accounts can be **Credit card** or **Pay later (Pay in 3, Klarna…)** as well as
loans and mortgages. Home lists them all under **Cards, loans and pay later**:
a card shows what's owed and how much of its limit is used; a pay-later plan or
loan shows what's left and how much is paid off. A pay-later plan or loan
disappears once it's paid off; a card stays.

Open a loan or mortgage (tap it on Home or under Accounts) for its **Paying it
off** card: what's left, the interest rate and the monthly payment; the month
it will be clear and the interest still to pay; how much of this month's
payment is interest; and a graph of the balance coming down. Tap **+£25**,
**+£50**, **+£100** or **+£250** under **Pay more each month?** to see how much
sooner it would be clear and the interest that would save. No rate yet? Tap
**Add the interest rate** — older loans were added without one.

### The Spending tab

The second tab is all about where the money goes, for one month at a time
(the bar at the bottom, or a swipe, changes month), for everyone or one person:

* **How much was spent**, what came in, and how that compares with last month.
* **Where it went** — by group (Food, Transport, Shopping…), each with every
  category in it; tap a group to see all its payments. **Every category**
  shows them all apart. Home's **Spending by category** card works the same.
* **Month by month** — money in against money out over six months; tap a month
  to look at it. Money out is split into three: spending from the bank (red),
  on credit cards (yellow) and subscriptions (purple), whichever account
  paid them.
* **Who it went to** — the ten biggest payees; tap one to see their payments.

More graphs further down the Spending tab:

* **Spending pace** — the month's running total day by day, against the month
  before, and whether you're ahead or behind by this day.
* **Everyone's spending** — a line for each person, month by month, so the
  whole household is on one graph (when the tab is showing Everyone).
* **Categories over time** — your five biggest categories over six months,
  and always a line for subscriptions, however small.

**The button in each card's top corner changes how it's drawn**: a line graph
(month-by-month cards — tap or slide along it to read a month), a chart, bars
(with ▲/▼ against last month), tiles or a list — one tap moves to the next. It's
on every card like this, here, on Home ("Where it went", "Spending by
category", "Income against spending") and in Reports, and each card remembers
how you left it.

Tapping through to payments — from a category, a payee, an account's page,
advice or Reports — opens a **Payments** page with a back arrow. Back (the
arrow or the phone's own) returns to the page you came from, not to Home.
Finishing an import goes back to where you started it, too.

### Sorting payments

**Needs a look → Sort** (or **Sort payments by who they went to** at the foot of Needs a look) lists everything with no
category, or only "Card spending", grouped by who it went to, biggest first.
It opens on all time, so it holds the same payments Home and Needs a look
count; the chips narrow it to this month, three months or this year. After an
import, **Sort them now** on the last page brings you straight here.
Tap a payee to see its payments, then **File all under a category** — shops,
websites, outings, bills. Every payment to them is sorted at once, and new
statements sort them the same way.

The app also now knows many more shops, websites and outings by name — high
street chains, online shops (Amazon, eBay, Shein, Temu, ASOS…), cinemas,
bowling, theme parks, ticket sites, pubs and takeaways.

### Making a payment regular (direct debit, standing order, savings)

Open any payment, such as the car loan, the transfer into savings or a
subscription, and tap **Set up** on **Happens regularly?**. Moves between
accounts (the blue ones) show this card highlighted. Then choose:

* **What is it?** — Direct debit, Standing order, Moving to savings, Regular
  card payment, or Money in. The app guesses from what it knows: money into a
  saver is moving to savings, a payment to a loan is usually a direct debit,
  and "DD" or "SO" on the statement settles it.
* **How often?** — weekly, every 4 weeks, monthly or yearly.
* **Which day?** — use − and + to pick the day of the month. In shorter months
  a day after the 28th falls on the last day.
* **Add it by itself on the day** — on (the usual) and the app adds it on its
  day, without a statement or bank alert. Off and you get a reminder the day
  before instead.
* **The amount can change** — it is still added, but marked to check so you
  can put in the real amount.

The sheet shows the date of the next one before you save. The payment you
started from counts as this month's, so it is never added twice.

You never get two of the same payment:

* When the statement comes in, its line is matched to the one the app added
  and puts its details right.
* If the statement or a bank alert got there first, the app uses that line
  instead of adding its own.
* A bank alert for a payment the app has already added is not added again.

Regular payments show their type in the payment lists ("1 Oct · Direct
debit · …") and on the payment's page. The page also shows the next date,
**Change** and **Stop**. Stopping keeps every payment already in; it only
stops new ones being added. The upcoming ones are listed under **Coming up**
on Home, and all of them under **Bills & subscriptions → Set up by you**, where the
editor has the same **What is it?** choice.

### Bills & subscriptions

**In your statements** has two filters: **Subscriptions** — things signed up
to and easily cancelled, like Netflix, Audible, Claude or Uber One — and
**Bills & services** — what the household needs, like insurance, the phone,
broadband, TV, the car, council tax and energy. Each shows its own monthly
total. A payment to a person (a window cleaner, say) counts as a service.

**Standing orders to people** are bills too, like rent to a landlord or the
childminder: the statement says "SO", or it's the very same sum every time,
three times or more. Sending someone money now and then isn't.

Each row says how it's paid: **Direct debit** or **Standing order** when the
statement says so, and always **Card payment** on a credit card. A card can't
pay a direct debit or a standing order.


**Bills & subscriptions → In your statements** (from the Spending tab or More) lists everything
your statements show being paid at a steady rhythm — every week, month or year,
at much the same amount. Each row has a dot for each of the last twelve months
it was paid in, so a gap stands out, and says which account or card pays it.

* **Still being paid** — paid on time up to your latest statement.
* **Missed a payment — may have stopped** — one payment due hasn't appeared.
  Worth checking it was cancelled, and not just moved to another card.

Ones that have **stopped** (two or more payments missed), been **cancelled**,
or come to the end of their length are hidden. A line at the bottom says how
many, and shows them if you tap it.

It's judged against the latest statement you've imported for each account, so
a card you haven't imported lately doesn't make everything on it look stopped,
and never against a date still to come.

**Tap one to say when it started and how long it's for**: until you cancel
it, or 1, 3, 6, 12, 18 or 24 months. The app works out when it ends and shows
"Ends 5 Jan 2027 · 2 more payments" on it. Ones not yet told ask "When did it
start, and how long is it for?". **I've cancelled it** hides it straight away;
**It's still going** brings a hidden one back. **See its payments** opens them
all in Money.

**One payment, one row.** Banks change what they call a payee, for example
"VIRGIN MEDIA" for a while and then "VIRGIN MEDIA PYMTS", or "SKY UK LTD"
and then "SKY DIGITAL". When one name takes over from the other at much the
same amount, they're one regular payment, shown under the name it goes by
now. A price rise doesn't split it either.

Two separate payments to one company stay apart, for example two policies
with the same insurer. They're kept apart when each is paid at its own steady
amount in the same months as the other. The same goes for a bill that's
already set up under a slightly different name: it isn't suggested again.

When a bill's price changes, the copy the app added on its day (at the old
price) is still matched to the statement's line, which puts in the new
amount, so the month doesn't count the bill twice.
**Price rises.** When something you pay regularly goes up — a steady price,
then a higher one in the latest payment or two — its row says so in red: "Up
£2.00 from £10.99 — £24.00 more a year". **Needs a look** says so once too;
**OK** puts it away, and a later rise is said again.

**Sort them out.** At the top, **Sort them out** says how many haven't been
looked at, and goes through them one at a time:

* **Yes, I pay this** — it's real, and stops being asked about.
* **I've cancelled it** — hidden, as above.
* **Not mine — not a subscription** — hidden for good, and never offered as a
  bill again.
* **Same as another** — for one subscription under two names. Pick the other
  one (the likeliest are first) and they become one row; a payment that
  shows under both is counted once.
* **Skip** — ask again later.

The same choices are in each subscription's own sheet. **Sort by** at the top
orders the list by **cost**, **name** or **next payment**.

The total at the top is what the ones still going cost a month and a year. The
graph shows what they came to each month, each one its own colour in the bar,
so a new one or a price rise shows.

### Credit cards

**Accounts → Credit cards** shows each credit card and pay-later account: what's
owed, how much of the limit that is (amber past three-quarters), what went on
it this month and last, a graph of what was owed at each month end, and the
subscriptions it pays. A card's own page has **Spent and paid off**: each
month's spending on it in yellow beside what paid it off in green. **Import statement** imports that card's statement
straight into it. If a card's statement reads the wrong way round, use **Copy
read text** on the import screen and send it in.

### Money with people

Home has a **People** card, under the month's figures: each person you sent
money to or got money from this month, **what you sent** and **what they sent**
side by side, with the totals. It follows the tab you're on — a person's tab
shows their accounts, the Shared tab the shared ones — and the month you're
looking at. A person's own page has the same card for their accounts.

**See all** (or **Spending → Money with people**) opens every person for the
month, with the month in the bar at the bottom (or swipe to change it), and the year's graph under the totals with
that month picked out. Switch to **Whole year** to see the year at once: the totals say who sent more over the year, and **Through the year** draws
it month by month — for everyone, or tap a name to see just them. The button in
its corner changes the graph: two lines (what you sent, and what they sent
you), the **running balance** between you (above the line, they've sent you
more; below it, you've sent them more), bars, or a plain list. Tap the graph,
or slide along it, to read any month.

**Payments on the wrong side.** An older reading of some statements put money
that came *in* on the "you sent" side — "Bank credit H Payne" read as a payment
out. Open the person's card and tap **Some of these the wrong way round?**: it
lists every payment with them, with the ones that read like money in already
ticked. **Swap** moves the ticked ones to the other side, and every balance
follows.

The **People** card on Home stays there all month — at the start of a month it
shows the year so far, with a small graph of what you sent and what came back.

**Changing a payment from here:** tap a person to open their card, then tap any
payment in it to edit it — the amount, the category, or "it's not money to
them at all". Each card says who is up ("You sent £20.00
more"); tap it to see every payment on both sides.

Only **people's names** are shown. PayPal, shops, websites and services are
left out, even when they arrive as a transfer. Where the app guesses wrong:

* tap a person and **Not a person — leave out** to take them off;
* **Show … left out as not people** at the bottom lists what was left out —
  tap **It's a person** to keep one.

Your choice is remembered for every month. Names are matched however the bank
writes them — "J Smith", "John Smith", "Smith J" — so both sides land on one
card.

### Sorting everything again

**Sort everything again**, at the foot of **Needs a look**, goes through every
entry already in the app and puts it in the right place by today's rules, so
you don't have to move things by hand:

* card payments go on the card they were paid with — a Google Wallet tap on
  the Zopa card goes on the Zopa card, not the current account;
* mistakes older versions made — a payment added twice, a card payment on the
  wrong account — are put right;
* pay rises whose date has come are applied;
* money in and out of savers is filed as savings;
* payments that name another of your accounts — by its name, or by the sort
  code and account number of a statement you've brought in ("Transfer to
  070806 …") — become moves to it: the saver goes up, the loan or card comes
  down (unless that account's own statement already has the same movement, so
  nothing is counted twice);
* money between the two of you by name — "EVANS RHYS" — is filed under
  Transfers & payments, a move rather than spending;
* unsorted payments and "Card spending" get a category from what you've filed
  before, then from the app's list of shops, websites and outings;
* payments the app filed by itself follow how **you** filed the same payee —
  change one Sainsbury's fuel stop to Fuel, run it, and the rest follow;
* regular payments seen at least twice and still being paid are set up as
  bills;
* paid-off loans are put away.

Anything you filed yourself is left alone. It finishes with how many entries
and accounts it checked, only what it changed, and
how many payments it couldn't place, with **Sort the rest** to file those by
payee. Run it again any time — after importing old statements, or after
teaching it a few payees.

**It happens by itself, too.** The app quietly remembers every payment whose
category **you** set — by editing it, filing a payee when sorting payments or on the
People page, typing it in, or in your own spreadsheet. You never see this
mark, but the app never moves those payments. Everything else it filed by
itself is re-sorted automatically: everything above runs in the background after a
statement or a bank alert comes in, when you open the app, and once a day. The
button is there for when you'd rather not wait.
Home then shows **Payments re-sorted**, saying how many moved and the biggest
moves ("Tesco Pfs → Fuel"). **OK** clears the note; **Put them back** returns
them to where they were and leaves them there for good.

How the app reads shop names, so you know what to expect:

* **Fuel** wins over the supermarket: Tesco PFS / Pay at Pump, Sainsbury's,
  Asda and Morrisons petrol stations, Shell, BP, Esso, Texaco, Gulf, Jet,
  Applegreen, EG, MFG and anything saying "petrol", "filling station" or
  "service station".
* **Shopping** wins over the supermarket for their non-food shops: Asda Living,
  George, Tesco F&F, Tu clothing and Argos.
* **Hobbies**: Hobbycraft, Games Workshop / Warhammer, angling and tackle
  shops, model shops, craft and wool shops, music shops, Steam.
* A bare "contactless payment" with no shop name no longer decides where every
  other card payment goes, and the app only learns from payments **you** have
  filed, never from its own guesses.
* Payees you've filed yourself are never moved — your choice stands.

### Where each row goes

When a statement is read, every row is sorted into one of three:

* **A move to or from your own account** — a saver, a loan, a card. The row
  is saved as money moving between the two, so **both** change: "TRANSFER TO
  START TO SAVE" takes £200 off the current account *and* puts £200 in your
  Start to Save; "CAR LOAN PAYMENT" takes it off the current account *and* off
  what you owe on the car loan. It is recognised when:
  * the account's name is in the description (all its meaningful words —
    "Rainy Day Saver" needs "rainy", "day" and "saver"; with several savers,
    each goes to the one it names),
  * it is exactly a loan's monthly payment within a few days of its payment
    day (for loans set up with a payment),
  * it was recognised as savings and you have only one saver, or
  * you sent the same payee there before.
* **Spending** — sorted into categories (Groceries, Fuel, Bills…) and counted
  under the person.
* **Income** — pay, refunds, money received.

On the review screen these rows say **→ into Start to Save** or **← from Start
to Save**. Tap any row's name to change where it went: spending, or into (or
from) any of your accounts. The app remembers the payee for next time.

**Nothing is counted twice.** If the same move is already in the app — from the
saver's own statement, or from a loan's automatic monthly payment — the row is
marked "Already recorded" and left unticked. If you import the saver's
statement first, the current account's row stays as ordinary savings rather
than moving the money a second time.

On Home, money moved into a saver counts as **Put aside**, and loan payments
show as **Paid off loans**. Neither is counted as spending, but both come off
**Left to spend**.

### What kind of statement is it

The importer also reads **what kind of account** the statement is for, from
its heading — "Start to Save", "Cash ISA", "FlexDirect", "Credit card
statement" — or, for a CSV, from the file name. The **Adding to** list then
offers only accounts of that kind (and that person's first): a savings
statement only offers set-aside accounts, a current account statement only
accounts to spend from. **Show every account** is there if it gets it wrong.

If there is no account of that kind yet, it offers to add one — "Add Start to
Save" — under the person on the statement, already set aside.

Rows imported into a set-aside account are filed as **Savings**, other than
interest, so money arriving in a saver is never counted as income.

For a bank statement there is no "What should these rows become?" question any
more: a statement's rows are always transactions.

### Cash in hand

The **cash pot** is the notes and coins in the house. It is not an account and
belongs to nobody: it is the household's, it is never offered when importing a
statement, and it is only ever changed by hand.

**Money out of a machine does not come here.** Cash taken out of any account is
counted as spent on that account and stops there. The pot's card shows how much
was taken out as cash across all accounts this month, so you can see it, but
only what is actually left goes in the pot.

What does come here:

* what was left over,
* what something sold for,
* what somebody gave you.

On the **Cash pot** card on Home: type what it was for (optional) and the
amount, then **Put in** or **Spent**. **I counted it** sets the total to what
you counted, recording the difference as a correction so the log still adds up.

Every entry is listed under **Cash in and out**, newest first. Tap one to
remove it.

The pot counts in **Saved** and net worth when you are looking at the whole
household. On one person's tab it is left out of their total, because it is
everybody's.

If you had a cash account before this version, it has been turned into the
pot: its starting balance and every entry on it are in the log, and any
transfer between it and a bank account is now a cash withdrawal (or paying-in)
on the bank account — so no bank balance changed.

### The monthly rollover

At the start of each month, the app:

- posts any regular payments that are due,
- carries the closing balances over as the new opening balances,
- writes an archive record of the finished month,
- leaves every existing entry untouched.

It happens by itself. **Settings → Run the monthly update now** does it
immediately if you would rather not wait.

The archive is a permanent snapshot. If you correct a March transaction in June,
June's figures update — and March's archived figures still show what was
believed at the time. That is deliberate: history should not quietly rewrite
itself.

### Tapping the charts

The charts are not just pictures.

- **Tap a slice of the spending pie** (or its legend row) and a panel slides up
  listing every entry behind it, with the same category last month underneath so
  you can see whether this month is normal. Tap any entry to edit it.
- **Tap a column of the income-against-spending chart** and the whole dashboard
  moves to that month.
- **Tap the running-balance line** on a cash flow report to read that day's
  figure.

On the Reports screen, tapping a slice highlights it and shows its share of the
total; tapping it again clears the selection.

### Household, person or account

Chips at the top of the Home screen and the Reports screen switch between the
whole household, one person, or one account. Every figure and chart below
follows.

---

## How you're doing: progress reports

At the **start of every month**, and again **halfway through** (from the 15th),
a pop-up says how it's going against the month before — for the two of you
**Together**, and for **each of you** on your own money:

- **Doing better**, **Much the same** or **More went out**, with one line
  saying why — "Better than August: £300 less spent and £200 more put aside."
- Each figure against before: **Spent**, **Put aside**, **Money in**, **Left
  over**, and whether what's **owed on cards and loans** went up or came down.
  A move of less than £10, or 5%, counts as much the same.
- What moved most — "Eating out (down £120)", or "Shopping up £400" — and what
  would help.
- Halfway through, the first fortnight is compared with the same days of last
  month, and it says where the month is heading at this rate.

The start-of-month report waits until the month's last few days of payments are
in — import the statement and it appears the next time Home opens. It shows
after **Needs a look**, never on top of it. **See the details** opens every
report kept, newest first, under **More → Progress reports**.

## Advice and what is coming

**Spending → Ideas to save**, or the Advice card on Home.

This is the part a spreadsheet cannot do. It looks at what you have recorded and
says, in plain words (tap one about a category to open Payments on just
those payments, for that month):

- **Where spending has moved** — "You have spent £90 on takeaways this month —
  £30 more than your usual £60 (50% up on the last 3 months)", and what that
  would come to over a year.
- **Where it has fallen**, which is worth knowing too.
- **Where most of it goes** — your three biggest categories, their share, and
  what trimming them by a tenth would free up.
- **Your savings rate** — the share of income you keep, against the 15% usually
  suggested.
- **Whether your savings would cover an emergency**, measured in months of your
  own real bills rather than a round number.
- **What your small regular payments add up to.** Four subscriptions at a tenner
  is £480 a year.
- **What is likely to happen next** — your balance projected six months ahead,
  and a warning naming the month if it is heading below zero.

Two things it will not do:

- **It will not guess.** Each piece of advice needs enough history to mean
  something; below that it stays quiet rather than reading significance into one
  unusual month. Early on it will say so.
- **It will not tell you off.** It reports what the figures show and what the
  arithmetic implies. What to do about it is your call.

The projection assumes your regular payments carry on and that everything else
stays near its recent average. It is arithmetic, not a promise.

## Reports and printing

**Reports** offers:

- Monthly spending, yearly spending, category breakdown
- Income vs expenses, account balances, net worth
- Cash flow, savings history
- A full financial summary containing all of the above

Choose the report, the period and who it covers. Then:

- **Print** (the printer icon) — sends it to any printer your phone can see, or
  saves it as a PDF.
- **Three dots → Export** — PDF, CSV or Excel, ready to share or email.
- **Three dots → Print landscape** — for wide tables.

Reports are laid out to print cleanly on A4. Long text wraps rather than being
cut off, headings never end up stranded at the bottom of a page, and every page
carries the title and the period.

---

## Importing your existing spreadsheet

See [IMPORT.md](IMPORT.md) for a step-by-step walkthrough.

In short: **+ → Import a statement**, then choose the spreadsheet.

If your sheet has a column of figures for each person — the way the original
"Book r and h" workbook is built — the app recognises that and offers to import
the whole thing in one tap, working out who the people are, which blocks are
balances and which are bills, and which rows are totals to leave out. Otherwise
you tell it what each column means.

Either way you see exactly what it plans to create before anything is written,
so a wrong guess costs nothing.

---

## Backups

If there's money in the app and no backup has been written in the last two
weeks — even with automatic backup switched on — Home shows **Back up your money** with **Back up now**, or
**Later** to put it off for a week. Putting the app on again? The welcome
screen has **I have a backup — restore it**, so nothing needs setting up first.

**Settings → Backup and restore**

- **Save a backup now** — writes a single file wherever you choose. If you have
  Google Drive, OneDrive or Dropbox installed, they appear in the chooser, which
  is how you get a cloud backup without the app ever holding your cloud
  password.
- **Back up automatically** — once a day, keeping the most recent few. Turning
  it on asks for a folder straight away; it shows when it last backed up, and
  a notification says if it can't (the folder's gone, or no folder chosen).
  Only its own automatic files are ever deleted to make room — never a backup
  you saved by hand.
- **Restore from a backup** — the app shows you what the file contains before
  replacing anything. A copy of what was there is kept first, so **Undo the
  restore** puts it back for a week; after that the copy is deleted. Receipt pictures and import history (which aren't in
  backups) stay for payments that come back unchanged.

A backup is a readable text file containing your whole financial history. Anyone
who can open it can read your finances, so keep it somewhere private.

**Take a backup before deleting anything large, and before reinstalling.**

---

## Locking the app

**Settings → Lock and security**

1. Set a PIN first — it is always there on the lock screen, for when a
   fingerprint is not recognised. The phone's own unlock code doesn't open the
   app.
2. Then choose how to unlock: PIN, fingerprint or face, or fingerprint with a
   PIN fallback.
3. Choose how long the app can sit in the background before it locks.

Locking keeps your place: unlock and you're back where you were. While the lock
is on, the recent-apps preview shows nothing of your money. On Android 12
and older the phone can only do that by keeping the whole screen private, so
screenshots of the app are blocked too while the lock is on.

The PIN can't be reset or read back — make sure you both know it. If it's
forgotten, the only way in is to clear the app's storage in the phone's
settings (which removes everything) and restore your latest backup.

Five wrong PINs make you wait 30 seconds; five more after that, a minute, then
two, up to 15 minutes. The right PIN starts it from the beginning again.

Your PIN is never stored. What is stored is a scrambled version of it that
cannot practically be turned back into the PIN, held in encrypted storage
protected by the phone's own security hardware.

---

## Notifications

**Settings → Notifications**

Each can be turned on separately:

- Bills due soon (using each bill's own notice period)
- Overdue payments
- Low balance
- Savings milestones — at a quarter, half, three quarters and complete

The app checks once a day at the hour you choose. It never wakes your phone more
often than that, which is why it uses so little battery.

Reminders start switched on, and once your first person is set up the app asks
Android to allow them. If the phone is blocking them, this page says so in red
with **Allow notifications** — none of the reminders can appear until then.

---

## Making it yours

**Opening animation.** The app opens with a short intro, about four and a half
seconds; with a PIN or fingerprint lock, it plays first and the lock comes up
straight after. Tap it to skip, or turn
it off in **Settings → Appearance → Opening animation**. It never plays when
your phone's animations are switched off (Accessibility → Remove animations),
and the charts then appear straight away instead of drawing themselves in.

- **Settings → What Home shows** — turn cards on and off and change their
  order.
- **Settings → Appearance** — light or dark, wallpaper colours, larger text.
- **More → Settings → Categories** — add, rename, recolour and group your own categories,
  with an optional monthly budget for each.

Built-in categories can be renamed and recoloured but not deleted, because the
importer and the reports fall back to them. Archive one instead — it disappears
from the lists without breaking anything that refers to it.

---

## Common questions

**Does it need an internet connection?**
No. Everything works offline. The only optional use of the internet is fetching
exchange rates and the bank holiday calendar, and that is off by default.

**Where is my data?**
In a database on the phone, inside the app's private storage, which other apps
cannot read. It is not sent anywhere.

**What happens if I lose my phone?**
Whatever is in your most recent backup is what you can recover. Turn automatic
backups on.

**Can two people use it on two phones?**
Yes: **Settings → Two phones** pairs them, and **Sync now** brings each up to
date whenever you're together. See *Two phones* above.

**I have thousands of transactions. Will it slow down?**
No. Searching, filtering and totalling are all done by the database rather than
in the app, and the list only draws the rows on screen.

**Can I get my data out?**
Yes, in four ways: a JSON backup, a CSV export, an Excel export, or a PDF
report. Nothing is locked in.
