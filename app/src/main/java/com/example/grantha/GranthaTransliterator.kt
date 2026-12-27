package com.example.grantha

import com.example.data.model.GranthaCategory
import com.example.data.model.GranthaClarification
import com.example.data.model.GranthaMatchGroup
import com.example.data.model.GranthaSearchResult

/**
 * Pure Kotlin transliteration, spelling-variant expansion, and smart intent parser
 * for Sanskrit/Telugu/English Grantha search queries.
 * Contains ONLY bibliographic metadata (title, author, subject, commentary names) —
 * NEVER any invented shlokas or verses.
 */
object GranthaTransliterator {

    data class BiblioEntry(
        val canonicalTitle: String,
        val aliases: List<String>,
        val author: String,
        val subject: GranthaCategory,
        val relatedCommentaries: List<String> = emptyList(),
        val isCommentaryOf: String = ""
    )

    data class ParsedQuery(
        val original: String,
        val normalizedLatin: String,
        val searchVariants: List<String>,
        val devanagariVariants: List<String>,
        val teluguVariants: List<String>,
        val matchedEntry: BiblioEntry?,
        val detectedAuthor: String,
        val detectedCategory: GranthaCategory?,
        val wantsCommentary: Boolean,
        val wantsTeluguMeaning: Boolean,
        val wantsSanskritOnly: Boolean,
        val commentaryKeyword: String,
        val understoodSummary: String,
        val clarification: GranthaClarification?
    )

