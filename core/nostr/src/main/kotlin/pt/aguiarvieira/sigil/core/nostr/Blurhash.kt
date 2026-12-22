@file:Suppress("MagicNumber") // The blurhash format: its constants are the specification.

package pt.aguiarvieira.sigil.core.nostr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.withSign

/**
 * Decodes a [blurhash](https://github.com/woltapp/blurhash) into ARGB pixels: the soft preview a
 * note's `imeta` gives for an image that hasn't loaded yet. Null for a malformed hash.
 */
object Blurhash {
    private const val CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz#\$%*+,-.:;=?@[]^_{|}~"

    fun decode(
        hash: String,
        width: Int,
        height: Int,
        punch: Float = 1f,
    ): IntArray? {
        if (hash.length < MIN_LENGTH || width <= 0 || height <= 0) return null
        val size = decode83(hash, 0, 1) ?: return null
        val nx = size % 9 + 1
        val ny = size / 9 + 1
        if (hash.length != 4 + 2 * nx * ny) return null
        val quantMax = decode83(hash, 1, 2) ?: return null
        val maxAc = (quantMax + 1) / 166f * punch
        val colors = arrayOfNulls<FloatArray>(nx * ny)
        colors[0] = decodeDc(decode83(hash, 2, 6) ?: return null)
        for (i in 1 until nx * ny) {
            colors[i] = decodeAc(decode83(hash, 4 + i * 2, 6 + i * 2) ?: return null, maxAc)
        }
        val cosX = Array(nx) { i -> FloatArray(width) { x -> cos(PI * x * i / width).toFloat() } }
        val cosY = Array(ny) { j -> FloatArray(height) { y -> cos(PI * y * j / height).toFloat() } }
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0f
                var g = 0f
                var b = 0f
                for (j in 0 until ny) {
                    for (i in 0 until nx) {
                        val basis = cosX[i][x] * cosY[j][y]
                        val color = colors[i + j * nx]!!
                        r += color[0] * basis
                        g += color[1] * basis
                        b += color[2] * basis
                    }
                }
                pixels[x + width * y] = OPAQUE or (toSrgb(r) shl 16) or (toSrgb(g) shl 8) or toSrgb(b)
            }
        }
        return pixels
    }

    private fun decode83(
        text: String,
        from: Int,
        to: Int,
    ): Int? {
        var value = 0
        for (index in from until to) {
            val digit = CHARS.indexOf(text[index])
            if (digit < 0) return null
            value = value * 83 + digit
        }
        return value
    }

    private fun decodeDc(value: Int) =
        floatArrayOf(toLinear(value shr 16), toLinear((value shr 8) and 255), toLinear(value and 255))

    private fun decodeAc(
        value: Int,
        maxAc: Float,
    ): FloatArray {
        val r = value / (19 * 19)
        val g = (value / 19) % 19
        val b = value % 19
        return floatArrayOf(
            signedPow2((r - 9) / 9f) * maxAc,
            signedPow2((g - 9) / 9f) * maxAc,
            signedPow2((b - 9) / 9f) * maxAc
        )
    }

    private fun signedPow2(value: Float) = (value * value).withSign(value)

    private fun toLinear(channel: Int): Float {
        val v = channel / 255f
        return if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
    }

    private fun toSrgb(linear: Float): Int {
        val v = linear.coerceIn(0f, 1f)
        val srgb = if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1 / 2.4f) - 0.055f
        return (srgb * 255 + 0.5f).toInt().coerceIn(0, 255)
    }

    private const val MIN_LENGTH = 6
    private const val OPAQUE = -0x1000000
}
