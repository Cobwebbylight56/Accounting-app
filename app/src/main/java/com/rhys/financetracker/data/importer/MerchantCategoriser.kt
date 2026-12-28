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
    const val RULES_VERSION = 8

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
    private fun matches(text: Tidied, keyword: Keyword): Boolean {
        if (keyword.spaced in text.padded) return true
        // Banks truncate to the width of the column: "SAMSUNGFINAN",
        // "NCC COLLECTI", "DWR CYMRU WE". A word long enough to be
        // distinctive, which is where the keyword starts once the spaces come
        // out of both, is that same payee cut short.
        return text.longWords.any { word ->
            keyword.squashed.length > word.length &&
                // A word that merely equals the first word of a phrase is not
                // a truncation of it. Without this "SAINSBURYS" was read as a
                // cut-off "sainsburys petrol" and the weekly shop was filed
                // under fuel. A real truncation runs past the space.
                (keyword.oneWord || word.length > keyword.firstLength) &&
                keyword.squashed.startsWith(word)
        }
    }

    /** A keyword with what [matches] needs of it, worked out once: there are over two thousand. */
    private class Keyword(val text: String) {
        val spaced = " $text"
        val squashed = text.replace(" ", "")
        val oneWord = ' ' !in text
        val firstLength = text.substringBefore(' ').length
    }

    /** A tidied description, likewise. */
    private class Tidied(text: String) {
        val padded = " $text "
        val longWords = text.split(' ').filter { it.length >= MIN_TRUNCATED }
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
    private class Rule(val category: String, words: List<String>) {
        val keywords = words.map { Keyword(it) }
    }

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
        rule("Repairs", "victoria plum", "victoriaplum"), // "plum " is a savings app
        // Said in full, as "hargreaves" alone may be somebody's name.
        rule("Savings", "hargreaves lans", "raisin uk"),
        Rule("Savings", PotWords.SAVINGS),
        Rule("Cash", PotWords.CASH),

        // -- specific cases that must beat the general ones below ----------
        rule("Mobile", "tesco mobile", "sky mobile", "asda mobile"),
        rule("Takeaways", "uber eats", "ubereats"),
        rule("Energy", "shell energy", "sainsbury energy"),

        // Each carries the name of something a rule below would take first.
        rule(
            "Energy",
            "co op energy", "cooperative energy",
        ),
        rule(
            "Pet insurance",
            "pet insurance", "tesco bank pet",
        ),
        rule(
            "Car insurance",
            "car insurance", "tesco insurance", "sainsburys car ins",
        ),
        rule(
            "Home insurance",
            "home insurance",
        ),
        rule(
            "Insurance",
            "travel insurance", "asda money", "post office insurance", "sky protect",
        ),
        rule(
            "Pharmacy",
            "tesco pharmacy", "asda pharmacy", "morrisons pharmacy", "superdrug pharmacy",
        ),
        rule(
            "Coffee & snacks",
            "tesco cafe", "asda cafe", "morrisons cafe", "sainsburys cafe", "m and s cafe", "ikea food",
            "ikea restaurant",
        ),
        rule(
            "Holidays",
            "costa cruise", "icelandair", "travel money", "hotels com", "holiday inn",
        ),
        rule(
            "Eating out",
            "black horse inn", "revolution bar", "revolutions bar", "o2 academy bar",
        ),
        rule(
            "Entertainment",
            "admiral casino", "admiral slots",
        ),
        rule(
            "Household",
            "smol products", "smol ltd", "who gives a crap",
        ),
        rule(
            "Shopping",
            "gymshark", "disney store", "shopdisney",
        ),
        rule(
            "Pets",
            "zooplus",
        ),
        rule(
            "Children",
            "stagecoach performing", "stagecoach theatre", "stagecoach school",
        ),
        rule(
            "Electronics",
            "google store",
        ),
        rule(
            "Transport",
            "rent a car", "rentacar", "car rental", "car hire", "van hire", "van rental", "congestion charge",
            "congestion chg",
        ),

        // Fuel before groceries: the supermarkets' forecourts carry their
        // names. "TESCO PFS" is a petrol filling station and "TESCO PAY AT
        // PUMP" is the same pump paid for at the pump; both were the weekly
        // shop while Groceries came first.
        rule(
            "Fuel",
            "pfs", "pay at pump", "petrol", "filling station", "service station", "fuel",
            // Ended: "shell" was taking everyone called Shelley.
            "shell ", "shell uk", "bp ", "esso", "texaco", "gulf", "murco", "applegreen", "jet ",
            "eg on the move", "euro garages", "rontec", "mfg ", "motor fuel",
            "instavolt", "gridserve", "pod point",
            "costco gas", "harvest energy", "maxol", "gleaner", "circle k", "valero", "total energies",
            "tesla super", "osprey ch", "ionity", "fastned", "chargeplace", "chargepoint", "charge point",
            "genie point", "geniepoint", "mer ev", "be ev ", "evyve", "connected kerb", "raw charging",
            "ev charging", "supercharger", "pay at the pump",
        ),

        // Not food, though they carry a supermarket's name: Asda's homeware
        // and clothes, Tesco's and Sainsbury's clothes, Argos inside
        // Sainsbury's.
        rule(
            "Shopping",
            "asda living", "george at asda", "george asda", "george com", "tesco f and f",
            "f and f clothing", "tu clothing", "sainsburys argos", "argos",
            "asda george",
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
            "one stop", "mccolls", "rs mccoll", "martin mccoll", "londis", "premier store", "food warehouse",
            "grocer", "butcher", "greengrocer", "milk and more", "milkman",
            "butchers", "nisa local", "nisa extra", "wm morrison", "w morrison", "morrison store", "scotmid",
            "jempsons", "fultons foods", "cook trading", "planet organic", "lifestyle express", "bestway",
            "centra ", "eurospar", "mace stores", "h mart", "wing yip", "oseyo", "abel and cole", "riverford",
            "oddbox", "mindful chef", "simply cook", "simplycook", "graze com", "huel ", "getir", "gopuff",
            "majestic wine", "naked wines", "laithwaites", "virgin wines", "bargain booze", "wine rack",
            "approved food", "muscle food", "musclefood", "blakemore ret", "keystore", "modern milkman",
            "beer52", "daylesford",
        ),

        // -- eating out, takeaways, and coffee on the go --------------------
        //
        // Three apart, because "Eating out" holding the Friday takeaway, the
        // morning coffee and a meal out together said nothing about any of
        // them. Coffee and takeaways first: "pizza" and "cafe" are left to a
        // meal out.
        rule(
            "Coffee & snacks",
            "costa ", "starbucks", "caffe nero", "greggs", "pret a manger", "pret ", "coffee", "tim hortons",
            "krispy kreme", "bakery", "cafe", "subway", "gails ", "food to go", "millies cookies",
            "costa coffee", "cooplands", "poundbakery", "sayers the baker", "wenzels", "cornwall pasty",
            "boston tea party", "dunkin ", "dunkin donut", "creams dessert", "kaspas", "baskin robbins",
            "ben and jerry", "mr whippy", "bubbleology", "mooboo", "joe and the juice", "benugo", "ssp uk",
            "upper crust", "selecta ", "nayax",
        ),
        rule(
            "Takeaways",
            "deliveroo", "just eat", "justeat", "domino", "papa john", "takeaway", "chippy",
            "chip shop", "fish bar", "kebab", "mcdonalds", "mcdonald s ", "kfc", "burger king", "taco bell",
            "wimpy", "five guys", "popeyes", "wingstop", "slim chickens", "too good to go",
            "foodhub", "food hub", "pepes ", "morleys ", "gdk ", "chopstix", "pizza gogo",
            "pizza hut delivery", "fireaway", "codfather", "harry ramsden", "shake shack", "jollibee",
            "carls jr", "spudulike", "big johns",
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
            "mab retail", "mab ltd", "mitchells and butlers", "vintage inns", "sizzling pub", "ember inns",
            "chef and brewer", "hungry horse", "farmhouse inns", "flaming grill", "stonehouse pizza",
            "crown carver", "carvery", "o neills ", "oneills ", "nicholsons pub", "browns brasserie",
            "walkabout", "revolucion", "be at one", "craft union", "fullers ", "youngs pub", "young and co",
            "s a brain", "brains pub", "shepherd neame", "st austell", "hall and woodhouse", "wadworth",
            "jw lees", "j w lees", "joseph holt", "robinsons brew", "thwaites ", "adnams", "everards ",
            "punch pub", "star pubs", "admiral tavern", "trust inns", "loungers ", "cosy club", "tiny rebel",
            "cookhouse and pub", "whitbread", "the botanist", "turtle bay", "las iguanas", "cote brasserie",
            "carluccios", "strada ", "franco manca", "wahaca", "tortilla", "chipotle", "barburrito", "dishoom",
            "mowgli", "the real greek", "gbk ", "hard rock", "giraffe ", "table table", "banana tree",
            "wasabi ", "the ivy ", "hawksmoor", "benihana", "cosmo all you", "cosmo rest", "zaza bazaar",
            "levy rest", "welcome break", "moto ", "roadchef", "road chef", "extra msa", "tebay serv",
            "westmorland fam", "westmorland ltd",
        ),

        // -- motoring -------------------------------------------------------
        rule(
            "Car insurance",
            "admiral", "hastings direct", "churchill", "direct line", "esure",
            "goskippy", "go skippy", "pc goskippy", "ageas", "swinton", "1st central",
            "one call", "marmalade", "veygo", "by miles", "tempcover", "car insurance",
            "motor insurance", "gladiator", "quotemehappy", "sheilas wheels",
            "churchill ins", "cuvva", "dial direct", "elephant co", "bell insurance", "diamond insurance",
            "hastings ins",
        ),
        rule(
            "MOT & servicing",
            "kwik fit", "halfords", "national tyres", "mot ", "garage", "formula one autocentre",
            "protyre", "tyres", "autocentre", "motor factors", "euro car parts",
            "car parts", "servicing", "bodyshop", "vehicle repair",
            "euromaster", "blackcircles", "black circles", "mr clutch", "autodoc", "mr tyre", "arnold clark",
            "evans halshaw", "clickmechanic", "bookmygarage", "autoglass", "dvsa", "ford service",
        ),
        rule("Road tax", "dvla", "road tax", "vehicle tax", "vehicle licence"),
        rule(
            "Car finance",
            "car finance", "motability", "vehicle finance", "black horse", "moneybarn",
            "advantage finance", "close brothers motor", "blue motor",
            "bmw financial", "bmw finance", "vwfs", "volkswagen fin", "ford credit", "mercedes benz fin",
            "toyota fin", "rci fin", "psa finance", "stellantis fin", "hyundai cap", "santander consumer",
            "motonovo", "zuto", "car loan",
        ),
        rule("Parking", "ringgo", "justpark", "q park", "apcoa", "paybyphone", "parkingeye", "ncp ", "car park", "parking",
            "saba ", "euro car parks", "mipermit", "yourparkingspace", "citipark", "indigo park", "phone and pay", "flowbird", "carpark", "car pk"),
        rule("Breakdown cover", "the aa", "aa membership", "rac ", "green flag", "breakdown"),
        rule(
            "Public transport",
            "trainline", "national rail", "tfl", "oyster", "stagecoach", "arriva",
            "first bus", "lner", "avanti", "northern rail", "transport for london", "scotrail",
            "transpennine", "merseyrail", "great western rail",
            "gwr ", "swr ", "emr ", "crosscountry", "cross country tr", "east midlands rail",
            "southeastern rail", "southern rail", "thameslink", "greater anglia", "great northern",
            "south western rail", "c2c ", "chiltern rail", "west midlands tr", "london northwestern",
            "transport for wales", "tfw ", "northern trains", "hull trains", "grand central rail",
            "gatwick express", "heathrow express", "eurostar", "trainsplit", "trainpal", "railcard",
            "rail ticket", "firstgroup", "first cymru", "newport bus", "cardiff bus", "go ahead",
            "go north east", "lothian bus", "nx bus", "megabus", "flixbus", "transdev", "metrolink",
            "nexus metro", "translink", "citymapper", "travelcard", "travel card",
        ),
        rule("Taxis", "uber", "bolt ", "taxi", "cabs ", "addison lee", "free now", "freenow", "veezu", "gett ", "a2b cars", "private hire", "minicab"),
        rule(
            "Transport",
            "lime ride", "limeride", "voi scooter", "voi technology", "tier mobility", "dott ",
            "santander cycles", "nextbikes", "nextbike", "zipcar", "enterprise rent", "enterprise car",
            "hertz ", "europcar", "avis ", "avis budget", "sixt ", "thrifty car", "turo ", "dart charge",
            "dartford cross", "dartcharge", "m6 toll", "toll ", "clean air zone", "mersey gateway",
            "merseyflow", "tyne tunnel",
        ),

        // -- home and bills -------------------------------------------------
        // Before the council: "TV LICENSING" is nobody's council tax.
        rule("TV licence", "tv licence", "tv licensing", "tvlicensing", "tv licence direct debit"),
        rule("Council tax", "council tax", "council", "ncc collect", "cbc collect",
            "borough of", "lb of", "ctax", "c tax ", "mbc "),
        rule(
            "Energy",
            "octopus energy", "british gas", "e on", "eon ", "edf", "ovo energy", "scottishpower",
            "utility warehouse", "utilitywarehouse", "utility wareh",
            "scottish power", "bulb", "utilita", "sse ", "npower",
            "so energy", "outfox", "good energy", "ecotricity", "boost power", "rabbit energy", "fuse energy",
            "power ni", "firmus", "electric ireland", "paypoint elec", "paypoint gas", "certas",
            "ev dot energy", "e gas and electric",
        ),
        rule("Gas", "calor gas", "flogas"),
        rule(
            "Water",
            "severn trent", "thames water", "united utilities", "anglian water",
            "yorkshire water", "welsh water", "dwr cymru", "wessex water",
            "southern water", "northumbrian", "water plc", "hafren",
            "south west water", "south east water", "southeast water", "bristol water", "affinity water",
            "south staffs", "cambridge water", "portsmouth water", "ses water", "essex and suffolk",
            "scottish water", "sutton and east surrey", "castle water", "water ltd", "water services",
        ),
        rule(
            "Broadband",
            "virgin media", "plusnet", "talktalk", "hyperoptic", "community fibre",
            "broadband", "bt group", "bt plc", "openreach",
            "sky digital", "sky uk", "sky subscr", "sky tv", "british telecom", "zen internet", "kcom",
            "gigaclear", "youfibre", "you fibre", "cuckoo internet", "ogi ltd", "toob ", "cityfibre", "fibre",
        ),
        rule(
            "Mobile",
            "vodafone", "giffgaff", "lebara", "lycamobile", "id mobile", "o2 ",
            // Not "mobile" on its own: banks write "MOBILE PAYMENT" for a
            // transfer made in their app, which made those phone bills.
            "three uk", "ee limited", "ee ltd", "mobile phone", "smarty", "voxi",
            "talkmobile", "vectone", "phone bill", "airtime",
            "telefonica", "t mobile", "h3g", "three co uk", "three mobile", "hutchison 3g", "idmobile",
            "spusu", "1pmobile", "1p mobile", "honest mobile", "airalo", "fonehouse", "carphone",
            "mobiles co uk",
        ),
        rule("Mortgage", "mortgage", "halifax mtg", "nationwide mtg"),
        rule("Rent", "rent ", "letting", "lettings", "landlord", "housing assoc",
            "openrent", "clarion housing", "l and q ", "sanctuary hous", "peabody trust", "peabody hous", "city homes", "housing"),
        rule(
            "Repairs",
            "screwfix", "toolstation", "plumber", "electrician", "builder",
            "joiner", "roofer", "handyman", "locksmith", "boiler", "gas safe",
            "travis perkins", "jewson", "selco", "buildbase", "diy",
            "victorian plumb", "wolseley", "city plumbing", "plumb cent", "plumbing", "topps tiles",
            "tile giant", "dulux", "brewers dec", "howdens ", "eurocell", "hss hire", "machine mart",
            "toolstop", "checkatrade", "mybuilder", "locks ", "rentokil", "homeserve", "bradfords build",
            "huws gray", "building supplies", "mkm build",
        ),
        rule(
            "Home",
            "dunelm", "the range home", "furniture", "carpetright", "sofology", "dfs ",
            "oak furniture", "bensons for beds", "dreams ltd", "garden centre",
            "homeware",
            "scs ", "sofa com", "made com", "habitat", "bensons", "dreams beds", "silentnight",
            "emma mattress", "eve sleep", "simba sleep", "mattress", "carpet", "hillarys", "blinds",
            "lakeland", "procook", "le creuset", "white company", "zara home", "sharps bed", "wren kitchen",
            "magnet kitchen", "benchmarx", "robert dyas", "laura ashley", "dobbies", "notcutts", "wyevale",
            "garden cent", "klondyke", "crocus co", "thompson and morgan", "patch plants", "suttons seeds",
            "leekes", "safestore", "big yellow", "self storage", "furnishing", "flooring",
        ),

        // -- insurance ------------------------------------------------------
        rule("Home insurance", "home insurance", "buildings insurance", "contents insurance",
            "policy expert", "urban jungle"),
        rule("Life insurance", "life insurance", "life cover", "beagle street", "sunlife", "royal london", "scottish widows", "aegon", "vitality"),
        rule("Pet insurance", "petplan", "pet insurance", "animal friends", "bought by many", "manypets",
            "waggel", "agria", "everypaw", "napo ltd", "napo limited"),
        rule("Insurance", "aviva", "axa", "legal and general", "lv ", "insurance", "insure", "assurance",
            "more than ins", "more th n", "allianz", "rsa ins", "nfu mutual", "zurich", "saga ", "hiscox", "endsleigh", "covea",
            "prudential", "compare the market", "comparethemarket", "domestic and general", "staysure", "asurion"),

        // -- subscriptions and entertainment --------------------------------
        rule(
            "Subscriptions",
            "netflix", "spotify", "disney", "amazon prime", "prime video", "apple com bill",
            "itunes", "google play", "youtube", "audible", "xbox", "playstation",
            "openai", "nintendo", "patreon", "dropbox", "adobe", "microsoft", "now tv",
            "nowtv", "now entertainment", "now sports", "now cinema", "paramount", "google", "amznprime",
            "amazon video", "amazon music", "amazon kids", "kindle ", "deezer", "tidal ", "discovery plus",
            "discoveryplus", "discovery", "britbox", "itvx", "crunchyroll", "mubi ", "dazn", "tnt sports",
            "viaplay", "hayu", "chatgpt", "claude ai", "anthropic", "midjourney", "canva ", "msft", "icloud",
            "nordvpn", "expressvpn", "norton ap", "nortonlifelock", "mcafee", "1password", "linkedin",
            "tinder ", "match com", "23andme", "plenty of fish", "ancestry", "findmypast", "headspace",
            "calm com", "strava", "zwift", "peloton", "fitbit", "duolingo", "the guardian", "guardian news",
            "the times", "times newspaper", "telegraph media", "financial times", "the economist", "readly",
            "magazine ", "magazines", "substack", "onlyfans", "twitch ", "twitchinter", "discord", "roblox",
            "hp instant ink", "instant ink", "dollar shave", "gillette", "glossybox", "birchbox",
        ),
        rule(
            "Entertainment",
            "bet365", "paddy power", "sky bet", "skybet", "sky vegas", "william hill", "ladbrokes",
            "coral racing", "coral co", "gala coral", "betfred", "betfair", "betway", "betting ", "tombola",
            "bingo", "casino", "lottery", "lotto ", "camelot", "omaze", "bookmaker",
        ),
        rule(
            "Days out",
            "odeon", "vue cinema", "cineworld", "cinema", "national trust", "english heritage",
            "alton towers", "zoo ", "zoological", "theme park", "theatre",
            "bowling", "hollywood bowl", "tenpin", "trampoline", "escape room", "laser quest",
            "golf", "museum", "aquarium", "sea life", "legoland", "thorpe park", "chessington",
            "drayton manor", "paultons", "merlin", "ticketmaster", "see tickets", "eventbrite",
            "skiddle", "festival", "concert", "arena", "stadium", "soft play", "funfair",
            "safari", "farm park", "go ape", "paintball", "karting", "arcade", "showcase",
            "everyman", "picturehouse", "empire cinema", "ice rink", "climbing", "splash",
            "water park", "adventure", "attraction", "tickets",
            "vue ent", "vue bsl", "curzon", "blackpool pleasure", "blackpool tower", "pleasure beach",
            "pleasure park", "flamingo land", "folly farm", "gullivers", "peppa pig world",
            "lightwater valley", "fantasy island", "longleat", "warner bros studio", "wb studio",
            "studio tour", "madame tussauds", "london eye", "london dungeon", "tower of london",
            "historic royal pal", "royal collection", "cadw ", "historic scot", "historic env", "rhs ",
            "kew gardens", "eden project", "warwick castle", "the deep ", "topgolf", "flip out",
            "oxygen freejump", "gravity active", "jump in ", "inflata nation", "superbowl uk", "lane7",
            "boom battle", "flight club", "puttshack", "clip n climb", "wacky warehouse", "laserzone", "axs ",
            "dice fm", "ticketsource", "feverup", "stubhub", "viagogo", "live nation", "todaytix",
            "millennium centre", "wru ", "city fc", "united fc", "town fc", "manchester united", "arsenal",
            "racecourse", "jockey club", "kidzania", "kidspace", "wildlife park", "bowlplex",
        ),

        // -- hobbies --------------------------------------------------------
        rule(
            "Hobbies",
            "hobbycraft", "games workshop", "warhammer", "angling", "fishing", "tackle",
            "model zone", "model shop", "crafts", "wool shop", "yarn", "lego store",
            "steam games", "steampowered", "guitar", "music shop", "hobby",
            "steamgames", "steam purchase", "epic games", "electronic arts", "ea origin", "ea sports",
            "blizzard ent", "supercell", "mojang", "riot games", "humblebundle", "fanatical", "element games",
            "wayland games", "forbidden planet", "magic madhouse", "pokemon", "hornby", "lovecrafts",
            "knitting", "evans cycles", "wiggle ", "chain reaction", "tredz", "gear4music", "andertons",
            "pmt music", "jacksons art", "cass art", "spond", "pitchero", "loveadmin", "clubspark",
        ),

        // -- shopping -------------------------------------------------------
        rule(
            "Electronics",
            "currys", "apple store", "samsung shop", "cex ", "ao com", "ao retail", "richer sounds",
            "box com", "scan computers", "overclockers",
            "pc world", "apple online", "apple com uk", "appliances direct", "marks electrical", "hughes elec",
            "euronics", "ebuyer", "ccl comp", "novatech", "music magpie", "musicmagpie", "back market",
            "backmarket", "envirofone", "samsung elec", "jessops ", "wex photo", "laptops direct", "maplin",
            "ismash", "ring com", "dyson ", "sonos ", "cartridge people", "garmin",
        ),
        rule(
            "Shopping",
            "amazon", "argos", "ikea", "b and q", "wickes", "homebase", "dunelm",
            "primark", "asos", "tk maxx", "sports direct", "john lewis",
            "very co uk", "shein", "temu", "ebay", "etsy", "wilko", "poundland",
            "home bargains", "b and m", "the range", "next retail", "matalan",
            // the high street
            "h and m", "zara ", "new look", "river island", "jd sports", "footlocker",
            "foot locker", "next ", "tkmaxx", "the works", "smyths", "the entertainer",
            "hobbycraft", "waterstones", "whsmith", "wh smith", "superdry", "clarks ", "schuh",
            "deichmann", "mountain warehouse", "go outdoors", "decathlon", "hmv",
            "game ", "lush ", "the fragrance shop", "the perfume shop", "savers ", "pandora",
            "h samuel", "ernest jones", "claires", "accessorize", "fat face", "fatface",
            "joules ", "white stuff", "primark", "b and m bargains", "poundstretcher",
            "the card shop",
            // websites
            "amzn", "amazon co uk", "amazon eu", "amazon marketplace", "aliexpress",
            "zalando", "boohoo", "pretty little thing", "prettylittlething", "wish com",
            "uniqlo", "tgjones", "tg jones", "flying tiger", "vinted", "timpson",
            "littlewoods", "jd williams", "simply be", "studio retail", "notonthehighstreet",
            "bargain max", "onbuy", "wayfair", "lookfantastic", "cult beauty",
            "topshop", "burton menswear", "dorothy perkins", "peacocks ", "bonmarche", "select fashion",
            "quiz cloth", "pep and co", "monsoon", "phase eight", "hobbs ", "reiss ", "jack wills",
            "hollister", "abercrombie and", "american eagle", "urban outfit", "flannels", "house of fraser",
            "selfridges ", "harrods", "harvey nichols", "liberty london", "fenwick ", "debenhams", "beales ",
            "boden ", "seasalt", "crew clothing", "barbour", "nike ", "adidas", "under armour", "lululemon",
            "sweaty betty", "office shoes", "shoe zone", "shoezone", "dune london", "kurt geiger", "skechers",
            "dr martens", "crocs", "brantano", "millets", "blacks outdoor", "cotswold outdoor", "trespass",
            "regatta", "weird fish", "victorias secret", "boux avenue", "bravissimo", "missguided",
            "i saw it first", "in the style", "nasty gal", "oh polly", "tiktok shop", "depop", "freemans ",
            "kaleidoscope", "grattan ", "jacamo", "j d williams", "qvc", "ideal world", "menkind", "firebox",
            "prezzybox", "not on the high", "oliver bonas", "sostrene", "paperchase", "ryman", "w h smith",
            "sneakers", "søstrene", "blackwells ", "foyles ", "world of books", "toys r us", "build a bear",
            "cash converters", "cash generator", "tj morris", "t j morris", "poundworld", "one below",
            "miniso", "sephora", "space nk", "body shop", "mac cosmetics", "beauty bay", "charlotte tilbury",
            "avon cosmetics", "lovehoney", "vpz", "evapo", "totally wicked", "f hinds", "warren james",
            "ted baker", "ann summers", "lego ", "beaverbrooks", "goldsmiths ", "swarovski", "mothercare",
            "jojo maman", "kiddicare", "mamas and papas", "evri", "royal mail", "parcelforce", "inpost",
            "snappy snaps", "max spielmann", "photobox", "snapfish", "vistaprint", "gumtree",
            "bicester village", "wowcher", "groupon", "shopify",
        ),

        // -- health, pets, children ------------------------------------------
        rule("Pharmacy", "pharmacy", "chemist", "pharmacist", "pharmacy2u", "lloydspharmacy",
            "day lewis", "jhoots", "prescription", "nhsbsa", "nhs bsa"),
        rule(
            "Dentist & opticians",
            "dentist", "dental", "orthodont", "specsavers", "vision express", "optician", "optical",
            "mydentist", "smile direct", "denplan", "glasses direct", "feel good contacts", "lenstore",
            "scrivens",
        ),
        rule("Health", "boots", "superdrug", "holland and barrett", "bupa", "nuffield",
            "simplyhealth", "simply health", "westfield health", "bhsf", "health shield", "benenden", "wpa ", "spire health", "babylon health",
            "randox", "amplifon", "slimming world", "weight watchers", "ww com", "university hosp", "univ hosp"),
        rule(
            "Hair & beauty",
            "hairdresser", "barber", "hair salon", "hair studio", "nail bar", "beauty salon",
            "brow bar", "toni and guy", "rush hair",
            "barbers", "supercuts", "regis salon", "treatwell", "fresha", "booksy", "sally beauty",
            "capital hair",
        ),
        rule("Vets", "veterinary", "vets", "vet surgery", "medivet", "companion care", "cvs vet", "pdsa"),
        rule("Pets", "pets at home", "jollyes", "pet shop", "pet supplies",
            "petshop", "petwise", "aquatics", "tails com", "butternut box", "lilys kitchen", "bella and duke", "pet food", "viovet",
            "animed", "just for pets", "pets corner", "rover com"),
        rule("Childcare", "nursery", "childcare", "playgroup", "childminder", "after school",
            "busy bees", "bright horizons", "famly", "kiddivouchers", "pre school", "preschool"),
        rule("School", "school", "college fees", "uniform", "parentpay", "school meals",
            "parentmail", "pmx ", "scopay", "arbor education", "wisepay", "mcas ", "squid card", "bromcom", "tucasi", "tempest photo", "trutex"),
        rule(
            "Children",
            "scouts ", "scout group", "scout assoc", "girlguiding", "girl guid", "water babies",
            "puddle ducks", "tumble tots", "classforkids", "class4kids", "little kickers", "bookwhen",
        ),
        rule(
            "Education",
            "open university", "udemy", "coursera", "university", "coleg ", "skillshare", "kumon",
            "pearson vue",
        ),
        rule(
            "Fitness",
            "puregym", "the gym group", "david lloyd", "nuffield health", "gym",
            "leisure centre", "swimming", "everyone active", "better uk", "myprotein",
            "pure gym", "the gym ltd", "anytime fitness", "jd gyms", "snap fitness", "virgin active",
            "bannatyne", "better gll", "gll ", "freedom leisure", "newport live", "parkwood leisure",
            "places leisure", "f45", "classpass", "les mills", "swim england", "bulk powders",
        ),
        rule(
            "Charity",
            "save the children", "cancer research", "oxfam", "barnardos", "rspca",
            "british red cross", "macmillan", "air ambulance", "justgiving", "charity",
            "red cross", "blue cross", "just giving", "dogs trust", "cats protection", "heart foundation",
            "bhf ", "age uk", "sue ryder", "marie curie", "salvation army", "unicef", "wateraid",
            "comic relief", "children in need", "crisis uk", "great ormond", "nspcc", "rnli", "rspb", "wwf ",
            "woodland trust", "wildlife trust", "tenovus", "hospice", "ty hafan", "ymca", "gofundme",
            "enthuse", "trussell trust", "christian aid", "islamic relief", "british legion",
        ),
        rule(
            "Holidays",
            "ryanair", "easyjet", "jet2", "tui ", "booking com", "airbnb", "expedia",
            "hotels com", "premier inn", "travelodge", "haven holidays", "center parcs",
            "national express", "eurotunnel", "brittany ferries", "airport",
            "butlins", "pontins", "parkdean", "centerparcs", "hoseasons", "bluestone wales", "forest holidays",
            "away resorts", "sykes cott", "vrbo", "trivago", "agoda", "lastminute", "on the beach",
            "first choice", "trailfinders", "nat express", "loveholidays", "wizz air", "wizzair", "loganair",
            "aer lingus", "klm ", "lufthansa", "emirates", "virgin atlantic", "p and o ", "stena line", "dfds",
            "wightlink", "red funnel", "caledonian mac", "calmac", "le shuttle", "royal caribbean", "hilton ",
            "marriott", "ibis ", "novotel", "mercure", "best western", "radisson", "yha ", "pitchup",
            "passport off", "eurochange",
        ),
        rule("Gifts", "moonpig", "card factory", "clintons", "funky pigeon", "interflora",
            "scribbler", "cards direct", "cardzone", "thortful", "bloom and wild", "bunches co", "prestige flowers", "florist", "eflorist",
            "experience days", "buyagift", "red letter days", "hotel chocolat", "thorntons "),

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
            "paypal pay in", "american express", "amex", "mbna", "newday", "lendable", "oakbrook",
            "avant credit", "snap finance", "creation fin", "creation co", "creation consumer", "lowell fin",
            "lowell port", "cabot fin", "pra group", "stepchange", "ikano", "retail finance",
        ),

        // -- what the name says it is ----------------------------------------
        //
        // The Red Lion, Cwmbran Butchers, Glamour Nails: no list will ever name
        // them all, but the name says what they are. Last of the shops, so every
        // brand above has had its say, and ended with a space wherever the word
        // starts a surname: "bar " must not be Amy Barr, nor "inn " Ben Innes.
        rule(
            "Coffee & snacks",
            "sandwich", "tea room", "tearoom", "tea shop", "deli ", "delicatessen", "patisserie", "pasty",
            "pasties", "bakers ", "bakehouse", "bread shed", "doughnut", "donut", "dessert", "ice cream",
            "gelato", "gelateria", "bagel", "vending", "milkshake", "waffle", "snack", "kiosk", "juice",
            "espresso", "sweet shop", "creperie", "bubble tea",
        ),
        rule(
            "Eating out",
            "bar ", "bars ", "inn ", "inns ", "pubs ", "taverna", "taproom", "tap room", "tap house", "brewery",
            "brewing ", "micropub", "alehouse", "ale house", "brasserie", "steakhouse", "steak house", "tapas",
            "tandoori", "balti ", "bengal", "spice ", "sushi", "ramen ", "bbq", "buffet ", "burger ",
            "burgers", "eatery", "trattoria", "ristorante", "street food", "dining ", "cocktail", "nightclub",
            "night club", "social club", "sports and social", "working mens", "mens club", "lounge ",
            "taste of", "rfc ",
        ),
        rule(
            "Takeaways",
            "chicken", "fish and chip", "fryer", "wok ", "doner ", "peri peri", "piri piri", "shawarma",
            "burger van", "burger bar",
        ),
        rule(
            "Groceries",
            "supermarket", "mini market", "minimarket", "mini mart", "food store", "foodstore", "convenience",
            "newsagent", "news ", "off licence", "off license", "wine ", "wines ", "cash and carry",
            "farm shop", "fruit and veg", "fishmonger", "sklep", "corner shop", "superstore", "foods ",
            "tobacco",
        ),
        rule(
            "Hair & beauty",
            "hair ", "hair and", "hair by", "hair studio", "hairdress", "salon ", "salons ", "nails ",
            "beauty ", "tanning", "sun centre", "tattoo", "lashes", "brows ", "waxing", "aesthetics",
            "piercing", "day spa", "massage",
        ),
        rule(
            "Pets",
            "dog groom", "pet groom", "kennels ", "cattery", "dog walk", "doggy", "tropical fish", "pet ",
            "pets ",
        ),
        rule(
            "MOT & servicing",
            "motors ", "autos ", "auto repair", "car repair", "car wash", "carwash", "valeting", "mechanic",
            "exhaust", "windscreen", "tyre ", "autocare",
        ),
        rule(
            "Holidays",
            "hotel ", "hotels ", "hostel ", "guest house", "guesthouse", "holiday", "holidays", "holiday park",
            "caravan ", "caravans", "caravanning", "campsite", "camping", "cottages ", "lodges ", "resort",
            "airways", "airlines", "air lines", "travel ", "cruises", "ferries", "ferry ",
        ),
        rule(
            "Fitness",
            "fitness", "crossfit", "yoga", "pilates", "boxing", "martial arts", "karate", "leisure ",
            "health club",
        ),
        rule(
            "Days out",
            "football club", "cricket club", "afc ", "fc ", "play centre", "playcentre", "gallery",
            "exhibition", "caves ", "heritage",
        ),
        rule(
            "Public transport",
            "railway", "trains ", "rail ", "buses", "bus ", "coaches ", "tram ",
        ),
        rule(
            "Electronics",
            "computers", "electronics", "phone repair", "phones ", "electrical",
        ),
        rule(
            "Shopping",
            "clothing", "fashion", "boutique", "menswear", "shoes ", "footwear", "jeweller", "toys ",
            "toy shop", "bookshop", "book shop", "books ltd", "bookstore", "cosmetics", "vape", "vapour",
            "department store", "outlet", "car boot",
        ),
        rule(
            "Gifts",
            "gift shop", "gifts ", "flower shop", "flowers by", "flowers ltd", "balloon",
        ),
        rule(
            "Home",
            "interiors", "curtains", "mattresses", "kitchens ", "bedrooms ", "nurseries",
        ),
        rule(
            "Repairs",
            "heating", "timber ", "tiles", "hardware", "scaffold", "glazing", "tool hire", "plant hire",
            "skip hire", "drainage", "roofing", "carpentry",
        ),
        rule(
            "Hobbies",
            "cycles ", "bikes ", "bike shop", "haberdash", "fabrics", "art supplies", "games ", "comics",
            "vinyl", "equestrian", "wool ", "craft ", "dance ",
        ),
        rule(
            "Children",
            "kids ", "children", "toddler", "baby ",
        ),
        rule(
            "Childcare",
            "day care", "daycare", "creche", "montessori", "kindergarten",
        ),
        rule(
            "School",
            "academy ",
        ),
        rule(
            "Charity",
            "foundation ", "food bank", "foodbank", "church of", "parish", "baptist ", "methodist",
        ),
        rule(
            "Health",
            "surgery ", "clinic", "hospital", "medical", "healthcare", "health centre", "health board",
            "podiatr", "chiropod", "acupunct", "hearing", "nhs ",
        ),
        rule(
            "Energy",
            "energy ", "electricity",
        ),
        rule(
            "People & services",
            "dry clean", "launderette", "laundrette", "laundry", "ironing", "solicitor", "accountant",
            "photography",
        ),
        rule(
            "Credit & loans",
            "finance ",
        ),
        // Pubs by the commonest names, after anything that says otherwise: the Royal
        // Oak Surgery. Not "cross keys", a village in Gwent.
        rule(
            "Eating out",
            "red lion", "royal oak", "white hart", "windsor castle", "white horse", "kings head",
            "queens head", "rose and crown", "coach and horses", "fox and hounds", "hare and hounds",
            "horse and jockey", "dog and duck", "horseshoes", "prince of wales", "duke of ", "lord nelson",
            "marquess of", "marquis of", "blue bell", "green man ", "green dragon", "golden lion",
            "white swan", "black swan", "black bull", "rising sun", "pump house", "the crown ", "the swan ",
            "the plough ", "the bell ", "the wheatsheaf", "the george ", "the ship ", "the anchor ",
            "the fox ", "the oak ", "head of steam",
        ),

        // -- payment apps: mostly shopping, sometimes a person ---------------
        // Spending, not a transfer: most of what goes through PayPal or a card
        // reader is buying something. Money plainly to a person is caught
        // below, after every rule has had its say.
        rule(
            PAYMENT_APPS,
            // Ended: "revolut" was taking the Revolution bars.
            "paypal", "revolut ", "wise ", "transferwise", "western union", "moneygram",
            "gocardless", "sumup", "izettle", "square up", "stripe",
            "zettle ", "teya ", "lopay", "mypos", "dojo ",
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
        "h3g" to "Mobile",
        "mcdonald" to "Takeaways",
        "haven" to "Holidays",
        "size" to "Shopping", "studio" to "Shopping", "tiger" to "Shopping", "office" to "Shopping", "puma" to "Shopping", "next" to "Shopping",
        "blizzard" to "Hobbies",
        "abercrombie" to "Shopping", "wob" to "Shopping",
        "dreams" to "Home",
        "now" to "Subscriptions", "calm" to "Subscriptions", "hinge" to "Subscriptions", "bumble" to "Subscriptions", "norton" to "Subscriptions",
        "coral" to "Entertainment",
        "aqua" to "Credit & loans", "marbles" to "Credit & loans", "creation" to "Credit & loans",
        "scope" to "Charity", "shelter" to "Charity",
        "pho" to "Eating out", "leon" to "Eating out",
        "lumo" to "Public transport", "southeastern" to "Public transport",
        "ogi" to "Broadband", "toob" to "Broadband",
        "fever" to "Days out", "rhs" to "Days out",
        "foxtons" to "Rent",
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

    /**
     * Shops that are just as much somebody's name or initials. In a transfer
     * to a full name — "Faster payment to Zara Khan", "to B M Smith" — they
     * are the person; anywhere else, the shop.
     */
    private val ALSO_NAMES = setOf(
        "zara ", "leon ", "pandora", "bolt ", "costa ", "merlin", "nisa", "curry ", "barber", "butcher", "grill ",
        "wise ", "booker ", "joiner", "gardener", "churchill", "macmillan", "timpson", "hargreaves", "jet ", "arms ",
        "h m ", "m s ", "b m ", "b q ", "plum ", "moto ", "hobbs ", "reiss ", "boden ", "fenwick ", "beales ",
        "hilton ", "marriott", "avis ", "thwaites ", "joseph holt", "jack wills", "william hill", "saga ",
        "dyson ", "barbour", "gillette", "mcafee", "hollister", "hertz ", "valero", "ryman", "hornby", "hiscox", "whitbread",
        "grattan ", "ted baker", "ann summers", "warren james", "robert dyas", "laura ashley", "sue ryder",
        "saba ", "gett ", "turo ", "lakeland", "o neills ", "oneills ",
        "kitchens ", "parish", "ferry ", "holiday", "fryer", "hair ", "wine ", "wines ", "craft ", "dance ", "games ",
        "tyre ", "toll ", "burger ", "doner ", "caves ", "spice ", "timber ",
    )

    private val CARD_WORDS = Regex("""\b(card|contactless|visa|mastercard|direct debit|dd)\b""")

    /** True when [description] is a bank transfer to what could be somebody's full name. */
    private fun sentToAName(description: String): Boolean =
        '&' !in description && PayeeNames.looksLikeAPerson(description) &&
            !CARD_WORDS.containsMatchIn(description.lowercase()) &&
            PayeeNames.of(description).lowercase().split(' ')
                .let { words -> words.size >= 2 && words.none { it in PayeeNames.NOT_A_NAME } }

    /**
     * What a card reader or wallet puts before the shop's own name: "SumUp
     * *Joe's Barbers", "SQ *THE CROWN", "CRV*THREE" (Curve), "TST* ..."
     * (Toast). The shop decides; only when it says nothing does the prefix.
     */
    private val PROCESSOR = Regex(
        """^(?:sumup|sq|zettle|izettle|iz|paypal|pp|crv|sp|tst|gpay|google pay|apple pay|worldpay|wp|dojo|teya|mollie|stripe|lopay|mypos|www) """,
    )

    /** With the star the reader writes, a shop nothing knows is still a shop. */
    private val STARRED = listOf(
        Regex("""^\s*tst\s*\*""", RegexOption.IGNORE_CASE) to "Eating out",
        Regex("""^\s*sp\s*\*""", RegexOption.IGNORE_CASE) to "Shopping",
        Regex("""^\s*(sq|iz|pp|zettle_?|mollie)\s*\*""", RegexOption.IGNORE_CASE) to PAYMENT_APPS,
    )

    /** Left on the end when an alert was cut: "PUMP 3752 from", "THREE GB". */
    private val TRAILING = setOf("from", "with", "at", "on", "to", "gb", "gbr", "uk", "ltd", "limited", "plc", "com", "co")

    private fun wholeName(text: String): String? = WHOLE_NAMES[
        text.split(' ').filterNot { word -> word.length > 1 && word.all { it.isDigit() } }
            .let { words -> words.take(maxOf(1, words.indexOfLast { it !in TRAILING } + 1)) }
            .joinToString(" "),
    ]

    /**
     * The built-in list's answer alone: no learning, no person check.
     *
     * @param toAName the money was sent to a full name, so a shop that is
     *   also a name ([ALSO_NAMES]) doesn't count.
     */
    fun ruleCategory(
        description: String,
        type: TransactionType = TransactionType.EXPENSE,
        toAName: Boolean = sentToAName(description),
    ): String? {
        val text = TransactionFingerprint.tidyPayee(description)
        if (text.isBlank()) return null
        if (type != TransactionType.INCOME) {
            val shop = text.replaceFirst(PROCESSOR, "")
            // Google Pay is only how it was paid; "google" is a subscription.
            if (text.startsWith("google pay ")) return ruleCategory(shop, type, toAName)
            if (shop != text) {
                ruleCategory(shop, type, toAName)?.let { return it }
                STARRED.firstOrNull { (prefix, _) -> prefix.containsMatchIn(description) }?.let { return it.second }
            }
        }
        // Short names that mean something only when they're the whole of it.
        if (type != TransactionType.INCOME) {
            wholeName(text)?.let { return it }
        }
        // A shop's own bank or card comes before the shop: paying the Tesco
        // Bank card isn't a food shop.
        if (type != TransactionType.INCOME && SHOP_BANK.containsMatchIn(text)) return "Credit & loans"
        val rules = if (type == TransactionType.INCOME) INCOME_RULES else EXPENSE_RULES
        val tidied = Tidied(text)
        return rules.firstOrNull { rule ->
            rule.keywords.any { matches(tidied, it) && !(toAName && it.text in ALSO_NAMES) }
        }?.category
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
        if (!PayeeNames.isPersonName(PayeeNames.of(description), toAName = sentToAName(description))) return false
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
