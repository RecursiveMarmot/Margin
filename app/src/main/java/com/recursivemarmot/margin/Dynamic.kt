package com.recursivemarmot.margin

fun matchesLanguage(hit:Hit,language:Int):Boolean {
    if(language==0) return true
    val chinese=when {
        hit.info.startsWith("英文") || "· eng" in hit.info -> false
        hit.info.startsWith("中文") || "· chi" in hit.info || "· zho" in hit.info -> true
        else -> hit.title.any { it in '\u3400'..'\u9fff' }
    }
    return if(language==1) chinese else !chinese &&
        (hit.info.startsWith("英文") || "· eng" in hit.info || hit.title.any { it in 'A'..'Z' || it in 'a'..'z' })
}
