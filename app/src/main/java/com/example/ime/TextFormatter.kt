package com.example.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Pure local rule-based English dictation formatter and input-field classifier.
 * No cloud calls, no LLM, no transcript storage.
 */
object TextFormatter {

    private val fillerWordRegex = Regex("\\b(um+|uh+|uhh+|umm+|er+|erm+)\\b[, ]*", RegexOption.IGNORE_CASE)
    private val multiSpaceRegex = Regex("\\s{2,}")

    fun formatDictation(
        raw: String,
        shouldCapitalize: Boolean,
        removeFillers: Boolean,
    ): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        if (removeFillers) {
            text = fillerWordRegex.replace(text, " ")
                .replace(multiSpaceRegex, " ")
                .trim()
        }
        if (text.isEmpty()) return ""

        if (shouldCapitalize) {
            val firstLetterIdx = text.indexOfFirst { it.isLetter() }
            if (firstLetterIdx >= 0) {
                val chars = text.toCharArray()
                chars[firstLetterIdx] = chars[firstLetterIdx].uppercaseChar()
                text = String(chars)
            }
        }
        return text
    }

    fun isPasswordField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputType = info.inputType
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    fun supportsComposingText(info: EditorInfo?): Boolean {
        if (info == null) return false
        if (info.inputType == InputType.TYPE_NULL) return false
        val cls = info.inputType and InputType.TYPE_MASK_CLASS
        if (cls == InputType.TYPE_CLASS_NUMBER || cls == InputType.TYPE_CLASS_PHONE) {
            return false
        }
        return true
    }

    fun resolveEnterActionLabel(info: EditorInfo?): EnterKeyType {
        if (info == null) return EnterKeyType.RETURN
        if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) {
            return EnterKeyType.RETURN
        }
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> EnterKeyType.SEARCH
            EditorInfo.IME_ACTION_SEND -> EnterKeyType.SEND
            EditorInfo.IME_ACTION_GO -> EnterKeyType.GO
            EditorInfo.IME_ACTION_NEXT -> EnterKeyType.NEXT
            EditorInfo.IME_ACTION_DONE -> EnterKeyType.DONE
            else -> EnterKeyType.RETURN
        }
    }
}

enum class EnterKeyType(val contentDescription: String) {
    RETURN("New line"),
    SEARCH("Search"),
    SEND("Send"),
    GO("Go"),
    NEXT("Next"),
    DONE("Done"),
}
