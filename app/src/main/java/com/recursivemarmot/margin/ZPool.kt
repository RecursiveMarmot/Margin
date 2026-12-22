package com.recursivemarmot.margin

import android.content.Context
import androidx.compose.runtime.*
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import java.time.LocalDate
import java.util.UUID

internal const val DEFAULT_Z = "default"
internal const val DAILY_Z = 10
internal data class ZSlot(val id:String, val label:String, val ready:Boolean=false,
                          val day:LocalDate?=null, val used:Int=0) {
    fun remaining(today:LocalDate) = if(day==today) (DAILY_Z-used).coerceIn(0,DAILY_Z) else DAILY_Z
    fun downloaded(today:LocalDate) = copy(day=today,used=(DAILY_Z-remaining(today)+1).coerceAtMost(DAILY_Z))
}

internal fun nextZ(slots:List<ZSlot>, active:String, auto:Boolean, today:LocalDate):String {
    val index=slots.indexOfFirst { it.id==active }
    if(index<0) return DEFAULT_Z
    if(!auto || !slots[index].ready || slots[index].remaining(today)>0) return active
    for(i in 1 until slots.size) {
        val candidate=slots[(index+i)%slots.size]
        if(candidate.ready && candidate.remaining(today)>0) return candidate.id
    }
    return active
}

internal class ZPool(context:Context) {
    private val prefs=context.getSharedPreferences("z_profiles",Context.MODE_PRIVATE)
    val supported by lazy { runCatching { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }.getOrDefault(false) }
    var slots by mutableStateOf(prefs.getString("ids",DEFAULT_Z)!!.split(",").map { id ->
        ZSlot(id,prefs.getString("name$id","默认账号")!!,prefs.getBoolean("ready$id",false),
            prefs.getString("day$id",null)?.let(LocalDate::parse),prefs.getInt("used$id",0))
    })
        private set
    var active by mutableStateOf(prefs.getString("active",DEFAULT_Z)!!)
        private set
    var auto by mutableStateOf(prefs.getBoolean("auto",false))
        private set
    val current get()=slots.first { it.id==active }
    private fun save(slot:ZSlot) {
        slots=slots.map { if(it.id==slot.id) slot else it }
        prefs.edit().putString("name"+slot.id,slot.label).putBoolean("ready"+slot.id,slot.ready)
            .putString("day"+slot.id,slot.day?.toString()).putInt("used"+slot.id,slot.used).apply()
    }
    fun add(label:String):String {
        val slot=ZSlot("margin_"+UUID.randomUUID(),label)
        slots=slots+slot
        prefs.edit().putString("ids",slots.joinToString(","){it.id}).putString("name"+slot.id,label).apply()
        return slot.id
    }
    fun select(id:String) {
        active=id
        prefs.edit().putString("active",id).apply()
    }
    fun automatic(value:Boolean) {
        auto=value
        prefs.edit().putBoolean("auto",value).apply()
        rotate()
    }
    fun rotate() {
        if(auto && supported) {
            val target=nextZ(slots,active,auto,LocalDate.now())
            if(target!=active) select(target)
        }
    }
    fun configure(id:String,label:String,left:Int,ready:Boolean) {
        val slot=slots.first { it.id==id }
        save(slot.copy(label=label,day=LocalDate.now(),used=DAILY_Z-left,ready=ready))
    }
    fun record(id:String) {
        val slot=slots.find { it.id==id } ?: return
        save(slot.downloaded(LocalDate.now()))
        if(active==id) rotate()
    }
    fun remove(id:String):Boolean {
        if(id==DEFAULT_Z || !supported) return false
        val removed=runCatching {
            val store=ProfileStore.getInstance()
            id !in store.allProfileNames || store.deleteProfile(id)
        }.getOrDefault(false)
        if(!removed) return false
        if(active==id) select(DEFAULT_Z)
        slots=slots.filterNot { it.id==id }
        prefs.edit().putString("ids",slots.joinToString(","){it.id}).remove("name$id")
            .remove("ready$id").remove("day$id").remove("used$id").apply()
        return true
    }
}

@Composable
internal fun zToday():LocalDate {
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while(true) {
            kotlinx.coroutines.delay(30000)
            today=LocalDate.now()
        }
    }
    return today
}
