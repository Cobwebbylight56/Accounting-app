package com.rhys.financetracker.data.importer

import com.rhys.financetracker.domain.model.TransactionType

/**
 * Turns a bank's description into one of the app's categories.
 *
 * A statement says `TESCO STORES 3294`, not "Groceries". Without this every
 * imported row would arrive uncategorised, and a thousand rows to file by hand
 * is a spending history nobody ever builds.
 *
 * Two sources, in order of authority:
 *
 *  1. **What you have already decided.** If `SAINSBURYS PETROL` was filed under
 *     Fuel once, it belongs in Fuel again — even though the built-in rules
 *     would call it Groceries. Your correction outranks the guess, and one
 *     correction fixes every future import of that merchant.
 *  2. **Built-in rules** for the shops and services a UK household meets.
 *
 * When neither matches, the row is left uncategorised rather than guessed at.
 * An empty category is obvious and quick to fix; a wrong one is neither.
 */
object MerchantCategoriser {

    /**
     * Raise by one whenever the rules below change. On the next start the
     * app re-sorts everything it filed by itself — never anything the user
     * filed — so old payments follow the improved rules too.
     */
    const val RULES_VERSION = 7

    /**
     * The category for [description], or null when nothing matches.
     *
     * @param learned merchant to category, from transactions already filed.
     *   Keys must be normalised with [TransactionFingerprint.normaliseDescription].
     */
    fun categoryFor(
        description: String,
        type: TransactionType = TransactionType.EXPENSE,
        learned: Map<String, String> = emptyMap(),
    ): String? {
        val text = TransactionFingerprint.tidyPayee(description)
        if (text.isBlank()) return null

        learnedCategory(description, learned)?.let { return it }

        ruleCategory(description, type)?.let { return it }
        // Money to or from nothing but a person's name — "Faster payment to H
        // PAYNE", "H PAYNE" — is money with that person: a transfer, not
        // spending or wages from a company called that.
        if (isMoneyWithAPerson(description, type)) return PEOPLE_IN
        return null
    }

    /**
     * What the user has already filed [description] under, or null. Only
     * [learned] is consulted — never the built-in rules.
     */
    fun learnedCategory(description: String, learned: Map<String, String>): String? {
        val text = TransactionFingerprint.tidyPayee(description)
        if (text.isBlank()) return null
        learned[text]?.let { return it }
        // A payee remembered under a longer reference still counts: banks add
        // and drop trailing numbers between exports.
        //
        // But only a real payee. A remembered "contactless payment" names no
        // shop at all, and letting it claim everything that starts the same
        // way filed every card payment after it — Tesco PFS, Asda Living, the
        // lot — under whatever the bare one had been given.
        learned.entries.firstOrNull { (merchant, _) ->
            merchant.length >= MIN_LEARNED_PREFIX &&
                PayeeNames.of(merchant).isNotBlank() &&
                startsTheSame(text, merchant) && sameSort(text, merchant)
        }?.let { return it.value }
        // The same payee under a different reference: "TESCO PFS 3012" and
        // "TESCO PFS 4471" are the one filling station. What the user chose
        // for one goes for every one of them.
        val payee = PayeeNames.of(description)
        if (payee.isBlank()) return null
        return learned.entries.firstOrNull { (merchant, _) ->
            PayeeNames.of(merchant).equals(payee, ignoreCase = true) && sameSort(text, merchant)
        }?.value
    }

    /**
     * What the user filed each payee under, from [filed] with the commonest
     * first: the commonest filing of a payee is the one that counts. A
     * payment whose alert named nobody teaches nothing — "Card payment" filed
     * as Groceries once isn't every nameless payment after it.
     */
    fun learnedFrom(filed: List<Pair<String, String>>): Map<String, String> {
        val learned = LinkedHashMap<String, String>()
        for ((description, category) in filed) {
            val text = TransactionFingerprint.tidyPayee(description)
            if (text.isNotBlank() && text !in NAMELESS && text !in learned) learned[text] = category
        }
        return learned
    }

    /** What a payment is called when its alert named nobody. */
    private val NAMELESS = setOf("card payment", "money in")

