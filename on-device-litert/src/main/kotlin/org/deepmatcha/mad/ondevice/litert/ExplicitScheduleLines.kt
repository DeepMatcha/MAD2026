package org.deepmatcha.mad.ondevice.litert

/** Supplement missed, explicitly dated commitments using the original row coordinates. */
internal fun explicitScheduleLines(lines: List<String>): List<IntRange> {
    val matches = mutableListOf<IntRange>()
    for ((index, line) in lines.withIndex()) {
        val previous = lines.getOrNull(index - 1).orEmpty()
        if (isNonSchedule(line) || exampleHeading.matches(previous.trim())) continue
        if (whenStated.containsMatchIn(line) && commitsToSchedule(line)) {
            matches += index..index
        } else if (index < lines.lastIndex && isScheduleLabel(line)) {
            // A PDF table can place the label and its date on consecutive extracted lines.
            val next = lines[index + 1]
            if (whenStated.find(next)?.range?.first == 0 && !isNonSchedule(next) &&
                !event.containsMatchIn(next) && !deadline.containsMatchIn(next)) {
                matches += index..(index + 1)
            }
        }
    }
    return matches
}

// A count unit may have a particle or copula. Don't consume the first syllable of words like 명단 or 개별.
private const val countUnit = """(?:명|개|건|점|문항|팀|회|쪽)(?:은|는|이|가|을|를|만|도|으로|입니다|이다|이며)?(?![가-힣])"""
private val whenStated = Regex(
    """(?i)(?:\d{1,2}\s*월\s*\d{1,2}\s*일|\b\d{4}\s*[-/.]\s*\d{1,2}\s*[-/.]\s*\d{1,2}""" +
        """|(?<!\d)\d{1,2}\s*[/\.]\s*\d{1,2}(?!\d)(?!\s*(?:$countUnit|%))|(?:오전|오후)\s*\d{1,2}\s*시""" +
        """|(?<!\d)\d{1,2}:\d{2}(?!\d)|[월화수목금토일]요일|오늘|내일|모레""" +
        """|\b(?:Mon|Tues?|Wed(?:nes)?|Thu(?:rs)?|Fri|Sat(?:ur)?|Sun)(?:day)?\b""" +
        """|\b(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sept?(?:ember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\.?\s+\d{1,2}\b|\b(?:today|tomorrow)\b)""",
)
private val deadline = Regex("""(?i)마감|제출\s*기한|접수\s*기간|\bdeadline\b|\bdue\b(?!\s+to\b)""")
private val task = Regex("""(?i)제출|신청|등록|반납|접수|\b(?:submit|submission|register|apply)\b""")
private val event = Regex("""(?i)시험|고사|발표|보강|휴강|수업|회의|면담|설명회|행사|\b(?:exam|presentation|class|lecture|meeting|workshop)\b""")
private val commitment = Regex("""(?i)예정|실시|개최|진행(?:합|됩|할)|변경|취소|연기|휴강|까지|부터|\b(?:scheduled|rescheduled|postponed|cancell?ed|will be held|by|before)\b""")
private val tableLabel = Regex("""^[^:：|\t]{1,42}\s*[:：|\t]""")
private val nonSchedule = Regex(
    """(?i)(?:예시|예제)\s*[:：]|예시에\s*등장|예를\s*들|가정(?:하|해|합|\s*[:：])|가상(?:의|\s|으)|지난\s*학기|역사적|과거\s*사례|기간\s*예제""" +
        """|(?:일정|마감|기한)(?:이|과|일이|은|는)?\s*(?:아니|아닙|무관)|\b(?:example|hypothetical|historical|suppose|assuming|assume)\b|\blast semester\b""",
)
private val exampleHeading = Regex("""(?i).{0,24}(?:예시|예제|샘플|examples?)\s*[:：]?\s*""")
private val grading = Regex("""배점|정답률|산식""")
private val clauseBreak = Regex("""[,，;；()（）]|(?:이며|이고|으며|지만)\s+""")

private fun isNonSchedule(line: String): Boolean {
    if (nonSchedule.containsMatchIn(line)) return true
    // A grading note is not a schedule, but another clause can independently state a dated commitment.
    return grading.containsMatchIn(line) && clauseBreak.split(line).none { clause ->
        !grading.containsMatchIn(clause) && whenStated.containsMatchIn(clause) && commitsToSchedule(clause)
    }
}

private fun commitsToSchedule(line: String): Boolean {
    if (deadline.containsMatchIn(line) || assignmentDue(line)) return true
    if (!event.containsMatchIn(line) && !task.containsMatchIn(line)) return false
    return commitment.containsMatchIn(line) || tableLabel.find(line)?.value?.let {
        event.containsMatchIn(it) || task.containsMatchIn(it)
    } == true
}

private fun isScheduleLabel(line: String): Boolean {
    if (line.length > 44 || whenStated.containsMatchIn(line)) return false
    if (line.last() in ".!?。") return false
    return deadline.containsMatchIn(line) || ((event.containsMatchIn(line) || task.containsMatchIn(line)) &&
        (line.endsWith(':') || line.endsWith('：') || line.endsWith('|') || line.endsWith("일정") || line.endsWith("일시")))
}