    // Bibliographic metadata only (NO shlokas!) for smart query understanding & grouping
    private val biblioCatalog = listOf(
        BiblioEntry(
            canonicalTitle = "Chandraloka",
            aliases = listOf("chandraloka", "chandralokam", "candraloka", "चन्द्रालोक", "चन्द्रालोकः", "చంద్రాలోకం", "చంద్రాలోక"),
            author = "Jayadeva",
            subject = GranthaCategory.ALANKARA,
            relatedCommentaries = listOf("rudraranjani", "sharadagama", "rama", "prakasha", "prabha", "vimala", "balabodhini", "rakagama")
        ),
        BiblioEntry(
            canonicalTitle = "Rudraranjani",
            aliases = listOf("rudraranjani", "rudra ranjani", "रुद्ररञ्जनी", "రుద్రరంజని"),
            author = "Vaidyanatha",
            subject = GranthaCategory.ALANKARA,
            isCommentaryOf = "chandraloka"
        ),
        BiblioEntry(
            canonicalTitle = "Sharadagama",
            aliases = listOf("sharadagama", "saradagama", "शारदागम", "శారదాగమ"),
            author = "Pradyotana Bhattacharya",
            subject = GranthaCategory.ALANKARA,
            isCommentaryOf = "chandraloka"
        ),
        BiblioEntry(
            canonicalTitle = "Prasannaraghava",
            aliases = listOf("prasannaraghava", "prasanna raghava", "प्रसन्नराघव", "ప్రసన్నరాఘవం"),
            author = "Jayadeva",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Gita Govinda",
            aliases = listOf("gita govinda", "gitagovinda", "गीतगोविन्द", "గీతగోవిందం"),
            author = "Jayadeva",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Kuvalayananda",
            aliases = listOf("kuvalayananda", "कुवलयानन्द", "కువలయానందం"),
            author = "Appayya Dikshita",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Kavyaprakasha",
            aliases = listOf("kavyaprakasha", "kavyaprakasa", "kavya prakasha", "काव्यप्रकाश", "కావ్యప్రకాశం"),
            author = "Mammata",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Sahityadarpana",
            aliases = listOf("sahityadarpana", "sahitya darpana", "साहित्यदर्पण", "సాహిత్యదర్పణం"),
            author = "Vishwanatha Kaviraja",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Kavyadarsa",
            aliases = listOf("kavyadarsa", "kavyadarsha", "काव्यादर्श", "కావ్యాదర్శం"),
            author = "Dandi",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Rasagangadhara",
            aliases = listOf("rasagangadhara", "रसगङ्गाधर", "రసగంగాధరం"),
            author = "Jagannatha Panditaraja",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Dhvanyaloka",
            aliases = listOf("dhvanyaloka", "ध्वन्यालोक", "ధ్వన్యాలోకం"),
            author = "Anandavardhana",
            subject = GranthaCategory.ALANKARA
        ),
        BiblioEntry(
            canonicalTitle = "Raghuvamsha",
            aliases = listOf("raghuvamsha", "raghuvamsa", "रघुवंश", "రఘువంశం"),
            author = "Kalidasa",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Meghaduta",
            aliases = listOf("meghaduta", "meghadoot", "मेघदूत", "మేఘదూతం"),
            author = "Kalidasa",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Kumarasambhava",
            aliases = listOf("kumarasambhava", "कुमारसम्भव", "కుమారసంభవం"),
            author = "Kalidasa",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Abhijnanashakuntala",
            aliases = listOf("shakuntala", "sakuntala", "abhijnanashakuntala", "शाकुन्तल", "శాకుంతలం"),
            author = "Kalidasa",
            subject = GranthaCategory.KAVYA
        ),
        BiblioEntry(
            canonicalTitle = "Bhagavad Gita",
            aliases = listOf("bhagavad gita", "bhagavadgita", "भगवद्गीता", "భగవద్గీత"),
            author = "Vyasa",
            subject = GranthaCategory.GITA_TATTVA
        ),
        BiblioEntry(
            canonicalTitle = "Vishnu Sahasranamam",
            aliases = listOf("vishnu sahasranama", "vishnu sahasranamam", "विष्णु सहस्रनाम", "విష్ణు సహస్రనామం"),
            author = "Vyasa",
            subject = GranthaCategory.SAHASRANAMAM
        ),
        BiblioEntry(
            canonicalTitle = "Lalita Sahasranamam",
            aliases = listOf("lalita sahasranama", "lalitha sahasranamam", "ललिता सहस्रनाम", "లలితా సహస్రనామం"),
            author = "Vagdevatas",
            subject = GranthaCategory.SAHASRANAMAM
        ),
        BiblioEntry(
            canonicalTitle = "Ganapati Ashtottaram",
            aliases = listOf("ganapati ashtottara", "ganesha ashtottara", "vinayaka ashtottara", "गणपति अष्टोत्तर", "గణపతి అష్టోత్తరం", "వినాయక అష్టోత్తరం"),
            author = "Traditional",
            subject = GranthaCategory.ASHTOTTARAM
        ),
        BiblioEntry(
            canonicalTitle = "Ganesha Sahasranamam",
            aliases = listOf("ganesha sahasranama", "ganapati sahasranama", "गणेश सहस्रनाम", "గణేశ సహస్రనామం"),
            author = "Traditional",
            subject = GranthaCategory.SAHASRANAMAM
        ),
        BiblioEntry(
            canonicalTitle = "Saundarya Lahari",
            aliases = listOf("saundarya lahari", "soundarya lahari", "सौन्दर्यलहरी", "సౌందర్య లహరి"),
            author = "Adi Shankaracharya",
            subject = GranthaCategory.STOTRAM
        ),
        BiblioEntry(
            canonicalTitle = "Bhaja Govindam",
            aliases = listOf("bhaja govindam", "moha mudgara", "भज गोविन्दम्", "భజ గోవిందం"),
            author = "Adi Shankaracharya",
            subject = GranthaCategory.STOTRAM
        ),
        BiblioEntry(
            canonicalTitle = "Ashtadhyayi",
            aliases = listOf("ashtadhyayi", "astadhyayi", "अष्टाध्यायी", "అష్టాధ్యాయి"),
            author = "Panini",
            subject = GranthaCategory.VYAKARANA
        ),
        BiblioEntry(
            canonicalTitle = "Siddhanta Kaumudi",
            aliases = listOf("siddhanta kaumudi", "laghu siddhanta kaumudi", "सिद्धान्तकौमुदी", "సిద్ధాంత కౌముది"),
            author = "Bhattoji Dikshita",
            subject = GranthaCategory.VYAKARANA
        ),
        BiblioEntry(
            canonicalTitle = "Arthashastra",
            aliases = listOf("arthashastra", "arthasastra", "artha shastra", "अर्थशास्त्र", "అర్థశాస్త్రం"),
            author = "Kautilya (Chanakya)",
            subject = GranthaCategory.ARTHA_SHASTRA
        ),
        BiblioEntry(
            canonicalTitle = "Ramayana",
            aliases = listOf("ramayana", "ramayanam", "valmiki ramayana", "रामायण", "రామాయణం"),
            author = "Valmiki",
            subject = GranthaCategory.ITIHASA
        ),
        BiblioEntry(
            canonicalTitle = "Mahabharata",
            aliases = listOf("mahabharata", "mahabharatam", "महाभारत", "మహాభారతం"),
            author = "Vyasa",
            subject = GranthaCategory.ITIHASA
        ),
        BiblioEntry(
            canonicalTitle = "Tarkasamgraha",
            aliases = listOf("tarkasamgraha", "tarkasangraha", "तर्कसंग्रह", "తర్కసంగ్రహం"),
            author = "Annambhatta",
            subject = GranthaCategory.OTHER_SHASTRA
        )
    )