    /** One is the other with more on the end, by whole words unless a long name was cut short. */
    private fun startsTheSame(a: String, b: String): Boolean {
        val (short, long) = if (a.length <= b.length) a to b else b to a
        return short == long || long.startsWith("$short ") || (short.length >= MIN_CUT_SHORT && long.startsWith(short))
    }

    /**
     * True unless the built-in list knows the two for different things: Tesco
     * is a food shop and Tesco Mobile a phone bill, Uber a taxi and Uber Eats
     * a takeaway. What was filed for one says nothing about the other.
     */
    fun sameSort(a: String, b: String): Boolean {
        fun sort(text: String) = ruleCategory(text)?.takeUnless { it in Refiling.VAGUE || it == PEOPLE_IN }
        return sort(a) == sort(b)
    }

    private const val MIN_CUT_SHORT = 12

    /**
     * Whether [keyword] appears in [text] at the start of a word.
     *
     * A plain substring test is not good enough: "tfl" sits inside "neTFLix",
     * which filed every Netflix payment under public transport. Anchoring to a
     * word start fixes that while still letting "sainsbury" match
     * "sainsburys", which is the whole reason for matching on fragments.
     */
    private fun matches(text: String, keyword: String): Boolean {
        if (" $text ".contains(" $keyword")) return true
        // Banks truncate to the width of the column: "SAMSUNGFINAN",
        // "NCC COLLECTI", "DWR CYMRU WE". A word long enough to be
        // distinctive, which is where the keyword starts once the spaces come
        // out of both, is that same payee cut short.
        val parts = keyword.split(' ')
        val squashed = parts.joinToString("")
        return text.split(' ').any { word ->
            word.length >= MIN_TRUNCATED &&
                squashed.length > word.length &&
                // A word that merely equals the first word of a phrase is not
                // a truncation of it. Without this "SAINSBURYS" was read as a
                // cut-off "sainsburys petrol" and the weekly shop was filed
                // under fuel. A real truncation runs past the space.
                (parts.size == 1 || word.length > parts.first().length) &&
                squashed.startsWith(word)
        }
    }

    /**
     * How much of a truncated word must survive before it is matched.
     *
     * Long enough that it identifies one payee. Eight was not: "transfer" is
     * eight characters and the start of "transferwise", so every "Transfer
     * from RHYS EVANS" was filed as a payment service.
     */
    private const val MIN_TRUNCATED = 9

    /** One category and the words that mean it. */
    private data class Rule(val category: String, val keywords: List<String>)

    /**
     * A rule, with every "x and y" keyword also matched as "x y": a statement
     * writes "M&S", "B&Q" and "FRANKIE & BENNYS", and the "&" becomes a space
     * when the text is tidied, so "m and s" on its own never matched. A
     * single letter left at the end ("b q") must end the word there, or "b q"
     * would match "B QUALITY".
     */
    private fun rule(category: String, vararg keywords: String) =
        Rule(
            category,
            keywords.flatMap { keyword ->
                if (" and " !in keyword) {
                    listOf(keyword)
                } else {
                    val short = keyword.replace(" and ", " ").trimEnd()
                    val ended = if (short.substringAfterLast(' ').length == 1) "$short " else short
                    listOf(keyword, ended)
                }
            },
        )

