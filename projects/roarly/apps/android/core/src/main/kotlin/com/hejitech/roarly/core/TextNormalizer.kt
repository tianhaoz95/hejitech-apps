package com.hejitech.roarly.core

import java.text.Normalizer

data class Token(
    val text: String,
    val endsClause: Boolean = false,
    val endsSentence: Boolean = false,
) {
    val effectiveEndsClause: Boolean get() = endsClause || endsSentence
}

object TextNormalizer {
    private const val SENTENCE_ENDERS = ".!?…。！？"
    private const val CLAUSE_ENDERS = ",;:—–\"“”()，、；：「」『』（）《》"
    private val COMBINING_MARKS = Regex("\\p{InCombiningDiacriticalMarks}+")

    // Common Traditional -> Simplified Han fallback when android.icu.text.Transliterator is not on classpath (JVM tests / API < 29).
    private val TRAD_TO_SIMP: Map<Char, Char> = mapOf(
        '獅' to '狮', '貓' to '猫', '馬' to '马', '鳥' to '鸟', '魚' to '鱼', '龍' to '龙', '雞' to '鸡',
        '鴨' to '鸭', '鵝' to '鹅', '豬' to '猪', '驢' to '驴', '風' to '风', '雲' to '云', '電' to '电',
        '車' to '车', '火' to '火', '飛' to '飞', '機' to '机', '門' to '门', '鐘' to '钟', '鈴' to '铃',
        '開' to '开', '關' to '关', '來' to '来', '說' to '说', '話' to '话', '叫' to '叫', '響' to '响',
        '聲' to '声', '聽' to '听', '見' to '见', '沒' to '没', '這' to '这', '個' to '个', '們' to '们',
        '時' to '时', '後' to '后', '裡' to '里', '邊' to '边', '過' to '过', '進' to '进', '還' to '还',
        '從' to '从', '對' to '对', '會' to '会', '讓' to '让', '給' to '给', '著' to '着', '點' to '点',
        '頭' to '头', '氣' to '气', '無' to '无', '夢' to '梦', '覺' to '觉', '經' to '经', '結' to '结',
        '束' to '束', '停' to '停', '靜' to '静', '遠' to '远', '離' to '离', '逃' to '逃', '跑' to '跑',
        '追' to '追', '撲' to '扑', '嚇' to '吓', '驚' to '惊', '號' to '号', '鳴' to '鸣', '嘯' to '啸',
    )

    private val icuTransliterator: Any? by lazy {
        try {
            val clazz = Class.forName("android.icu.text.Transliterator")
            val getInstance = clazz.getMethod("getInstance", String::class.java)
            getInstance.invoke(null, "Traditional-Simplified")
        } catch (_: Throwable) {
            null
        }
    }

    fun traditionalToSimplified(text: String): String {
        val trans = icuTransliterator
        if (trans != null) {
            try {
                val method = trans.javaClass.getMethod("transliterate", String::class.java)
                val result = method.invoke(trans, text) as? String
                if (result != null) return result
            } catch (_: Throwable) {
            }
        }
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(TRAD_TO_SIMP[ch] ?: ch)
        }
        return sb.toString()
    }

    fun isHan(codePoint: Int): Boolean =
        (codePoint in 0x3400..0x4DBF) ||
            (codePoint in 0x4E00..0x9FFF) ||
            (codePoint in 0xF900..0xFAFF) ||
            (codePoint in 0x20000..0x2EBEF)

    fun foldDiacritics(text: String): String {
        val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
        return COMBINING_MARKS.replace(decomposed, "")
    }

    fun tokens(text: String): List<Token> {
        val result = mutableListOf<Token>()
        val current = StringBuilder()

        fun flush(endsClause: Boolean, endsSentence: Boolean = false) {
            if (current.isNotEmpty()) {
                var word = current.toString().replace('’', '\'')
                if (word.endsWith("'s")) word = word.dropLast(2)
                word = word.trim('\'')
                if (word.isNotEmpty()) {
                    result.add(Token(text = word, endsClause = endsClause || endsSentence, endsSentence = endsSentence))
                }
                current.setLength(0)
            } else if (endsClause && result.isNotEmpty()) {
                val last = result[result.lastIndex]
                result[result.lastIndex] = Token(
                    text = last.text,
                    endsClause = true,
                    endsSentence = last.endsSentence || endsSentence,
                )
            }
        }

        var source = foldDiacritics(text.lowercase())
        if (source.codePoints().anyMatch { isHan(it) }) {
            source = traditionalToSimplified(source)
        }

        var i = 0
        while (i < source.length) {
            val cp = source.codePointAt(i)
            val charCount = Character.charCount(cp)
            if (isHan(cp)) {
                flush(endsClause = false)
                result.add(Token(text = String(Character.toChars(cp))))
            } else if (charCount == 1) {
                val ch = source[i]
                when {
                    ch.isLetter() || ch.isDigit() || ch == '\'' || ch == '’' -> current.append(ch)
                    ch in SENTENCE_ENDERS -> flush(endsClause = true, endsSentence = true)
                    ch in CLAUSE_ENDERS -> flush(endsClause = true)
                    else -> flush(endsClause = false)
                }
            } else {
                flush(endsClause = false)
            }
            i += charCount
        }
        flush(endsClause = false)
        return result
    }

    fun words(phrase: String): List<String> = tokens(phrase).map { it.text }

    fun matches(word: String, trigger: String, plurals: List<Pair<String, String>> = StoryLanguage.ENGLISH.lexicon.plurals): Boolean {
        if (word == trigger) return true
        for ((singular, plural) in plurals) {
            if (trigger.endsWith(singular)) {
                if (word == trigger.dropLast(singular.length) + plural) return true
            }
        }
        return false
    }
}
