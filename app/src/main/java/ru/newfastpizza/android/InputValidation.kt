package ru.newfastpizza.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

internal const val PhoneHint = "Введите 10 цифр после +7, например +7 (999) 000-00-00."

internal fun phoneDigits(input: String): String {
    val digits = input.filter { it in '0'..'9' }
    return when {
        input.trimStart().startsWith("+7") -> digits.drop(1)
        digits.length == 11 && (digits.startsWith('7') || digits.startsWith('8')) -> digits.drop(1)
        else -> digits
    }.take(10)
}

internal val RussianPhoneMask = VisualTransformation { input ->
    val digits = input.text
    val offsets = IntArray(digits.length + 1)
    val formatted = buildString {
        append("+7 (")
        digits.forEachIndexed { index, digit ->
            when (index) {
                3 -> append(") ")
                6, 8 -> append('-')
            }
            offsets[index] = length
            append(digit)
        }
        offsets[digits.length] = length
    }
    TransformedText(AnnotatedString(formatted), object : OffsetMapping {
        override fun originalToTransformed(offset: Int) = offsets[offset]

        override fun transformedToOriginal(offset: Int) =
            offsets.indexOfFirst { it >= offset }.coerceAtLeast(0)
    })
}

private val latinName = Regex("[A-Za-z]+")
private val russianName = Regex("[А-Яа-яЁё]+")
private val nameCharacters = Regex("[A-Za-zА-Яа-яЁё]+")

internal fun nameError(value: String, field: String): String? = when {
    value.isEmpty() -> null
    value.length > 100 -> "Поле «" + field + "» должно содержать не более 100 букв."
    !nameCharacters.matches(value) -> "Поле «" + field + "» должно содержать только буквы, без цифр и спецсимволов."
    !latinName.matches(value) && !russianName.matches(value) ->
        "Поле «" + field + "» заполните на русском или английском языке целиком."
    !value.first().isUpperCase() || value.drop(1).any { !it.isLowerCase() } ->
        "Поле «" + field + "» начните с заглавной буквы, остальные буквы — строчные."
    else -> null
}

internal fun sameNameLanguage(firstName: String, lastName: String): Boolean =
    latinName.matches(firstName) == latinName.matches(lastName)

@Composable
internal fun InputHint(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
}