    /**
     * Ordered, and the order carries meaning: the first match wins, so
     * anything that would otherwise be swallowed by a broader rule is listed
     * above it. "Tesco Mobile" is a phone bill, "Uber Eats" is a takeaway, and
     * "Shell Energy" is a gas bill — each sits above Tesco, Uber and Shell.
     */
    private val EXPENSE_RULES: List<Rule> = listOf(
        // -- savings and cash, which are not spending -----------------------
        //
        // First, because a saver is usually named after the bank it is with
        // and the general rules below would file "TRANSFER TO NATIONWIDE" as
        // shopping. Without this the payment that starts the saving is the one
        // thing the app never counts as saving, and a household putting money
        // aside every month is shown as having saved nothing at all.
        //
        // Neither of these is spending: one is money moved to where it is
        // being kept, the other is the same money in a pocket instead of an
        // account. The words for both live in [PotWords], with the reasoning
        // behind them, and are matched in both directions — the transaction's
        // own direction says whether it went into the pot or came back out.
        Rule("Savings", PotWords.SAVINGS),
        Rule("Cash", PotWords.CASH),

        // -- specific cases that must beat the general ones below ----------
        rule("Mobile", "tesco mobile", "sky mobile", "asda mobile"),
        rule("Takeaways", "uber eats", "ubereats"),
        rule("Energy", "shell energy", "sainsbury energy"),

        // Fuel before groceries: the supermarkets' forecourts carry their
        // names. "TESCO PFS" is a petrol filling station and "TESCO PAY AT
        // PUMP" is the same pump paid for at the pump; both were the weekly
        // shop while Groceries came first.
        rule(
            "Fuel",
            "pfs", "pay at pump", "petrol", "filling station", "service station", "fuel",
            "shell", "bp ", "esso", "texaco", "gulf", "murco", "applegreen", "jet ",
            "eg on the move", "euro garages", "rontec", "mfg ", "motor fuel",
            "instavolt", "gridserve", "pod point",
        ),

        // Not food, though they carry a supermarket's name: Asda's homeware
        // and clothes, Tesco's and Sainsbury's clothes, Argos inside
        // Sainsbury's.
        rule(
            "Shopping",
            "asda living", "george at asda", "george asda", "george com", "tesco f and f",
            "f and f clothing", "tu clothing", "sainsburys argos", "argos",
        ),

        // -- groceries ------------------------------------------------------
        rule(
            "Groceries",
            "tesco", "sainsbury", "asda", "aldi", "lidl", "morrisons", "waitrose",
            // Ended where a word ends: "coop" was matching COOPERS DIY and
            // "spar" SPARE ROOM.
            "co op ", "coop ", "co operative", "iceland", "ocado", "farmfoods", "spar ", "budgens",
            "marks and spencer", "m and s", "m s simply food", "m s food", "booths", "costcutter", "nisa",
            "costco", "makro", "bookers", "booker ", "hellofresh", "hello fresh", "gousto", "whole foods", "heron foods", "premier stores",
            "one stop", "mccoll", "londis", "premier store", "food warehouse",
            "grocer", "butcher", "greengrocer", "milk and more", "milkman",
        ),

        // -- eating out, takeaways, and coffee on the go --------------------
        //
        // Three apart, because "Eating out" holding the Friday takeaway, the
        // morning coffee and a meal out together said nothing about any of
        // them. Coffee and takeaways first: "pizza" and "cafe" are left to a
        // meal out.
        rule(
            "Coffee & snacks",
            "costa", "starbucks", "caffe nero", "greggs", "pret a manger", "pret ", "coffee", "tim hortons",
            "krispy kreme", "bakery", "cafe", "subway", "gails ", "food to go", "millies cookies",
        ),
        rule(
            "Takeaways",
            "deliveroo", "just eat", "justeat", "domino", "papa john", "takeaway", "chippy",
            "chip shop", "fish bar", "kebab", "mcdonald", "kfc", "burger king", "taco bell",
            "wimpy", "five guys", "popeyes", "wingstop", "slim chickens", "too good to go",
        ),
        rule(
            "Eating out",
            "nando", "pizza", "wagamama", "prezzo",
            "harvester", "toby carvery", "wetherspoon",
            "restaurant", "bistro",
            "frankie and benny", "zizzi", "ask italian",
            "bella italia", "beefeater", "brewers fayre", "miller and carter", "chiquito",
            "tgi friday", "leon ", "itsu", "yo sushi",
            "pub ", "tavern", "bar and grill", "arms ", "brewdog", "slug and lettuce",
            "all bar one", "greene king", "marstons", "stonegate",
            "curry house", "curry ", "indian ", "chinese ", "thai ", "diner", "grill ", "noodle",
        ),

        // -- motoring -------------------------------------------------------
        rule(
            "Car insurance",
            "admiral", "hastings direct", "churchill", "direct line", "esure",
            "goskippy", "go skippy", "pc goskippy", "ageas", "swinton", "1st central",
            "one call", "marmalade", "veygo", "by miles", "tempcover", "car insurance",
            "motor insurance", "gladiator", "quotemehappy", "sheilas wheels",
        ),
        rule(
            "MOT & servicing",
            "kwik fit", "halfords", "national tyres", "mot ", "garage", "formula one autocentre",
            "protyre", "tyres", "autocentre", "motor factors", "euro car parts",
            "car parts", "servicing", "bodyshop", "vehicle repair",
        ),
        rule("Road tax", "dvla", "road tax", "vehicle tax", "vehicle licence"),
        rule(
            "Car finance",
            "car finance", "motability", "vehicle finance", "black horse", "moneybarn",
            "advantage finance", "close brothers motor", "blue motor",
        ),
        rule("Parking", "ringgo", "justpark", "q park", "apcoa", "paybyphone", "parkingeye", "ncp ", "car park", "parking"),
        rule("Breakdown cover", "the aa", "aa membership", "rac ", "green flag", "breakdown"),
        rule(
            "Public transport",
            "trainline", "national rail", "tfl", "oyster", "stagecoach", "arriva",
            "first bus", "lner", "avanti", "northern rail", "transport for london", "scotrail",
            "transpennine", "merseyrail", "great western railway",
        ),
        rule("Taxis", "uber", "bolt ", "taxi", "cabs ", "addison lee", "free now", "freenow"),

        // -- home and bills -------------------------------------------------
        // Before the council: "TV LICENSING" is nobody's council tax.
        rule("TV licence", "tv licence", "tv licensing", "tvlicensing", "tv licence direct debit"),
        rule("Council tax", "council tax", "council", "ncc collect", "cbc collect"),
        rule(
            "Energy",
            "octopus energy", "british gas", "e on", "eon ", "edf", "ovo energy", "scottishpower",
            "utility warehouse", "utilitywarehouse", "utility wareh",
            "scottish power", "bulb", "utilita", "sse ", "npower",
        ),
        rule(
            "Water",
            "severn trent", "thames water", "united utilities", "anglian water",
            "yorkshire water", "welsh water", "dwr cymru", "wessex water",
            "southern water", "northumbrian", "water plc", "hafren",
        ),
        rule(
            "Broadband",
            "virgin media", "plusnet", "talktalk", "hyperoptic", "community fibre",
            "broadband", "bt group", "bt plc", "openreach",
        ),
        rule(
            "Mobile",
            "vodafone", "giffgaff", "lebara", "lycamobile", "id mobile", "o2 ",
            // Not "mobile" on its own: banks write "MOBILE PAYMENT" for a
            // transfer made in their app, which made those phone bills.
            "three uk", "ee limited", "ee ltd", "mobile phone", "smarty", "voxi",
            "talkmobile", "vectone", "phone bill", "airtime",
        ),
        rule("Mortgage", "mortgage", "halifax mtg", "nationwide mtg"),
        rule("Rent", "rent ", "letting", "lettings", "landlord", "housing assoc"),
        rule(
            "Repairs",
            "screwfix", "toolstation", "plumber", "electrician", "builder",
            "joiner", "roofer", "handyman", "locksmith", "boiler", "gas safe",
            "travis perkins", "jewson", "selco", "buildbase", "diy",
        ),
        rule(
            "Home",
            "dunelm", "the range home", "furniture", "carpetright", "sofology", "dfs ",
            "oak furniture", "bensons for beds", "dreams ltd", "garden centre",
            "homeware",
        ),

        // -- insurance ------------------------------------------------------
        rule("Home insurance", "home insurance", "buildings insurance", "contents insurance"),
        rule("Life insurance", "life insurance", "life cover"),
        rule("Pet insurance", "petplan", "pet insurance", "animal friends", "bought by many", "manypets"),
        rule("Insurance", "aviva", "axa", "legal and general", "lv ", "insurance", "insure"),

        // -- subscriptions and entertainment --------------------------------
        rule(
            "Subscriptions",
            "netflix", "spotify", "disney", "amazon prime", "prime video", "apple com bill",
            "itunes", "google play", "youtube", "audible", "xbox", "playstation",
            "openai", "nintendo", "patreon", "dropbox", "adobe", "microsoft", "now tv",
        ),
        rule(
            "Days out",
            "odeon", "vue cinema", "cineworld", "cinema", "national trust", "english heritage",
            "alton towers", "zoo", "theme park", "theatre",
            "bowling", "hollywood bowl", "tenpin", "trampoline", "escape room", "laser quest",
            "golf", "museum", "aquarium", "sea life", "legoland", "thorpe park", "chessington",
            "drayton manor", "paultons", "merlin", "ticketmaster", "see tickets", "eventbrite",
            "skiddle", "festival", "concert", "arena", "stadium", "soft play", "funfair",
            "safari", "farm park", "go ape", "paintball", "karting", "arcade", "showcase",
            "everyman", "picturehouse", "empire cinema", "ice rink", "climbing", "splash",
            "water park", "adventure", "attraction", "tickets",
        ),

        // -- hobbies --------------------------------------------------------
        rule(
            "Hobbies",
            "hobbycraft", "games workshop", "warhammer", "angling", "fishing", "tackle",
            "model zone", "model shop", "crafts", "wool shop", "yarn", "lego store",
            "steam games", "steampowered", "guitar", "music shop", "hobby",
        ),

        // -- shopping -------------------------------------------------------
        rule(
            "Electronics",
            "currys", "apple store", "samsung shop", "cex ", "ao com", "ao retail", "richer sounds",
            "box com", "scan computers", "overclockers",
        ),
        rule(
            "Shopping",
            "amazon", "argos", "ikea", "b and q", "wickes", "homebase", "dunelm",
            "primark", "asos", "tk maxx", "sports direct", "john lewis",
            "very co uk", "shein", "temu", "ebay", "etsy", "wilko", "poundland",
            "home bargains", "b and m", "the range", "next retail", "matalan",
            // the high street
            "h and m", "zara", "new look", "river island", "jd sports", "footlocker",
            "foot locker", "next ", "tkmaxx", "the works", "smyths", "the entertainer",
            "hobbycraft", "waterstones", "whsmith", "wh smith", "superdry", "clarks", "schuh",
            "deichmann", "mountain warehouse", "go outdoors", "decathlon", "hmv",
            "game ", "lush ", "the fragrance shop", "the perfume shop", "savers ", "pandora",
            "h samuel", "ernest jones", "claires", "accessorize", "fat face", "fatface",
            "joules", "white stuff", "primark", "b and m bargains", "poundstretcher",
            "the card shop",
            // websites
            "amzn", "amazon co uk", "amazon eu", "amazon marketplace", "aliexpress",
            "zalando", "boohoo", "pretty little thing", "prettylittlething", "wish com",
            "uniqlo", "tgjones", "tg jones", "flying tiger", "vinted", "timpson",
            "littlewoods", "jd williams", "simply be", "studio retail", "notonthehighstreet",
            "bargain max", "onbuy", "wayfair", "lookfantastic", "cult beauty",
        ),

        // -- health, pets, children ------------------------------------------
        rule("Pharmacy", "pharmacy", "chemist", "pharmacist"),
        rule(
            "Dentist & opticians",
            "dentist", "dental", "orthodont", "specsavers", "vision express", "optician", "optical",
        ),
        rule("Health", "boots", "superdrug", "holland and barrett", "bupa", "nuffield"),
        rule(
            "Hair & beauty",
            "hairdresser", "barber", "hair salon", "hair studio", "nail bar", "beauty salon",
            "brow bar", "toni and guy", "rush hair",
        ),
        rule("Vets", "veterinary", "vets", "vet surgery", "medivet", "companion care"),
        rule("Pets", "pets at home", "jollyes", "pet shop", "pet supplies", "zooplus"),
        rule("Childcare", "nursery", "childcare", "playgroup", "childminder", "after school"),
        rule("School", "school", "college fees", "uniform", "parentpay", "school meals"),
        rule(
            "Fitness",
            "puregym", "the gym group", "david lloyd", "nuffield health", "gym",
            "leisure centre", "swimming", "everyone active", "better uk", "myprotein",
        ),
        rule(
            "Charity",
            "save the children", "cancer research", "oxfam", "barnardos", "rspca",
            "british red cross", "macmillan", "air ambulance", "justgiving", "charity",
        ),
        rule(
            "Holidays",
            "ryanair", "easyjet", "jet2", "tui ", "booking com", "airbnb", "expedia",
            "hotels com", "premier inn", "travelodge", "haven holidays", "center parcs",
            "national express", "eurotunnel", "brittany ferries", "airport",
        ),
        rule("Gifts", "moonpig", "card factory", "clintons", "funky pigeon", "interflora"),

        // -- somebody you pay --------------------------------------------
        //
        // Rent, a cleaner, a window cleaner, a babysitter: paid to a person by
        // name, and a name matches nothing. Only the wordings that say it is a
        // person rather than a shop are here — a bare name still comes through
        // uncategorised, because guessing at one would be worse.
        rule(
            "People & services",
            "cleaner", "window clean", "cleaning", "gardener", "gardening",
            "babysitter", "childminder pay", "tutor", "lessons", "music lesson",
            "driving lesson", "therapist", "physio",
            "osteopath", "chiropractor", "counselling", "decorator", "handyman",
            // Deliberately not beauty or nails: both are shop names as often
            // as services, and SAVERS HEALTH AND BEAUTY is a chemist.
        ),

        // -- the bank's own charges ------------------------------------------
        //
        // Before cards and loans: "CREDIT CARD LATE FEE" is a charge, not a
        // payment off the card. On the money-out side "interest" is always
        // what was charged — interest earned comes in, and is filed there.
        rule(
            "Bank charges",
            "overdraft fee", "overdraft charge", "overdraft interest", "overdraft usage",
            "unarranged overdraft", "arranged overdraft", "account fee", "monthly account fee", "non sterling", "foreign transaction fee", "transaction fee",
            "late payment fee", "late fee", "returned payment fee", "over limit fee", "overlimit fee",
            "interest charged", "debit interest", "purchase interest", "interest", "bank charge",
            "unpaid item", "paid item fee",
        ),

        // -- money owed -------------------------------------------------------
        rule(
            "Credit & loans",
            "klarna", "clearpay", "paypal credit", "credit card", "loan", "finance ltd",
            "samsung finance", "samsungfinance", "apple finance", "very finance",
            "zopa", "novuna", "barclaycard", "capital one", "vanquis", "aqua card",
            "tymit", "laybuy", "zilch", "monzo flex", "credit union",
        ),

        // -- payment apps: mostly shopping, sometimes a person ---------------
        // Spending, not a transfer: most of what goes through PayPal or a card
        // reader is buying something. Money plainly to a person is caught
        // below, after every rule has had its say.
        rule(
            PAYMENT_APPS,
            "paypal", "revolut", "wise ", "transferwise", "western union", "moneygram",
            "gocardless", "sumup", "izettle", "square up", "stripe",
        ),

        // Last of all, because it says only that a card was used. It is
        // spending — the bank simply never says on what — and leaving it as
        // nothing at all was worse than saying that much.
        rule(
            "Card spending",
            "contactless payment", "card payment", "chip and pin",
            "debit card payment", "visa purchase", "mastercard purchase", "pos purchase",
        ),
    )

