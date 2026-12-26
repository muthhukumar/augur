package com.muthukumar.augur.feature.search

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.text.NumberFormat
import java.util.Locale

/**
 * What [text] adds up to, or null when it isn't a sum: a lone number, a date and a phone number aren't.
 * A percentage added or taken away is of what comes before it ("1,200 + 18%" is 1,416). A sum still
 * being typed gives what it comes to so far ("12*450+").
 */
internal fun evaluate(text: String): BigDecimal? {
    if (isDate(text) || isPhoneNumber(text)) return null
    val tokens = tokens(text)?.dropLastWhile { it is Token.Sign && it.sign in UNFINISHED } ?: return null
    return SumParser(tokens).result()?.let(::tidy)
}

/** [value] the way it is written here, with its thousands apart. */
internal fun written(value: BigDecimal, locale: Locale = Locale.getDefault()): String =
    NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = value.scale().coerceAtLeast(0) }.format(value)

private const val UNFINISHED = "+-*/("

private sealed interface Token {
    data class Number(val value: BigDecimal) : Token
    /** `+ - * / ( ) %`, and `o` for "of". */
    data class Sign(val sign: Char) : Token
}

private val NUMBER = Regex("""\d{1,3}(?:,\d{2,3})*,\d{3}(?:\.\d+)?|\d+(?:\.\d*)?|\.\d+""")
private val SIGNS = mapOf('−' to '-', '–' to '-', '×' to '*', 'x' to '*', 'X' to '*', '÷' to '/') + "+-*/()%".associateWith { it }

private fun tokens(text: String): List<Token>? {
    val out = ArrayList<Token>()
    var i = 0
    while (i < text.length) {
        val number = NUMBER.matchAt(text, i)
        val sign = SIGNS[text[i]]
        when {
            text[i] == ' ' -> i++
            number != null -> { out += Token.Number(number.value.replace(",", "").toBigDecimal()); i = number.range.last + 1 }
            sign != null -> { out += Token.Sign(sign); i++ }
            text.startsWith("of", i, ignoreCase = true) -> { out += Token.Sign('o'); i += 2 }
            else -> return null
        }
    }
    return out
}

/** Each step returns null when the tokens don't make a sum. */
private class SumParser(private val tokens: List<Token>) {
    private var at = 0
    private var operations = 0

    /** [percent]: [value] was written as a percentage, and nothing has been done with it yet. */
    private class Part(val value: BigDecimal, val percent: Boolean = false)

    fun result(): BigDecimal? = sum()?.takeIf { at == tokens.size && operations > 0 }

    private fun next(signs: String): Char? = (tokens.getOrNull(at) as? Token.Sign)?.sign?.takeIf { it in signs }?.also { at++ }

    private fun sum(): BigDecimal? {
        var left = product()?.value ?: return null
        while (true) {
            val sign = next("+-") ?: return left
            val right = product() ?: return null
            val amount = if (right.percent) left * right.value else right.value
            left = if (sign == '+') left + amount else left - amount
            operations++
        }
    }

    private fun product(): Part? {
        var left = factor() ?: return null
        while (true) {
            val sign = next("*/o") ?: return left
            if (sign == 'o' && !left.percent) return null
            val right = factor()?.value ?: return null
            left = Part(
                if (sign != '/') left.value * right
                else if (right.signum() == 0) return null
                else left.value.divide(right, MathContext.DECIMAL128),
            )
            operations++
        }
    }

    private fun factor(): Part? {
        next("+-")?.let { sign ->
            val part = factor() ?: return null
            return if (sign == '-') Part(part.value.negate(), part.percent) else part
        }
        val value = if (next("(") != null) {
            val inner = sum() ?: return null
            // A bracket still open at the end closes there.
            if (next(")") == null && at < tokens.size) return null
            inner
        } else {
            val number = tokens.getOrNull(at) as? Token.Number ?: return null
            at++
            number.value
        }
        return if (next("%") != null) Part(value.movePointLeft(2), percent = true) else Part(value)
    }
}

/** Whole digits are kept; what follows the point stops after 8 digits that say something. */
private fun tidy(value: BigDecimal): BigDecimal {
    if (value.signum() == 0) return BigDecimal.ZERO
    val leadingZeros = (value.scale() - value.precision()).coerceAtLeast(0)
    val rounded = value.setScale(8 + leadingZeros, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (rounded.scale() < 0) rounded.setScale(0) else rounded
}