    private val commentaryKeywords = listOf(
        "vyakhya", "vyakhyana", "bhashya", "bhasya", "tika", "teeka", "commentary",
        "vritti", "vrtti", "dipika", "deepika", "prakashika", "darpan", "tatparya",
        "व్యాఖ్య", "व्याख्या", "भाष्य", "टीका", "वृत्ति", "दीपिका",
        "వ్యాఖ్య", "టీక", "భాష్యం", "వృత్తి", "దీపిక", "రుద్రరంజని", "rudraranjani",
        "sharadagama", "rakagama"
    )

    private val meaningKeywords = listOf(
        "meaning", "translation", "telugu meaning", "telugu", "bhavam", "artha", "ardham",
        "tatparyam", "తెలుగు", "అర్థం", "భావం", "తాత్పర్యం", "अनुवाद", "भावार्थ", "अर्थ"
    )

    private val knownAuthors = listOf(
        "jayadeva", "kalidasa", "adi shankaracharya", "shankara", "sankara",
        "valmiki", "vyasa", "panini", "patanjali", "mammata", "dandi",
        "vishwanatha", "appayya dikshita", "jagannatha", "anandavardhana",
        "bhamaha", "vamana", "bhattoji", "kautilya", "chanakya", "bharavi",
        "magha", "sriharsha", "banabhatta", "annambhatta"
    )

    private val nonAlnumSpaceRegex = GranthaDocumentParser.safeRegex("[^a-z0-9\\s]")
    private val multiWhitespaceRegex = GranthaDocumentParser.safeRegex("\\s+")

