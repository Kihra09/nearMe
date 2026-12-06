package com.offlinemsg.ui

/**
 * Safety number: both phones compute the same 6 groups of digits from the two identity keys.
 * If they match when you compare them in person or on a call, nobody is sitting in the middle.
 */
fun safetyNumber(mine: ByteArray, theirs: ByteArray): String {
    var cmp = 0
    for (i in 0 until minOf(mine.size, theirs.size)) {
        val d = (mine[i].toInt() and 255) - (theirs[i].toInt() and 255)
        if (d != 0) { cmp = d; break }
    }
    val first = if (cmp <= 0) mine else theirs
    val second = if (cmp <= 0) theirs else mine
    val h = java.security.MessageDigest.getInstance("SHA-256").digest(first + second)
    return (0 until 6).joinToString("  ") { i ->
        (((h[2 * i].toInt() and 255) shl 8) or (h[2 * i + 1].toInt() and 255)).rem(100000).toString().padStart(5, '0')
    }
}
