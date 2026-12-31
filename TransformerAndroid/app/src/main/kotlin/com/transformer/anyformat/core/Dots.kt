package com.transformer.anyformat.core

/** The square of black and white dots that cameras can read. Only for short addresses: up to 42 letters. */
object Dots {
    /** How many bytes a square holds, and how many are added to repair it. */
    private val sizes = listOf(16 to 10, 28 to 16, 44 to 26)

    /** Row by row; true is black. Without the white edge it needs around it. */
    fun code(text: String): Array<BooleanArray> {
        val bytes = text.encodeToByteArray()
        val version = sizes.indexOfFirst { bytes.size <= it.first - 2 } + 1
        require(version > 0) { "too long" }
        val (room, repairs) = sizes[version - 1]
        val bits = ArrayList<Boolean>()
        fun put(value: Int, count: Int) { for (i in count - 1 downTo 0) bits += value shr i and 1 == 1 }
        put(4, 4); put(bytes.size, 8)
        for (b in bytes) put(b.toInt() and 255, 8)
        repeat(minOf(4, room * 8 - bits.size)) { bits += false }
        while (bits.size % 8 != 0) bits += false
        val data = IntArray(room) { n -> if (n * 8 < bits.size) (0..7).fold(0) { sum, i -> sum * 2 + if (bits[n * 8 + i]) 1 else 0 } else if ((n - bits.size / 8) % 2 == 0) 0xEC else 0x11 }
        val all = data + repair(data, repairs)

        val side = 17 + version * 4
        val black = Array(side) { BooleanArray(side) }
        val fixed = Array(side) { BooleanArray(side) }
        fun set(x: Int, y: Int, on: Boolean) { if (x in 0 until side && y in 0 until side) { black[y][x] = on; fixed[y][x] = true } }
        // What a camera looks for first: three big squares, a small one, and two dotted lines between them.
        for (i in 0 until side) { set(6, i, i % 2 == 0); set(i, 6, i % 2 == 0) }
        for ((x, y) in listOf(3 to 3, side - 4 to 3, 3 to side - 4)) for (dy in -4..4) for (dx in -4..4) maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)).let { set(x + dx, y + dy, it != 2 && it != 4) }
        if (version > 1) for (dy in -2..2) for (dx in -2..2) set(side - 7 + dx, side - 7 + dy, maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy)) != 1)
        fun format(mask: Int) {
            var rest = mask
            repeat(10) { rest = rest shl 1 xor (rest shr 9) * 0x537 }
            val word = (mask shl 10 or rest) xor 0x5412
            fun bit(i: Int) = word shr i and 1 == 1
            for (i in 0..5) set(8, i, bit(i))
            set(8, 7, bit(6)); set(8, 8, bit(7)); set(7, 8, bit(8))
            for (i in 9..14) set(14 - i, 8, bit(i))
            for (i in 0..7) set(side - 1 - i, 8, bit(i))
            for (i in 8..14) set(8, side - 15 + i, bit(i))
            set(8, side - 8, true)
        }
        format(0)
        // In pairs of columns from the right, up and down.
        var at = 0
        var right = side - 1
        while (right > 0) {
            if (right == 6) right--
            for (step in 0 until side) for (x in intArrayOf(right, right - 1)) {
                val y = if ((right + 1) and 2 == 0) side - 1 - step else step
                if (!fixed[y][x] && at < all.size * 8) { black[y][x] = all[at / 8] shr (7 - at % 8) and 1 == 1; at++ }
            }
            right -= 2
        }
        // One of eight patterns is laid over it: the one that leaves the fewest blocks of the same colour.
        fun flip(mask: Int) { for (y in 0 until side) for (x in 0 until side) if (!fixed[y][x] && covers(mask, x, y)) black[y][x] = !black[y][x] }
        fun blocks(): Int { var n = 0; for (y in 1 until side) for (x in 1 until side) if (black[y][x] == black[y - 1][x] && black[y][x] == black[y][x - 1] && black[y][x] == black[y - 1][x - 1]) n++; return n }
        val best = (0..7).minBy { mask -> flip(mask); format(mask); blocks().also { flip(mask) } }
        flip(best)
        format(best)
        return black
    }

    private fun covers(mask: Int, x: Int, y: Int) = when (mask) {
        0 -> (x + y) % 2; 1 -> y % 2; 2 -> x % 3; 3 -> (x + y) % 3; 4 -> (x / 3 + y / 2) % 2; 5 -> x * y % 2 + x * y % 3; 6 -> (x * y % 2 + x * y % 3) % 2; else -> ((x + y) % 2 + x * y % 3) % 2
    } == 0

    private fun times(a: Int, b: Int): Int { var z = 0; for (i in 7 downTo 0) { z = z shl 1 xor (z shr 7) * 0x11D; z = z xor (b shr i and 1) * a }; return z }
    private fun repair(data: IntArray, count: Int): IntArray {
        val divisor = IntArray(count).apply { this[count - 1] = 1 }
        var root = 1
        repeat(count) { for (j in 0 until count) divisor[j] = times(divisor[j], root) xor if (j + 1 < count) divisor[j + 1] else 0; root = times(root, 2) }
        val rest = IntArray(count)
        for (b in data) { val factor = b xor rest[0]; rest.copyInto(rest, 0, 1); rest[count - 1] = 0; for (j in 0 until count) rest[j] = rest[j] xor times(divisor[j], factor) }
        return rest
    }
}