    fun parseQuery(rawInput: String): ParsedQuery {
        val raw = rawInput.trim()
        val lowerRaw = raw.lowercase()

        // Normalize into Latin, Devanagari, and Telugu representations
        val latinFromInput = when {
            containsTelugu(raw) -> indicToLatin(raw, isTelugu = true)
            containsDevanagari(raw) -> indicToLatin(raw, isTelugu = false)
            else -> lowerRaw
        }
        val normalizedLatin = latinFromInput
            .let { s -> nonAlnumSpaceRegex?.let { rx -> runCatching { s.replace(rx, " ") }.getOrDefault(s) } ?: s }
            .let { s -> multiWhitespaceRegex?.let { rx -> runCatching { s.replace(rx, " ") }.getOrDefault(s) } ?: s }
            .trim()

        val wantsCommentary = commentaryKeywords.any { lowerRaw.contains(it) || normalizedLatin.contains(it) }
        val commentaryKw = commentaryKeywords.firstOrNull { lowerRaw.contains(it) || normalizedLatin.contains(it) }.orEmpty()
        val wantsMeaning = meaningKeywords.any { lowerRaw.contains(it) || normalizedLatin.contains(it) }
        val wantsSanskrit = lowerRaw.contains("sanskrit") || lowerRaw.contains("संस्कृत") || lowerRaw.contains("సంస్కృతం")

        // Handle "Ganapati pooja namalu" / "Vinayaka namalu" style natural queries
        val isPoojaNamalu = normalizedLatin.contains("namalu") || normalizedLatin.contains("namaavali") ||
            normalizedLatin.contains("namavali") || lowerRaw.contains("నామాలు") || lowerRaw.contains("నామావళి") ||
            (normalizedLatin.contains("pooja") && (normalizedLatin.contains("ganapati") || normalizedLatin.contains("ganesha") ||
                normalizedLatin.contains("vinayaka") || normalizedLatin.contains("shiva") || normalizedLatin.contains("siva") ||
                normalizedLatin.contains("vishnu") || normalizedLatin.contains("lakshmi") || normalizedLatin.contains("devi") ||
                normalizedLatin.contains("hanuman")))

        // Match known catalog entry (bibliographic metadata only)
        val matchedEntry = biblioCatalog.firstOrNull { entry ->
            entry.aliases.any { alias ->
                val al = alias.lowercase()
                lowerRaw.contains(al) || normalizedLatin.contains(al)
            }
        } ?: if (isPoojaNamalu && (normalizedLatin.contains("ganapati") || normalizedLatin.contains("ganesha") ||
                normalizedLatin.contains("vinayaka") || lowerRaw.contains("గణపతి") || lowerRaw.contains("వినాయక") ||
                lowerRaw.contains("गणपति") || lowerRaw.contains("गणेश"))
        ) {
            biblioCatalog.firstOrNull { it.canonicalTitle == "Ganapati Ashtottaram" }
        } else null

        // Detect author
        val detectedAuthor = knownAuthors.firstOrNull { normalizedLatin.contains(it) }?.replaceFirstChar { it.uppercase() }
            ?: matchedEntry?.author.orEmpty()

        // Detect category / subject
        val detectedCategory = when {
            isPoojaNamalu -> GranthaCategory.ASHTOTTARAM
            normalizedLatin.contains("ashtottar") || normalizedLatin.contains("astottar") || lowerRaw.contains("అష్టోత్తర") -> GranthaCategory.ASHTOTTARAM
            normalizedLatin.contains("sahasranam") || lowerRaw.contains("సహస్రనామ") || lowerRaw.contains("सहस्रनाम") -> GranthaCategory.SAHASRANAMAM
            normalizedLatin.contains("stotr") || lowerRaw.contains("స్తోత్ర") || lowerRaw.contains("स्तोत्र") -> GranthaCategory.STOTRAM
            normalizedLatin.contains("alankar") || normalizedLatin.contains("alamkar") || lowerRaw.contains("అలంకార") || lowerRaw.contains("अलंकार") -> GranthaCategory.ALANKARA
            normalizedLatin.contains("vyakaran") || lowerRaw.contains("వ్యాకరణ") || lowerRaw.contains("व्याकरण") -> GranthaCategory.VYAKARANA
            normalizedLatin.contains("kavya") || lowerRaw.contains("కావ్య") || lowerRaw.contains("काव्य") -> GranthaCategory.KAVYA
            normalizedLatin.contains("arthashastr") || normalizedLatin.contains("arthasastr") || normalizedLatin.contains("chanakya") || normalizedLatin.contains("kautilya") -> GranthaCategory.ARTHA_SHASTRA
            normalizedLatin.contains("ramayan") || normalizedLatin.contains("mahabharat") || normalizedLatin.contains("itihas") -> GranthaCategory.ITIHASA
            normalizedLatin.contains("gita") || normalizedLatin.contains("upanishad") || normalizedLatin.contains("vedanta") || normalizedLatin.contains("tattva") -> GranthaCategory.GITA_TATTVA
            else -> matchedEntry?.subject
        }

        // Build spelling & script variants for wide multi-source search
        val latinVariants = linkedSetOf<String>()
        val devVariants = linkedSetOf<String>()
        val telVariants = linkedSetOf<String>()

        if (raw.isNotBlank()) {
            if (containsTelugu(raw)) {
                telVariants.add(raw)
                telVariants.add(raw.removeSuffix("ం"))
                val dev = teluguToDevanagari(raw)
                if (dev.isNotBlank()) {
                    devVariants.add(dev)
                    devVariants.add(dev.removeSuffix("म्").removeSuffix("ं"))
                }
                latinVariants.add(normalizedLatin)
                latinVariants.add(normalizedLatin.removeSuffix("m"))
            } else if (containsDevanagari(raw)) {
                devVariants.add(raw)
                devVariants.add(raw.removeSuffix("म्").removeSuffix("ः").removeSuffix("ं"))
                val tel = devanagariToTelugu(raw)
                if (tel.isNotBlank()) {
                    telVariants.add(tel)
                }
                latinVariants.add(normalizedLatin)
            } else {
                latinVariants.add(raw)
                latinVariants.add(normalizedLatin)
                addPhoneticLatinVariants(normalizedLatin, latinVariants)
                val approxDev = latinToDevanagariApprox(normalizedLatin)
                if (approxDev.isNotBlank()) devVariants.add(approxDev)
                val approxTel = devanagariToTelugu(approxDev)
                if (approxTel.isNotBlank()) telVariants.add(approxTel)
            }
        }

        if (matchedEntry != null) {
            matchedEntry.aliases.forEach { alias ->
                when {
                    containsDevanagari(alias) -> devVariants.add(alias)
                    containsTelugu(alias) -> telVariants.add(alias)
                    else -> latinVariants.add(alias)
                }
            }
            if (isPoojaNamalu && matchedEntry.canonicalTitle == "Ganapati Ashtottaram") {
                latinVariants.add("Ganesha Sahasranamam")
                latinVariants.add("Ganapati Ashtottara Shatanamavali")
                devVariants.add("गणेश अष्टोत्तर")
                telVariants.add("గణపతి అష్టోత్తర శతనామావళి")
            }
        }

        val combinedVariants = (latinVariants + devVariants + telVariants)
            .map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(10)

        // Generate spoken "what I understood" summary
        val understood = buildString {
            when {
                wantsCommentary && matchedEntry != null -> {
                    append("Looking for commentary")
                    if (commentaryKw.isNotBlank() && commentaryKw != "vyakhya" && commentaryKw != "commentary") {
                        append(" $commentaryKw")
                    }
                    append(" on ${matchedEntry.canonicalTitle}")
                    if (matchedEntry.author.isNotBlank()) append(" by ${matchedEntry.author}")
                }
                isPoojaNamalu && matchedEntry != null -> {
                    append("Looking for ${matchedEntry.canonicalTitle} and Sahasranamam for pooja")
                }
                matchedEntry != null -> {
                    append("Looking for ${matchedEntry.canonicalTitle}")
                    if (matchedEntry.author.isNotBlank()) append(" by ${matchedEntry.author}")
                    append(", plus commentaries and related ${matchedEntry.subject.displayName} books")
                }
                detectedAuthor.isNotBlank() && detectedCategory != null -> {
                    append("Looking for ${detectedCategory.displayName} books by $detectedAuthor")
                }
                detectedAuthor.isNotBlank() -> {
                    append("Looking for books by $detectedAuthor")
                }
                detectedCategory != null -> {
                    append("Looking for ${detectedCategory.displayName} granthas")
                }
                else -> append("Searching for $raw")
            }
            if (wantsMeaning) append(" with Telugu meaning")
            append(".")
        }

        // Ask one clarifying question when the query is too vague/broad
        val clarification = buildClarification(raw, normalizedLatin, matchedEntry, detectedAuthor, detectedCategory)

        return ParsedQuery(
            original = raw,
            normalizedLatin = normalizedLatin,
            searchVariants = combinedVariants,
            devanagariVariants = devVariants.filter { it.isNotBlank() }.distinct(),
            teluguVariants = telVariants.filter { it.isNotBlank() }.distinct(),
            matchedEntry = matchedEntry,
            detectedAuthor = detectedAuthor,
            detectedCategory = detectedCategory,
            wantsCommentary = wantsCommentary,
            wantsTeluguMeaning = wantsMeaning,
            wantsSanskritOnly = wantsSanskrit,
            commentaryKeyword = commentaryKw,
            understoodSummary = understood,
            clarification = clarification
        )
    }