    /**
     * Names too short or too ordinary to look for inside another: only a
     * payment called exactly this, give or take a branch number. "Three" is
     * the phone company; "Three Horseshoes" is a pub.
     */
    private val WHOLE_NAMES = mapOf(
        // Alerts were cut to this once, before 2.17: "Tesco Pay at Pump".
        "pump" to "Fuel",
        "three" to "Mobile", "3 mobile" to "Mobile", "ee" to "Mobile",
        "sky" to "Broadband", "bt" to "Broadband",
        "ovo" to "Energy",
        "premier" to "Groceries", "best one" to "Groceries",
        "northern" to "Public transport", "vue" to "Days out",
        "jd" to "Shopping", "mango" to "Shopping", "gap" to "Shopping",
        "steam" to "Hobbies",
    )

    /** Income is far less varied: a wage, a refund, or interest. */
    private val INCOME_RULES: List<Rule> = listOf(
        // Money coming back out of a saver is not income the household earned,
        // and cash paid in at a counter is not income either. Both are the
        // same words as on the way out; only the direction differs.
        Rule("Savings", PotWords.SAVINGS),
        Rule("Cash", PotWords.CASH),
        rule("Salary", "salary", "wages", "payroll", "pay ref", "bacs credit", "wage"),
        rule("Child benefit", "child benefit", "hmrc chb", "chb "),
        rule(
            "Benefits",
            "dwp", "universal credit", "hmrc", "pension credit", "pip ", "esa ",
            "tax credit", "housing benefit", "carers allowance", "attendance allowance",
        ),
        rule("Pension", "pension", "annuity", "nest pension", "aviva pension"),
        rule("Interest", "interest", "gross int", "credit interest"),
        rule("Refunds", "refund", "reversal", "chargeback", "reimbursement", "rebate"),
        rule("Selling", "vinted", "depop", "gumtree", "facebook mktp", "ebay payout"),
        // Money a person sent: "Bank credit H Payne", "Faster payment from J
        // Smith". Last, so wages, benefits and refunds are named first.
        //
        // And a credit card being paid off, as its own statement words it:
        // "Direct Debit Payment - Thank You". The money came from another of
        // the household's accounts, so it isn't income.
        rule(
            PEOPLE_IN,
            "bank credit", "faster payment from", "faster payment received", "fp from", "payment from",
            "transfer from", "credit from", "received from", "mobile payment from",
            "payment thank you", "payment received thank you", "thank you for your payment", "payment thankyou",
            "card repayment",
        ),
    )

