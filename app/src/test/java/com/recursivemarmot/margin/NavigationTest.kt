package com.recursivemarmot.margin

import org.junit.Assert.*
import org.junit.Test

class NavigationTest {
    @Test fun tapZones() {
        assertEquals(-1,tapZone(100f,1000))
        assertEquals(0,tapZone(300f,1000))
        assertEquals(0,tapZone(700f,1000))
        assertEquals(1,tapZone(701f,1000))
    }

    @Test fun pageNumbers() {
        assertEquals(0,destination("1",343))
        assertEquals(342,destination("343",343))
        listOf("0","-1","344","","999999999999").forEach { assertNull(destination(it,343)) }
    }
    @Test fun repeatedWords() {
        assertEquals(4,markIndex("abc abc","abc",4))
        assertEquals(0,markIndex("abc abc","abc",42))
        assertEquals(-1,markIndex("abc","xyz",0))
    }
}
