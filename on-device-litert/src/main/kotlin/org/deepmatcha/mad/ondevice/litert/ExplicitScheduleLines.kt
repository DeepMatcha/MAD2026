package org.deepmatcha.mad.ondevice.litert

/** Supplement missed, explicitly dated commitments using the original row coordinates. */
internal fun explicitScheduleLines(text: String, rows: List<IntRange>): List<IntRange> {
    val lines = rows.map { text.substring(it) }
    val matches = mutableListOf<IntRange>()
    for ((index, line) in lines.withIndex()) {
        val previous = lines.getOrNull(index - 1).orEmpty()
        if (nonSchedule.containsMatchIn(line) || exampleHeading.matches(previous.trim())) continue
        if (whenStated.containsMatchIn(line) && commitsToSchedule(line)) {
            matches += rows[index]
        } else if (index < rows.lastIndex && isScheduleLabel(line)) {
            // A PDF table can place the label and its date on consecutive extracted lines.
            val next = lines[index + 1]
            if (whenStated.find(next)?.range?.first == 0 && !nonSchedule.containsMatchIn(next) &&
                !event.containsMatchIn(next) && !deadline.containsMatchIn(next)) {
                matches += rows[index].first..rows[index + 1].last
            }
        }
    }
    return matches
}

private val whenStated = Regex(
    """(?i)(?:\d{1,2}\s*월\s*\d{1,2}\s*일|\b\d{4}\s*[-/.]\s*\d{1,2}\s*[-/.]\s*\d{1,2}""" +
        """|(?<!\d)\d{1,2}\s*[/\.]\s*\d{1,2}(?!\d)|(?:오전|오후)\s*\d{1,2}\s*시""" +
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
    """(?i)예시|예제|예를\s*들|가정(?:하|해|합|\s*[:：])|가상(?:의|\s|으)|지난\s*학기|역사적|과거\s*사례|배점|정답률|산식|기간\s*예제""" +
        """|(?:일정|마감|기한)(?:이|과|일이|은|는)?\s*(?:아니|아닙|무관)|\b(?:example|hypothetical|historical|suppose|assuming|assume)\b|\blast semester\b""",
)
private val exampleHeading = Regex("""(?i).{0,24}(?:예시|예제|샘플|examples?)\s*[:：]?\s*""")

private fun commitsToSchedule(line: String): Boolean {
    if (deadline.containsMatchIn(line)) return true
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
