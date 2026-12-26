/*
 * Implementación propia de SPAKE2 sobre edwards25519 para el emparejamiento ADB. Sigue el algoritmo de
 * crypto/curve25519/spake25519.cc de BoringSSL (Copyright 2016 The BoringSSL Authors, Apache License 2.0).
 *
 * El paquete y los nombres coinciden con los que busca Kadb, para no incorporar la biblioteca
 * `spake2-java`, que es GPLv3. No contiene código suyo.
 */
package com.flyfish233.crypto.spake2

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

enum class Spake2Role { Alice, Bob }

// shortcut: BigInteger no es de tiempo constante; aceptable porque el código de emparejamiento es de un solo uso
// y dura minutos. Cambiar a aritmética de campo fija si algún día se usa con contraseñas permanentes.
class Spake2Context(private val role: Spake2Role, private val myName: ByteArray, private val theirName: ByteArray) {
    private var secret = BigInteger.ZERO
    private var scalar = BigInteger.ZERO
    private var hash = ByteArray(0)
    private var mine: ByteArray? = null

    fun generateMessage(password: ByteArray): ByteArray {
        check(mine == null) { "SPAKE2 ya iniciado" }
        secret = le(ByteArray(64).also { SecureRandom().nextBytes(it) }).mod(L).shiftLeft(3)
        hash = MessageDigest.getInstance("SHA-512").digest(password)
        scalar = le(hash).mod(L)
        // Compatibilidad con BoringSSL: múltiplos del orden hasta que los tres bits bajos sean cero.
        for (i in 0..2) if (scalar.testBit(i)) scalar = scalar.add(L.shiftLeft(i))
        return (BASE * secret + (if (role == Spake2Role.Alice) M else N) * scalar).encode().also { mine = it }
    }

    fun processMessage(message: ByteArray?): ByteArray {
        val my = checkNotNull(mine) { "Falta generar el mensaje" }
        require(message != null && message.size == 32) { "Mensaje SPAKE2 no válido" }
        val q = Point.decode(message) + -((if (role == Spake2Role.Alice) N else M) * scalar)
        val shared = (q * secret).encode()
        val alice = role == Spake2Role.Alice
        val sha = MessageDigest.getInstance("SHA-512")
        for (part in listOf(if (alice) myName else theirName, if (alice) theirName else myName, if (alice) my else message, if (alice) message else my, shared, hash)) {
            sha.update(ByteArray(8) { (part.size.toLong() ushr (8 * it)).toByte() }); sha.update(part)
        }
        return sha.digest()
    }

    fun destroy() { secret = BigInteger.ZERO; scalar = BigInteger.ZERO; hash.fill(0) }

    /** Punto de edwards25519 en coordenadas extendidas. */
    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger) {
        operator fun plus(o: Point): Point {
            val a = (y - x) * (o.y - o.x) % P; val b = (y + x) * (o.y + o.x) % P
            val c = t * D2 % P * o.t % P; val d = z * o.z * TWO % P
            val e = b - a; val f = d - c; val g = d + c; val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }
        operator fun unaryMinus() = Point((P - x).mod(P), y, z, (P - t).mod(P))
        operator fun times(k: BigInteger): Point {
            var r = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
            for (i in k.bitLength() - 1 downTo 0) { r += r; if (k.testBit(i)) r += this }
            return r
        }
        fun encode(): ByteArray {
            val i = z.modInverse(P); val ax = x * i % P; val ay = y * i % P
            val v = if (ax.testBit(0)) ay.setBit(255) else ay
            val b = v.toByteArray(); return ByteArray(32) { n -> if (n < b.size) b[b.size - 1 - n] else 0 }
        }
        companion object {
            fun decode(b: ByteArray): Point {
                val v = le(b); val y = v.clearBit(255)
                require(y < P) { "Punto no válido" }
                val yy = y * y % P; val u = (yy - BigInteger.ONE).mod(P); val w = (D * yy + BigInteger.ONE).mod(P)
                val xx = u * w.modInverse(P) % P
                var x = xx.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
                if ((x * x - xx).mod(P).signum() != 0) x = x * I % P
                require((x * x - xx).mod(P).signum() == 0) { "El punto no está en la curva" }
                if (x.testBit(0) != v.testBit(255)) x = (P - x).mod(P)
                return Point(x, y, BigInteger.ONE, x * y % P)
            }
        }
    }

    private companion object {
        val TWO: BigInteger = BigInteger.valueOf(2)
        val P: BigInteger = TWO.pow(255) - BigInteger.valueOf(19)
        val L: BigInteger = TWO.pow(252) + BigInteger("27742317777372353535851937790883648493")
        val D: BigInteger = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
        val D2: BigInteger = (D * TWO).mod(P)
        val I: BigInteger = TWO.modPow((P - BigInteger.ONE).shiftRight(2), P)
        fun le(b: ByteArray) = BigInteger(1, b.reversedArray())
        fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val BASE = Point.decode(hex("58" + "66".repeat(31)))
        val M = Point.decode(hex("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e"))
        val N = Point.decode(hex("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778"))
    }
}
