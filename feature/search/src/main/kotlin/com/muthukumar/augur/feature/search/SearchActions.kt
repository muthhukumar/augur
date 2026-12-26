package com.muthukumar.augur.feature.search

import java.math.BigDecimal
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class Reach { CALL, MESSAGE }

/** Something to do, understood from what was typed. */
sealed interface Ask {
    /** Has all it needs. [Person] still has to be looked up. */
    sealed interface Ready : Ask

    /** The next [hour]:[minute], which is [wait] from now. */
    data class Alarm(val hour: Int, val minute: Int, val tomorrow: Boolean, val wait: Duration) : Ready
    /** An alarm whose minutes are still being typed: [minute] is what follows the colon so far. */
    data class AlarmDraft(val hour: Int, val minute: String, val half: Char? = null) : Ask
    data class Timer(val length: Duration) : Ready
    /** [typed] adds up to [value]. */
    data class Sum(val typed: String, val value: BigDecimal) : Ready
    /** Call or write to someone by name; who that is comes from the address book. */
    data class Person(val how: Reach, val name: String) : Ask
    data class Number(val how: Reach, val number: String) : Ready
}

/** What [query] asks for, or null when it is only something to look for. */
fun parseAsk(query: String, now: ZonedDateTime): Ask? {
    val text = query.trim().replace(SPACES, " ")
    if (text.isEmpty() || text.length > MAX_LENGTH) return null
    return alarm(text, now) ?: alarmDraft(text) ?: timer(text) ?: reach(text) ?: sum(text)
}

// ---- alarm

private const val TIME = """(\d{1,2})(?:[:. ](\d{2}))? ?(?:([ap])\.?(?:m\.?)?)?"""
private val ALARM = listOf(
    Regex("""(?:set )?(?:an? )?(?:alarm|wake(?: me)?(?: up)?)(?: at| for)? $TIME""", RegexOption.IGNORE_CASE),
    Regex("""(?:set )?(?:an? )?$TIME alarm""", RegexOption.IGNORE_CASE),
)

private fun alarm(text: String, now: ZonedDateTime): Ask? {
    val (h, m, half) = ALARM.firstNotNullOfOrNull { it.matchEntire(text) }?.destructured ?: return null
    val hour = h.toInt()
    val minute = m.ifEmpty { "0" }.toInt()
    if (minute > 59) return null
    val hours = when {
        half.isNotEmpty() -> if (hour in 1..12) listOf(hour % 12 + if (half.equals("p", ignoreCase = true)) 12 else 0) else return null
        // "7" is the next 7 on a clock face, morning or evening; "07" is written the 24 hour way.
        hour in 1..12 && !h.startsWith("0") -> listOf(hour % 12, hour % 12 + 12)
        hour in 0..23 -> listOf(hour)
        else -> return null
    }
    val from = now.truncatedTo(ChronoUnit.MINUTES)
    val at = hours.map { from.with(LocalTime.of(it, minute)) }.map { if (it.isAfter(from)) it else it.plusDays(1) }.minBy { it.toInstant() }
    return Ask.Alarm(at.hour, at.minute, tomorrow = at.toLocalDate() != from.toLocalDate(), wait = Duration.between(from, at))
}

private val ALARM_DRAFT = listOf(
    Regex("""(?:set )?(?:an? )?(?:alarm|wake(?: me)?(?: up)?)(?: at| for)? (\d{1,2})[:.](\d?)(?: ?([ap])\.?(?:m\.?)?)?""", RegexOption.IGNORE_CASE),
    Regex("""(?:set )?(?:an? )?(\d{1,2})[:.](\d?)(?: ?([ap])\.?(?:m\.?)?)? alarm""", RegexOption.IGNORE_CASE),
)

/** "alarm 7:3": the hour is known and the minutes still need a digit. */
private fun alarmDraft(text: String): Ask? {
    val (h, m, half) = ALARM_DRAFT.firstNotNullOfOrNull { it.matchEntire(text) }?.destructured ?: return null
    val hour = h.toInt()
    val suffix = half.firstOrNull()?.lowercaseChar()
    val hours = when (suffix) {
        'a' -> if (hour in 1..12) hour % 12 else return null
        'p' -> if (hour in 1..12) hour % 12 + 12 else return null
        else -> if (hour in 0..23) hour else return null
    }
    // Minutes are two digits; a first digit of 6–9 can never become a minute.
    if (m.isNotEmpty() && m[0] > '5') return null
    return Ask.AlarmDraft(hours, m, suffix)
}

