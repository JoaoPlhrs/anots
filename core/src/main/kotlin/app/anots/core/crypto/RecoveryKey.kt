package app.anots.core.crypto

/**
 * Recovery key: 32 random bytes (256 bits) shown once to the user as Crockford base32 in groups
 * of 4 characters, with a 2-character checksum to catch typos.
 * Because it is high-entropy, it is stretched with HKDF only (no password hashing needed).
 */
object RecoveryKey {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val RAW_SIZE = 32

    fun generate(): ByteArray = Bytes.random(RAW_SIZE)

    fun format(raw: ByteArray): String {
        require(raw.size == RAW_SIZE)
        val body = encode(raw)
        val check = checksum(raw)
        return (body + check).chunked(4).joinToString("-")
    }

    /** Parses user input; tolerant to spaces, dashes, lower case and the usual O/0 I/L/1 confusions. */
    fun parse(input: String): ByteArray? {
        val cleaned = input.uppercase()
            .filter { !it.isWhitespace() && it != '-' }
            .map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }
            .joinToString("")
        // 32 bytes = 256 bits -> 52 base32 chars (last char carries 1 padding bit) + 2 checksum chars.
        if (cleaned.length != 54) return null
        if (cleaned.any { ALPHABET.indexOf(it) < 0 }) return null
        val raw = decode(cleaned.substring(0, 52)) ?: return null
        if (checksum(raw) != cleaned.substring(52)) return null
        return raw
    }

    private fun checksum(raw: ByteArray): String {
        val h = Bytes.sha256(raw)
        val v = ((h[0].toInt() and 0xff) shl 8) or (h[1].toInt() and 0xff)
        return "${ALPHABET[(v shr 5) and 31]}${ALPHABET[v and 31]}"
    }

    private fun encode(data: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                sb.append(ALPHABET[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    private fun decode(text: String): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in text) {
            buffer = (buffer shl 5) or ALPHABET.indexOf(c)
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        // Remaining padding bits must be zero for a canonical encoding.
        if (buffer and ((1 shl bits) - 1) != 0) return null
        val bytes = out.toByteArray()
        return if (bytes.size == RAW_SIZE) bytes else null
    }
}
