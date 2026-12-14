package com.osbin.tumbao

import com.osbin.tumbao.data.Romanizer
import org.junit.Assert.*
import org.junit.Test

class RomanizerTest {
    @Test fun lineas() {
        val casos = listOf("사랑해 너무", "보고 싶어", "한국어", "음악을 들어요", "ありがとう", "きょうは", "ちょっと待って", "カタカナ ラーメン", "Я тебя люблю", "Σ' αγαπώ", "Hola mundo", "君が好き")
        casos.forEach { println("ROM $it -> ${Romanizer.local(it)}") }
        assertEquals("saranghae neomu", Romanizer.local("사랑해 너무"))
        assertEquals("bogo sipeo", Romanizer.local("보고 싶어"))
        assertEquals("eumageul deureoyo", Romanizer.local("음악을 들어요"))
        assertEquals("arigatou", Romanizer.local("ありがとう"))
        assertEquals("kyouha", Romanizer.local("きょうは"))
        assertEquals("ya tebya lyublyu", Romanizer.local("я тебя люблю"))
        assertNull(Romanizer.local("Hola mundo"))
        assertNull(Romanizer.local("君が好き")) // kanji: va a internet
    }
}
