package com.recursivemarmot.margin

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test

class ZPoolTest {
    private val date=LocalDate.of(2026,12,31)
    private val a=ZSlot("a","A",true,date,9)
    private val b=ZSlot("b","B",true,date,3)
    @Test fun independentCounts() {
        assertEquals(0,a.downloaded(date).remaining(date))
        assertEquals(7,b.remaining(date))
    }
    @Test fun dailyReset() {
        val tomorrow=date.plusDays(1)
        assertEquals(10,a.remaining(tomorrow))
        assertEquals(9,a.downloaded(tomorrow).remaining(tomorrow))
    }
    @Test fun noSwitchBeforeLimit() {
        assertEquals("a",nextZ(listOf(a,b),"a",true,date))
    }
    @Test fun disabledAndExhausted() {
        val full=a.downloaded(date)
        assertEquals("a",nextZ(listOf(full,b),"a",false,date))
        assertEquals("a",nextZ(listOf(full,b.copy(used=10)),"a",true,date))
        assertEquals(0,full.downloaded(date).remaining(date))
    }
    @Test fun skipUnconfirmedAndWrap() {
        val slots=listOf(b,a.downloaded(date),ZSlot("c","C"))
        assertEquals("b",nextZ(slots,"a",true,date))
    }
    @Test fun keepUnconfirmed() {
        assertEquals("a",nextZ(listOf(a.copy(ready=false,used=10),b),"a",true,date))
    }
}