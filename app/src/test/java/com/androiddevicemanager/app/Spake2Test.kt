package com.androiddevicemanager.app

import com.flyfish233.crypto.spake2.Spake2Context
import com.flyfish233.crypto.spake2.Spake2Role
import org.junit.Assert.*
import org.junit.Test

class Spake2Test {
    private val a = "adb pair client\u0000".toByteArray()
    private val b = "adb pair server\u0000".toByteArray()
    private fun run(pa: String, pb: String): Pair<ByteArray, ByteArray> {
        val x = Spake2Context(Spake2Role.Alice, a, b); val y = Spake2Context(Spake2Role.Bob, b, a)
        val mx = x.generateMessage(pa.toByteArray()); val my = y.generateMessage(pb.toByteArray())
        return x.processMessage(my) to y.processMessage(mx)
    }
    @Test fun mismaClaveConElMismoCodigo() = repeat(12) { val (k, l) = run("12345$it", "12345$it"); assertEquals(64, k.size); assertArrayEquals(k, l) }
    @Test fun claveDistintaConOtroCodigo() { val (k, l) = run("123456", "123457"); assertFalse(k.contentEquals(l)) }
    @Test fun rechazaMensajesInvalidos() {
        val x = Spake2Context(Spake2Role.Alice, a, b); x.generateMessage(byteArrayOf(1))
        assertThrows(IllegalArgumentException::class.java) { x.processMessage(ByteArray(31)) }
        assertThrows(IllegalArgumentException::class.java) { x.processMessage(ByteArray(32) { -1 }) }
    }
}