    private fun buildClarification(
        raw: String,
        latin: String,
        matchedEntry: BiblioEntry?,
        author: String,
        category: GranthaCategory?
    ): GranthaClarification? {
        if (matchedEntry != null || author.isNotBlank()) return null
        val words = latin.split(" ").filter { it.isNotBlank() }
        if (raw.isBlank() || words.isEmpty()) return null
        return when {
            latin == "pooja" || latin == "puja" || latin == "namalu" -> GranthaClarification(
                question = "Which deity pooja namalu do you want?",
                choices = listOf("Ganapati Ashtottaram", "Lalita Sahasranamam", "Vishnu Sahasranamam", "Shiva Ashtottaram")
            )
            latin == "gita" || latin == "geeta" -> GranthaClarification(
                question = "Which Gita text would you like?",
                choices = listOf("Bhagavad Gita Sanskrit", "Bhagavad Gita Telugu meaning", "Ashtavakra Gita", "Guru Gita")
            )
            latin == "stotram" || latin == "stotra" -> GranthaClarification(
                question = "Which stotram would you like to read?",
                choices = listOf("Saundarya Lahari", "Bhaja Govindam", "Vishnu Sahasranamam", "Aditya Hridayam")
            )
            latin == "alankara" || latin == "alankara shastra" -> GranthaClarification(
                question = "Which Alankara Shastra grantha should I search?",
                choices = listOf("Chandraloka by Jayadeva", "Kavyaprakasha by Mammata", "Sahityadarpana", "Kuvalayananda")
            )
            else -> null
        }
    }