    /** The built-in list's answer alone: no learning, no person check. */
    fun ruleCategory(description: String, type: TransactionType = TransactionType.EXPENSE): String? {
        val text = TransactionFingerprint.tidyPayee(description)
        if (text.isBlank()) return null
        // Short names that mean something only when they're the whole of it.
        if (type != TransactionType.INCOME) {
            WHOLE_NAMES[text.split(' ').filterNot { word -> word.length > 1 && word.all { it.isDigit() } }.joinToString(" ")]
                ?.let { return it }
        }
        // A shop's own bank or card comes before the shop: paying the Tesco
        // Bank card isn't a food shop.
        if (type != TransactionType.INCOME && SHOP_BANK.containsMatchIn(text)) return "Credit & loans"
        val rules = if (type == TransactionType.INCOME) INCOME_RULES else EXPENSE_RULES
        return rules.firstOrNull { rule -> rule.keywords.any { matches(text, it) } }?.category
    }

    /**
     * Where money with a person goes, either way: "Transfers & payments", a
     * transfer category that spending and income totals leave out.
     */
    const val PEOPLE_IN = "Transfers & payments"

    /** PayPal, Revolut, card readers: spending through an app. */
    const val PAYMENT_APPS = "Payment apps"

    /**
     * True when [description] is money sent to or from a person by name —
     * not a shop, a bill or a company. Money in only needs the name; money
     * out also needs the bank's wording for a transfer, as a card payment to
     * a sole trader carries a name too.
     */
    fun isMoneyWithAPerson(description: String, type: TransactionType): Boolean {
        // "Money in", for an alert that named nobody, isn't somebody's name.
        if (TransactionFingerprint.tidyPayee(description) in NAMELESS) return false
        if (!PayeeNames.isPersonName(PayeeNames.of(description))) return false
        // Pay comes by Bank Giro Credit or says it's pay: "BGC ACME HEALTH"
        // is an employer with a two-word name, not a person sending money.
        if (type == TransactionType.INCOME && PAY_HINT.containsMatchIn(description.lowercase())) return false
        return type == TransactionType.INCOME || PayeeNames.looksLikeAPerson(description)
    }

    private val SHOP_BANK = Regex("""\b(tesco|sainsburys|sainsbury s|m and s|john lewis) (bank|finance|credit card)\b""")

    private val PAY_HINT = Regex("""\b(bgc|bank giro|salary|salaries|wages?|payroll|pay ref|pension)\b""")

    /**
     * How much of a remembered merchant must match before a prefix counts.
     * Short prefixes would let "bp" claim "bpost" and similar.
     */
    private const val MIN_LEARNED_PREFIX = 6
}
