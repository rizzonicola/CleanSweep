/*
 * CleanSweep
 * Copyright (c) 2025 LoopOtto
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package com.cleansweep.domain.util

import android.graphics.Bitmap
import androidx.core.graphics.scale
import kotlin.math.sqrt

/**
 * A utility object for creating and comparing "difference" perceptual hashes (dHash) for images.
 * This implementation is self-contained and requires no external libraries.
 */
object PHashUtil {

    private const val HASH_WIDTH = 9
    private const val HASH_HEIGHT = 8

    /**
     * Calculates the "difference hash" (dHash) of a given bitmap.
     *
     * The process is as follows:
     * 1. **Resize:** The image is scaled down to a small, fixed size (9x8) to remove details.
     * 2. **Grayscale:** The scaled image is converted to grayscale.
     * 3. **Calculate Differences:** It computes the difference between adjacent pixels, row by row.
     *    If the pixel on the right is brighter than the one on the left, the bit is '1', otherwise it's '0'.
     * 4. **Construct:** The resulting bits are combined to form a single 64-bit hash, represented as a hex string.
     *
     * This method is more robust against simple brightness/contrast changes than an average hash.
     *
     * @param bitmap The input image to hash.
     * @return A 16-character hexadecimal string representing the perceptual hash.
     */
    fun calculateDHash(bitmap: Bitmap): String {
        // 1. Resize the bitmap to HASH_WIDTH x HASH_HEIGHT.
        val scaledBitmap = bitmap.scale(HASH_WIDTH, HASH_HEIGHT)
        try {
            val pixels = IntArray(HASH_WIDTH * HASH_HEIGHT)
            scaledBitmap.getPixels(pixels, 0, HASH_WIDTH, 0, 0, HASH_WIDTH, HASH_HEIGHT)

            // 2. Build the 64-bit hash directly; no string/BigInteger round-trip.
            // Luminance once per pixel (was recomputed for both neighbours).
            val luminance = DoubleArray(pixels.size) { getLuminance(pixels[it]) }
            var hash = 0uL
            for (y in 0 until HASH_HEIGHT) {
                for (x in 0 until HASH_WIDTH - 1) {
                    val leftPixelIndex = y * HASH_WIDTH + x
                    val rightPixelIndex = leftPixelIndex + 1
                    hash = hash shl 1
                    if (luminance[rightPixelIndex] > luminance[leftPixelIndex]) {
                        hash = hash or 1uL
                    }
                }
            }
            return hash.toString(16).padStart(16, '0')
        } finally {
            // Bitmap.scale() may return the receiver itself when the size already
            // matches; never recycle a bitmap owned by the caller.
            if (scaledBitmap !== bitmap && !scaledBitmap.isRecycled) scaledBitmap.recycle()
        }
    }

    /**
     * Standard deviation of luminance on a small downscale. Near-flat frames
     * (black frames, solid logos, fades) carry almost no identifying
     * information: their dHash matches countless unrelated videos, so callers
     * must not let such a frame establish similarity on its own.
     */
    fun luminanceStdDev(bitmap: Bitmap): Double {
        val scaledBitmap = bitmap.scale(32, 32)
        try {
            val pixels = IntArray(scaledBitmap.width * scaledBitmap.height)
            scaledBitmap.getPixels(pixels, 0, scaledBitmap.width, 0, 0, scaledBitmap.width, scaledBitmap.height)
            if (pixels.isEmpty()) return 0.0
            val luminance = DoubleArray(pixels.size) { getLuminance(pixels[it]) }
            var sum = 0.0
            for (value in luminance) sum += value
            val mean = sum / pixels.size
            var squaredDiffSum = 0.0
            for (value in luminance) {
                val diff = value - mean
                squaredDiffSum += diff * diff
            }
            return sqrt(squaredDiffSum / pixels.size)
        } finally {
            if (scaledBitmap !== bitmap && !scaledBitmap.isRecycled) scaledBitmap.recycle()
        }
    }

    /**
     * Strictly parses a 64-bit dHash: exactly 16 hexadecimal characters.
     * Returns null for anything else (legacy/corrupt cache values included),
     * so invalid hashes can never compare as similar.
     */
    fun parseHashOrNull(hash: String): ULong? {
        if (hash.length != 16) return null
        var value = 0uL
        for (char in hash) {
            val digit = when (char) {
                in '0'..'9' -> char - '0'
                in 'a'..'f' -> char - 'a' + 10
                in 'A'..'F' -> char - 'A' + 10
                else -> return null
            }
            value = (value shl 4) or digit.toULong()
        }
        return value
    }

    fun isValidHash(hash: String): Boolean = parseHashOrNull(hash) != null

    /** Hamming distance between two already-parsed hashes. */
    fun hammingDistance(hash1: ULong, hash2: ULong): Int = (hash1 xor hash2).countOneBits()

    private fun getLuminance(color: Int): Double {
        // Standard luminance calculation
        // Same coefficients/values as Color.red/green/blue, without calls.
        return 0.299 * ((color shr 16) and 0xFF) +
            0.587 * ((color shr 8) and 0xFF) +
            0.114 * (color and 0xFF)
    }

    /**
     * Calculates the Hamming distance between two perceptual hash strings.
     * The Hamming distance is the number of positions at which the corresponding bits are different.
     * A lower distance means the images are more similar.
     *
     * @param hash1 The first hexadecimal hash string.
     * @param hash2 The second hexadecimal hash string.
     * @return The integer distance (number of differing bits). Returns
     * [Int.MAX_VALUE] if either hash is invalid: an unparseable hash must
     * fail closed and never satisfy a `<= threshold` similarity test.
     */
    fun hammingDistance(hash1: String, hash2: String): Int {
        val h1 = parseHashOrNull(hash1) ?: return Int.MAX_VALUE
        val h2 = parseHashOrNull(hash2) ?: return Int.MAX_VALUE
        return hammingDistance(h1, h2)
    }

    /**
     * Fail-closed similarity test: true only when both hashes parse
     * strictly, the threshold is non-negative and the Hamming distance
     * is within it. An invalid/corrupt cached hash is similar to nothing,
     * including itself.
     */
    fun isSimilar(hash1: String, hash2: String, threshold: Int): Boolean {
        if (threshold < 0) return false
        val h1 = parseHashOrNull(hash1) ?: return false
        val h2 = parseHashOrNull(hash2) ?: return false
        return hammingDistance(h1, h2) <= threshold
    }
}