private val relativeWhen = Regex(
    """(?i)\d+\s*주차|(?:다음|이번|차주|이달|학기)\s*(?:주|달|달말|수업|강의|실습|말|초|학기)|학기\s*말""" +
        """|\b(?:next|this|last)\s+(?:week|month|class|session)|\bweek\s+\d+""",
)
private val recurring = Regex("""(?i)매주\s*[월화수목금토일](?:요일)?|매월\s*\d+\s*일|\bevery\s+(?:Mon|Tues|Wed|Thurs|Fri|Satur|Sun)day\b""")
private val scheduleState = Regex("""(?i)변경|취소|휴강|연기|미정|추후\s*(?:공지|안내)|일정\s*조정|\b(?:rescheduled|cancelled|canceled|postponed|to be announced|TBA|TBD)\b""")
private val additionalSubject = Regex("""(?i)세미나|특강|실험|실습|상담|워크숍|행사|축제|대회|면접|설문|퀴즈|동아리|모임|훈련|강의|오리엔테이션|프로젝트|\b(?:seminar|lab|tutorial|appointment|competition|orientation|quiz|project|event)\b""")
private val supportingDetail = Regex("""(?i)^(?:단[,，\s]|예외\s*[:：]|장소\s*[:：]|(?:변경\s*(?:전|후)|기존|당초|종전)\s*[:：]?|(?:venue|location|exception|previously|formerly)\s*[:：])""")

private val dateCellRemainder = Regex(
    """(?:[\s~～→.,:–—-]|\([^()\n]{0,24}\)|（[^（）\n]{0,24}）|\d{4}\s*년|\d{1,2}\s*[시분]|에서|부터|까지|입니다|이다)*""",
)

private fun isDateCell(line: String): Boolean =
    (whenStated.containsMatchIn(line) || relativeWhen.containsMatchIn(line)) &&
        dateCellRemainder.matches(relativeWhen.replace(whenStated.replace(line, ""), ""))

private val assignmentTopic = Regex("""과제\s*(?:\d+(?:번)?\s*)?(?:은|는|이|가|[:：])\s*""")
private val untilEnding = Regex("""\s*까지(?:입니다|이다)?\s*[.!。]?\s*$""")

private fun assignmentDue(line: String): Boolean {
    val topic = assignmentTopic.find(line) ?: return false
    val end = untilEnding.find(line) ?: return false
    return topic.range.last < end.range.first && isDateCell(line.substring(topic.range.last + 1, end.range.first))
}

/** A line number establishes provenance. The cited lines must also contain evidence of a schedule. */
internal fun groundedModelLines(
    lines: List<String>,
    selections: Set<IntRange>,
    separations: Set<IntRange>,
    title: String,
): List<IntRange> {
    if (selections.isEmpty()) return emptyList()
    fun subject(line: String) = event.containsMatchIn(line) || task.containsMatchIn(line) ||
        deadline.containsMatchIn(line) || additionalSubject.containsMatchIn(line)
    val cited = BooleanArray(lines.size)
    val joined = BooleanArray(lines.size) // edge from row i to row i + 1
    for (pair in selections) {
        for (i in pair) cited[i] = true
        for (i in pair.first until pair.last) joined[i] = true
    }
    val boundary = BooleanArray(lines.size)
    for (gap in separations) if (gap.first == gap.last) {
        boundary[gap.first] = true
        joined[gap.first] = false
    }

    val kept = BooleanArray(lines.size)
    val usable = BooleanArray(lines.size)
    val heading = BooleanArray(lines.size)
    val datedDetail = BooleanArray(lines.size)
    val dateCell = BooleanArray(lines.size)
    val titled = subject(title)
    for (i in lines.indices) {
        if (!cited[i] && cited.getOrNull(i - 1) != true && cited.getOrNull(i + 1) != true) continue
        val line = lines[i]
        if (isNonSchedule(line) || exampleHeading.matches(lines.getOrNull(i - 1).orEmpty().trim())) continue
        usable[i] = true
        val hasTime = whenStated.containsMatchIn(line) || relativeWhen.containsMatchIn(line)
        val hasSubject = subject(line)
        val state = scheduleState.containsMatchIn(line)
        heading[i] = hasSubject && !hasTime && line.length <= 60 && (line.last() !in ".!?。" || state)
        datedDetail[i] = hasTime && !hasSubject
        dateCell[i] = datedDetail[i] && isDateCell(line)
        kept[i] = cited[i] && ((hasSubject && (hasTime || state)) || recurring.containsMatchIn(line) ||
            line.contains("휴강") || assignmentDue(line) ||
            (hasTime && state && (titled || (i > 0 && !boundary[i - 1] && heading[i - 1]))) ||
            (titled && hasTime && whenStated.find(line)?.range?.first == 0))
    }

    // Reserve table partners inside model pairs first. Only then recover a missing neighbor.
    val paired = BooleanArray(lines.size)
    val tableLink = BooleanArray(lines.size)
    for (inside in listOf(true, false)) {
        for (i in 0 until lines.lastIndex) {
            if (boundary[i] || paired[i] || paired[i + 1] || joined[i] != inside) continue
            if (!cited[i] && !cited[i + 1]) continue
            if (!(dateCell[i] && heading[i + 1] || heading[i] && datedDetail[i + 1])) continue
            paired[i] = true
            paired[i + 1] = true
            kept[i] = true
            kept[i + 1] = true
            joined[i] = true
            tableLink[i] = true
        }
    }
    // A wider answer from another window must not undo an event split in this one.
    for (gap in separations) {
        if (gap.all { joined[it] }) joined[gap.lastOrNull { !tableLink[it] } ?: gap.last] = false
    }
    for (i in 1 until lines.size) {
        if (joined[i - 1] && kept[i - 1] && cited[i] && usable[i] && supportingDetail.containsMatchIn(lines[i])) kept[i] = true
    }
    val ranges = mutableListOf<IntRange>()
    for (i in lines.indices) {
        if (!kept[i]) continue
        if (i > 0 && kept[i - 1] && joined[i - 1]) ranges[ranges.lastIndex] = ranges.last().first..i
        else ranges += i..i
    }
    return ranges
}
