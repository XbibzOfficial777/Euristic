package com.app.euristic.lyrics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaxsenixParserTest {
    @Test
    fun wordRowsBecomeWordSync() {
        val body = """[
          {"timestamp":25096,"background":false,"text":[
            {"text":"Menari-nari ","timestamp":25096},
            {"text":"tawamu","timestamp":29136}]},
          {"timestamp":35620,"background":false,"text":[
            {"text":"Mengisi ","timestamp":35620},
            {"text":"hari","timestamp":38000}]},
          {"timestamp":40000,"background":true,"text":[
            {"text":"(bg)","timestamp":40000}]}
        ]"""
        val result = PaxsenixParser.parse(body)!!
        assertEquals(LyricsSync.WORD, result.sync)
        assertEquals(2, result.lines.size)
        assertEquals("Menari-nari tawamu", result.lines[0].text)
        assertEquals(29136L, result.lines[0].words[0].endMs)
        assertEquals(35620L, result.lines[0].endMs)
        assertEquals("Paxsenix", result.provider)
    }

    @Test
    fun garbageIsNull() {
        assertNull(PaxsenixParser.parse("not json"))
        assertNull(PaxsenixParser.parse("[]"))
    }
}