    fun classifyResult(
        title: String,
        author: String,
        extraText: String,
        parsed: ParsedQuery
    ): Pair<GranthaMatchGroup, String> {
        val hay = "$title $author $extraText".lowercase()
        val hayLatin = when {
            containsTelugu(hay) -> indicToLatin(hay, isTelugu = true)
            containsDevanagari(hay) -> indicToLatin(hay, isTelugu = false)
            else -> hay
        }
        val titleLatin = when {
            containsTelugu(title) -> indicToLatin(title.lowercase(), isTelugu = true)
            containsDevanagari(title) -> indicToLatin(title.lowercase(), isTelugu = false)
            else -> title.lowercase()
        }

        val isCommentaryDoc = commentaryKeywords.any {
            hay.contains(it) || hayLatin.contains(it)
        }

        // If user explicitly asked for a specific commentary (e.g. "Chandralokam Rudraranjani vyakhya")
        if (parsed.wantsCommentary && parsed.commentaryKeyword.isNotBlank() &&
            parsed.commentaryKeyword != "vyakhya" && parsed.commentaryKeyword != "commentary" &&
            (hay.contains(parsed.commentaryKeyword) || hayLatin.contains(parsed.commentaryKeyword))
        ) {
            return GranthaMatchGroup.EXACT_BOOK to "exact commentary match"
        }

        val matchedEntry = parsed.matchedEntry
        if (matchedEntry != null) {
            val matchesBookTitle = matchedEntry.aliases.any {
                title.lowercase().contains(it.lowercase()) || titleLatin.contains(it.lowercase())
            }
            val matchesRelatedCommentary = matchedEntry.relatedCommentaries.any {
                titleLatin.contains(it) || hayLatin.contains(it)
            }
            if (matchesRelatedCommentary || (matchesBookTitle && isCommentaryDoc)) {
                val targetGroup = if (parsed.wantsCommentary && matchedEntry.relatedCommentaries.any {
                        parsed.normalizedLatin.contains(it) && titleLatin.contains(it)
                    }) GranthaMatchGroup.EXACT_BOOK else GranthaMatchGroup.COMMENTARIES
                val reason = if (targetGroup == GranthaMatchGroup.EXACT_BOOK) "requested commentary" else "commentary on ${matchedEntry.canonicalTitle}"
                return targetGroup to reason
            }
            if (matchesBookTitle) {
                return GranthaMatchGroup.EXACT_BOOK to "exact match"
            }
            if (matchedEntry.author.isNotBlank() && hayLatin.contains(matchedEntry.author.lowercase().substringBefore(" "))) {
                return GranthaMatchGroup.SAME_AUTHOR to "another book by ${matchedEntry.author}"
            }
            val subjectTerms = matchedEntry.subject.searchTerms
            if (subjectTerms.any { hay.contains(it.lowercase()) || hayLatin.contains(it.lowercase()) }) {
                return GranthaMatchGroup.SAME_SUBJECT to "same subject: ${matchedEntry.subject.displayName}"
            }
        }

        if (parsed.detectedAuthor.isNotBlank() &&
            hayLatin.contains(parsed.detectedAuthor.lowercase().substringBefore(" "))
        ) {
            return GranthaMatchGroup.SAME_AUTHOR to "by ${parsed.detectedAuthor}"
        }

        if (parsed.wantsCommentary && isCommentaryDoc) {
            return GranthaMatchGroup.COMMENTARIES to "commentary"
        }

        if (parsed.normalizedLatin.length >= 4 && titleLatin.contains(parsed.normalizedLatin)) {
            return GranthaMatchGroup.EXACT_BOOK to "exact title match"
        }

        val cat = parsed.detectedCategory
        if (cat != null && cat.searchTerms.any { hay.contains(it.lowercase()) || hayLatin.contains(it.lowercase()) }) {
            return GranthaMatchGroup.SAME_SUBJECT to "${cat.displayName}"
        }

        val queryWords = parsed.normalizedLatin.split(" ").filter { it.length >= 4 }
        if (queryWords.isNotEmpty() && queryWords.any { titleLatin.contains(it) }) {
            return GranthaMatchGroup.SIMILAR_NAMES to "similar name"
        }

        return GranthaMatchGroup.SIMILAR_NAMES to "related result"
    }

