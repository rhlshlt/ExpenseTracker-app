package io.github.rhlshlt.expensetracker.domain

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The only thing that can open the user's cloud data on a new phone. It never leaves the phone.
 *
 * Holds 128 random bits and 12 check bits, written as 7 groups of 4 characters. The check bits
 * catch a mistyped code straight away, instead of reporting it as the wrong one.
 */
class RecoveryCode private constructor(private val secret: ByteArray) {

    fun bytes(): ByteArray = secret.copyOf()

    /** For example "KP7M-4XQ2-N9TD-W3HC-8RVE-Z6JA-5BGK". */
    val text: String
        get() {
            var value = BigInteger(1, secret).shiftLeft(CHECK_BITS).or(BigInteger.valueOf(check(secret).toLong()))
            val characters = CharArray(LENGTH)
            for (index in LENGTH - 1 downTo 0) {
                characters[index] = ALPHABET[value.and(BigInteger.valueOf(31)).toInt()]
                value = value.shiftRight(5)
            }
            return characters.concatToString().chunked(GROUP).joinToString("-")
        }

    val groups: List<String> get() = text.split('-')

    override fun equals(other: Any?) = other is RecoveryCode && secret.contentEquals(other.secret)
    override fun hashCode() = secret.contentHashCode()

    /** Never prints the code, so it cannot end up in a log by accident. */
    override fun toString() = "RecoveryCode(hidden)"

    companion object {
        /** No I, L, O or U, because they are easily confused with other characters. */
        private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val SECRET_BYTES = 16
        private const val CHECK_BITS = 12
        const val LENGTH = (SECRET_BYTES * 8 + CHECK_BITS) / 5
        const val GROUP = 4

        fun create(random: SecureRandom = SecureRandom()) =
            RecoveryCode(ByteArray(SECRET_BYTES).also(random::nextBytes))

        /** The characters that count, as the app writes them: without spaces or dashes, and confused ones corrected. */
        fun clean(input: String): String = input.uppercase().filter(Char::isLetterOrDigit)
            .replace('O', '0').replace('I', '1').replace('L', '1')

        /** Accepts everything that [clean] can put right. Null if it cannot be a code. */
        fun parse(input: String): RecoveryCode? {
            val cleaned = clean(input)
            if (cleaned.length != LENGTH) return null
            var value = BigInteger.ZERO
            for (character in cleaned) {
                val digit = ALPHABET.indexOf(character)
                if (digit < 0) return null
                value = value.shiftLeft(5).or(BigInteger.valueOf(digit.toLong()))
            }
            val found = value.and(BigInteger.valueOf((1L shl CHECK_BITS) - 1)).toInt()
            val bytes = value.shiftRight(CHECK_BITS).toByteArray()
            // toByteArray() adds a sign byte or drops leading zeros, so bring it back to 16 bytes.
            val secret = ByteArray(SECRET_BYTES)
            val count = minOf(bytes.size, SECRET_BYTES)
            bytes.copyInto(secret, SECRET_BYTES - count, bytes.size - count)
            return if (check(secret) == found) RecoveryCode(secret) else null
        }

        private fun check(secret: ByteArray): Int {
            val hash = MessageDigest.getInstance("SHA-256").digest(secret)
            return ((hash[0].toInt() and 0xFF) shl 4) or ((hash[1].toInt() and 0xFF) shr 4)
        }
    }
}
