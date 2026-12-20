package com.recursivemarmot.margin

import kotlinx.coroutines.*
import org.json.*

internal enum class Translation { WORD, TERM, SENTENCE }
internal fun translatingEnglish(text:String)=text.count {it in '\u3400'..'\u9fff'}>=
    maxOf(1,text.count {it in 'a'..'z'||it in 'A'..'Z'}/3)
internal fun translationKind(text:String):Translation {
    val t=text.trim()
    return when {
        Regex("[a-zA-Z]+(['-][a-zA-Z]+)*").matches(t) -> Translation.WORD
        Regex("(?i)(i|they|we|it|you|he|she|do|does|did|is|are|can|will) .+").matches(t) -> Translation.SENTENCE
        Regex("[a-zA-Z-]+( [a-zA-Z-]+){1,3}").matches(t) ||
            Regex("[一-龥]{1,6}").matches(t) -> Translation.TERM
        else -> Translation.SENTENCE
    }
}
internal fun translationPrompt(text:String):String {
    val target=if(translatingEnglish(text)) "英文（English）" else "简体中文"
    return "目标语言为$target。body 必须只用目标语言。"+when(translationKind(text)) {
        Translation.WORD -> "翻译单词，给出词性和简短语境义。"
        Translation.TERM -> "翻译术语或短语，优先采用财经语境的通用译法，简要释义。"
        Translation.SENTENCE -> "逐句完整翻译段落，只给连贯译文，禁止重复原文、词表、词性和解释。"
    }+"严格保留数字、百分号、正负号、货币单位及否定含义。"
}
internal fun validTranslation(text:String,result:String):Boolean {
    val han=result.any {it in '一'..'龥'}
    val latin=result.any {it in 'A'..'Z'||it in 'a'..'z'}
    if(translatingEnglish(text)) return latin && !han
    if(translationKind(text)==Translation.SENTENCE &&
        listOf("名词，","动词，","词性：","原文：").any { it in result }) return false
    return han || text.none {it.isLetter()}
}

internal fun resolveQuote(rows:List<Passage>,id:Int,quote:String):Passage? {
    if(quote.isBlank()) return null
    rows.getOrNull(id-1)?.takeIf {quote in it.text}?.let {return it.copy(text=quote)}
    if(quote.count { !it.isWhitespace() }<4) return null
    fun compact(t:String)=t.filterNot(Char::isWhitespace)
    val key=compact(quote)
    val row=rows.singleOrNull {key in compact(it.text)} ?: return null
    val start=compact(row.text).indexOf(key)
    val positions=row.text.indices.filterNot {row.text[it].isWhitespace()}
    return row.copy(text=row.text.substring(positions[start],positions[start+key.length-1]+1))
}

internal fun mergeSummaries(parts:List<Answer>):Answer {
    val refs=mutableListOf<Passage>()
    val seen=mutableSetOf<String>()
    val lines=mutableListOf<String>()
    parts.forEach { part ->
        val bullets=part.body.split(Regex("""\n\n(?=\[\d+])"""))
        part.sources.forEachIndexed { i,ref ->
            val text=bullets.getOrNull(i)?.substringAfter("] ") ?: return@forEachIndexed
            if(seen.add(text.filterNot(Char::isWhitespace))) {
                refs+=ref
                lines+="[${refs.size}] $text"
            }
        }
    }
    return Answer(lines.joinToString("\n\n").ifEmpty {"未找到可核对的依据，请调整问题或范围。"},refs)
}

internal suspend fun <T> retryModel(block:suspend (Int)->T):T {
    try { return block(0) }
    catch(e:CancellationException){ throw e }
    catch(e:Exception) {
        if(e !is JSONException && e !is IllegalArgumentException && e !is java.io.IOException &&
            !(e is ModelError && e.status in 500..599)) throw e
        delay(400)
        return block(1)
    }
}

internal fun partialText(raw:String):String {
    val field=Regex(""""(?:body|answer)"\s*:\s*"((?:[^"\\]|\\.)*)""")
    return field.findAll(raw).joinToString("\n") {
        it.groupValues[1].replace("\\n","\n").replace("\\\"","\"")
    }
}