    fun sortResults(results: List<GranthaSearchResult>): List<GranthaSearchResult> {
        return results.sortedWith(
            compareBy<GranthaSearchResult> { it.matchGroup.sortOrder }
                .thenBy { if (it.hasMeaning) 0 else 1 }
                .thenBy { it.title.lowercase() }
        )
    }

    fun containsTelugu(text: String): Boolean = text.any { it.code in 0x0C00..0x0C7F }
    fun containsDevanagari(text: String): Boolean = text.any { it.code in 0x0900..0x097F }

    /**
     * Exact Unicode Brahmic block conversion Telugu (0x0C00) <-> Devanagari (0x0900).
     */
    fun teluguToDevanagari(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            when {
                code in 0x0C01..0x0C7F -> {
                    val mapped = code - 0x0300
                    // Handle Telugu short e/o -> Devanagari e/o, otherwise direct offset
                    val finalCode = when (code) {
                        0x0C0E -> 0x090F // ఎ -> ए
                        0x0C12 -> 0x0913 // ఒ -> ओ
                        0x0C46 -> 0x0947 // ె -> े
                        0x0C4A -> 0x094B // ొ -> ो
                        else -> mapped
                    }
                    sb.append(finalCode.toChar())
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun devanagariToTelugu(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            when {
                code in 0x0901..0x097F -> sb.append((code + 0x0300).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun addPhoneticLatinVariants(latin: String, out: MutableSet<String>) {
        if (latin.endsWith("am") && latin.length > 4) {
            out.add(latin.dropLast(1)) // chandralokam -> chandraloka
        } else if (latin.endsWith("a") && latin.length > 4) {
            out.add("${latin}m") // chandraloka -> chandralokam
        }
        if (latin.contains("ch")) out.add(latin.replace("ch", "c"))
        if (latin.contains("sh")) out.add(latin.replace("sh", "s"))
        if (latin.contains("th")) out.add(latin.replace("th", "t"))
        if (latin.contains("oo")) out.add(latin.replace("oo", "u"))
        if (latin.contains("ee")) out.add(latin.replace("ee", "i"))
        if (latin.contains("aa")) out.add(latin.replace("aa", "a"))
    }

    private val latinToDevMap = listOf(
        "chh" to "छ", "ksh" to "क्ष", "kh" to "ख", "gh" to "घ", "ch" to "च",
        "jh" to "झ", "th" to "थ", "dh" to "ध", "ph" to "फ", "bh" to "भ",
        "sh" to "श", "gn" to "ज्ञ", "jn" to "ज्ञ", "ng" to "ङ", "ny" to "ञ",
        "k" to "क", "g" to "ग", "c" to "च", "j" to "ज", "t" to "त",
        "d" to "द", "n" to "न", "p" to "प", "b" to "ब", "m" to "म",
        "y" to "य", "r" to "र", "l" to "ल", "v" to "व", "w" to "व",
        "s" to "स", "h" to "ह"
    )

    private val vowelSignMap = mapOf(
        "aa" to "ा", "ii" to "ी", "ee" to "ी", "uu" to "ू", "oo" to "ू",
        "ai" to "ै", "au" to "ौ", "a" to "", "i" to "ि", "u" to "ु",
        "e" to "े", "o" to "ो"
    )

    private val independentVowelMap = mapOf(
        "aa" to "आ", "ii" to "ई", "ee" to "ई", "uu" to "ऊ", "oo" to "ऊ",
        "ai" to "ऐ", "au" to "औ", "a" to "अ", "i" to "इ", "u" to "उ",
        "e" to "ए", "o" to "ओ"
    )

    private fun latinToDevanagariApprox(input: String): String {
        val word = input.lowercase().trim()
        if (word.isBlank() || word.contains(" ")) return ""
        val sb = StringBuilder()
        var i = 0
        var prevConsonant = false
        while (i < word.length) {
            val rest = word.substring(i)
            val consMatch = latinToDevMap.firstOrNull { rest.startsWith(it.first) }
            if (consMatch != null) {
                if (prevConsonant) sb.append("्")
                sb.append(consMatch.second)
                i += consMatch.first.length
                prevConsonant = true
                continue
            }
            val vKey = listOf("aa", "ii", "ee", "uu", "oo", "ai", "au", "a", "i", "u", "e", "o")
                .firstOrNull { rest.startsWith(it) }
            if (vKey != null) {
                if (prevConsonant) {
                    sb.append(vowelSignMap[vKey].orEmpty())
                } else {
                    sb.append(independentVowelMap[vKey].orEmpty())
                }
                i += vKey.length
                prevConsonant = false
                continue
            }
            i++
        }
        return sb.toString()
    }

    private fun indicToLatin(input: String, isTelugu: Boolean): String {
        val dev = if (isTelugu) teluguToDevanagari(input) else input
        val sb = StringBuilder()
        var i = 0
        while (i < dev.length) {
            val ch = dev[i]
            val next = dev.getOrNull(i + 1)
            val cons = devConsonantToLatin[ch]
            if (cons != null) {
                sb.append(cons)
                when {
                    next == '्' -> i += 2
                    next != null && devMatraToLatin.containsKey(next) -> {
                        sb.append(devMatraToLatin[next])
                        i += 2
                    }
                    else -> {
                        sb.append('a')
                        i++
                    }
                }
            } else {
                sb.append(devIndependentToLatin[ch] ?: ch.toString())
                i++
            }
        }
        return sb.toString()
    }

    private val devConsonantToLatin = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "sh",
        'ष' to "sh", 'स' to "s", 'ह' to "h", 'ळ' to "l"
    )

    private val devMatraToLatin = mapOf(
        'ा' to "a", 'ि' to "i", 'ी' to "i", 'ु' to "u", 'ू' to "u",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
        'ं' to "m", 'ः' to "h"
    )

    private val devIndependentToLatin = mapOf(
        'अ' to "a", 'आ' to "a", 'इ' to "i", 'ई' to "i", 'उ' to "u",
        'ऊ' to "u", 'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o",
        'औ' to "au", 'ं' to "m", 'ः' to "h", 'ँ' to "n"
    )
}