// ---- timer

private val TIMER = listOf(
    Regex("""(?:set |start )?(?:an? )?timer(?: for| of)? (.+)""", RegexOption.IGNORE_CASE),
    Regex("""(?:set |start )?(?:an? )?(.+?) timer""", RegexOption.IGNORE_CASE),
)
private val LENGTH = Regex(
    """(?:(\d++) ?h(?:(?:ou)?rs?)?)?(?: ?(?:and )?(\d++)( ?m(?:in(?:ute)?s?)?)?)?(?: ?(?:and )?(\d++) ?s(?:ec(?:ond)?s?)?)?""",
    RegexOption.IGNORE_CASE,
)
private val UNIT_WORD = Regex("""min|sec|hr|hour""", RegexOption.IGNORE_CASE)

private fun timer(text: String): Ask? {
    val named = TIMER.firstNotNullOfOrNull { it.matchEntire(text) }?.groupValues?.get(1)
    val length = named ?: text
    val (h, m, minuteUnit, s) = LENGTH.matchEntire(length)?.destructured ?: return null
    if (listOf(h, m, s).any { it.length > 5 }) return null
    // A number without a unit is minutes after an hour ("1h 30") or after the word timer ("timer 10").
    if (m.isNotEmpty() && minuteUnit.isEmpty() && (s.isNotEmpty() || (h.isEmpty() && named == null))) return null
    // Without the word timer the unit has to be clear: "10 min", not "10 m".
    if (named == null && !UNIT_WORD.containsMatchIn(length) && listOf(h, m, s).count { it.isNotEmpty() } < 2) return null
    val seconds = amount(h) * 3600 + amount(m) * 60 + amount(s)
    return if (seconds in 1..DAY_SECONDS) Ask.Timer(Duration.ofSeconds(seconds)) else null
}

private fun amount(digits: String): Long = if (digits.isEmpty()) 0 else digits.toLong()

// ---- call and message

private val REACH = Regex("""(call|phone|ring|dial|text|message|msg|sms) (?:to )?(.+)""", RegexOption.IGNORE_CASE)
private val WRITE = setOf("text", "message", "msg", "sms")

private fun reach(text: String): Ask? {
    val (verb, who) = REACH.matchEntire(text)?.destructured
        ?: return if (isPhoneNumber(text)) Ask.Number(Reach.CALL, text) else null
    val how = if (verb.lowercase() in WRITE) Reach.MESSAGE else Reach.CALL
    return when {
        who.any { it.isLetter() } -> Ask.Person(how, who)
        // After the word, short numbers count too ("call 112").
        PHONE_CHARS.matches(who) && who.count { it.isDigit() } in 3..15 -> Ask.Number(how, who)
        else -> null
    }
}

private val PHONE_CHARS = Regex("""\+?[\d() -]+""")
/** How numbers are written with dashes; anything else with a dash is taken as a subtraction. */
private val DASHED = Regex("""(?:\+|0|\(\d{2,5}\)).*|\d{3}-\d{4}|(?:1[- ])?\d{3}[- ]\d{3}[- ]\d{4}|[6-9]\d{4}-\d{5}""")
private val DATE = Regex("""\d{1,2}([/. -])\d{1,2}\1(?:\d{2}|\d{4})|\d{4}([/. -])\d{1,2}\2\d{1,2}""")

internal fun isPhoneNumber(text: String): Boolean =
    PHONE_CHARS.matches(text) && text.count { it.isDigit() } in 7..15 && !isDate(text) && ('-' !in text || DASHED.matches(text))

internal fun isDate(text: String): Boolean = DATE.matches(text)

/** Whether [text] could be someone's name: a few letters, at most three words. */
internal fun looksLikeName(text: String): Boolean = NAME.matches(text)

private val NAME = Regex("""(?=.{3,30}$)\p{L}[\p{L}\p{M}.'’-]*(?: [\p{L}\p{M}.'’-]+){0,2}""")

// ---- sums

private fun sum(text: String): Ask? = evaluate(text)?.let { Ask.Sum(text, it) }

private val SPACES = Regex("""\s+""")
private const val MAX_LENGTH = 80
/** The longest timer Android takes. */
private const val DAY_SECONDS = 24 * 60 * 60L
