package com.wxmusic.app.core

import java.util.Base64
import kotlin.math.abs
import kotlin.math.tan

/**
 * QMC 加密音频（酷我「臻品母带 / 全景声」下发的 .mflac，以及 QQ 音乐的 .mflac/.mgg）解密：
 * - ekey（酷我由 mobi.s 返回）→ 自定义 DES 解密 → 取尾部 704/364 字节 base64 文本作为 rawKey
 * - rawKey → base64 →（EncV2 前缀则双层 TC-TEA）→ TC-TEA 解出最终 key
 * - key ≤ 300 字节：MapCipher（按偏移平方映射）；> 300 字节：Rc4Cipher（首 128 字节查表 + 5120 字节分段 RC4）
 * 解密是 1:1 异或流，支持按任意文件偏移随机访问（流式播放 / seek / 边下边解）。
 * 纯 Kotlin，可在 JVM 单测中直接用真实样本校验。
 */
interface QmcCipher {
    /** 原地解密 data[0, len)，该数据位于整个加密文件的 fileOffset 偏移处 */
    fun decrypt(data: ByteArray, offset: Int, len: Int, fileOffset: Int)
}

object QmcCrypto {
    private const val MAGIC_DES_KEY = "ylzsxkwm"
    private const val V2_PREFIX = "QQMusic EncV2,Key:"
    private val V2_KEY1 = byteArrayOf(0x33, 0x38, 0x36, 0x5A, 0x4A, 0x59, 0x21, 0x40, 0x23, 0x2A, 0x24, 0x25, 0x5E, 0x26, 0x29, 0x28)
    private val V2_KEY2 = byteArrayOf(0x2A, 0x2A, 0x23, 0x21, 0x28, 0x23, 0x24, 0x25, 0x26, 0x5E, 0x61, 0x31, 0x63, 0x5A, 0x2C, 0x54)

    // ------------------------------------------------------------ DES tables（位编号 LSB-first）
    private val IPERM = intArrayOf(57,49,41,33,25,17,9,1, 59,51,43,35,27,19,11,3, 61,53,45,37,29,21,13,5, 63,55,47,39,31,23,15,7,
        56,48,40,32,24,16,8,0, 58,50,42,34,26,18,10,2, 60,52,44,36,28,20,12,4, 62,54,46,38,30,22,14,6)
    private val FPERM = intArrayOf(39,7,47,15,55,23,63,31, 38,6,46,14,54,22,62,30, 37,5,45,13,53,21,61,29, 36,4,44,12,52,20,60,28,
        35,3,43,11,51,19,59,27, 34,2,42,10,50,18,58,26, 33,1,41,9,49,17,57,25, 32,0,40,8,48,16,56,24)
    private val EXP = intArrayOf(31,0,1,2,3,4,-1,-1, 3,4,5,6,7,8,-1,-1, 7,8,9,10,11,12,-1,-1, 11,12,13,14,15,16,-1,-1,
        15,16,17,18,19,20,-1,-1, 19,20,21,22,23,24,-1,-1, 23,24,25,26,27,28,-1,-1, 27,28,29,30,31,30,-1,-1)
    private val ROUNDP = intArrayOf(15,6,19,20,28,11,27,16, 0,14,22,25,4,17,30,9, 1,7,23,13,31,26,2,8, 18,12,29,5,21,10,3,24)
    private val KPC1 = intArrayOf(56,48,40,32,24,16,8,0, 57,49,41,33,25,17,9,1, 58,50,42,34,26,18,10,2, 59,51,43,35,62,54,46,38,
        30,22,14,6,61,53,45,37, 29,21,13,5,60,52,44,36, 28,20,12,4,27,19,11,3)
    private val KPC2 = intArrayOf(13,16,10,23,0,4,-1,-1, 2,27,14,5,20,9,-1,-1, 22,18,11,3,25,7,-1,-1, 15,6,26,19,12,1,-1,-1,
        40,51,30,36,46,54,-1,-1, 29,39,50,44,32,47,-1,-1, 43,48,38,55,33,52,-1,-1, 45,41,49,35,28,31,-1,-1)
    private val ROT = intArrayOf(1,1,2,2,2,2,2,2,1,2,2,2,2,2,2,1)
    private val ROTMASK = longArrayOf(0, 0x100001, 0x300003)
    private val SBOX = arrayOf(
        intArrayOf(14,4,3,15,2,13,5,3,13,14,6,9,11,2,0,5,4,1,10,12,15,6,9,10,1,8,12,7,8,11,7,0,0,15,10,5,14,4,9,10,7,8,12,3,13,1,3,6,15,12,6,11,2,9,5,0,4,2,11,14,1,7,8,13),
        intArrayOf(15,0,9,5,6,10,12,9,8,7,2,12,3,13,5,2,1,14,7,8,11,4,0,3,14,11,13,6,4,1,10,15,3,13,12,11,15,3,6,0,4,10,1,7,8,4,11,14,13,8,0,6,2,15,9,5,7,1,10,12,14,2,5,9),
        intArrayOf(10,13,1,11,6,8,11,5,9,4,12,2,15,3,2,14,0,6,13,1,3,15,4,10,14,9,7,12,5,0,8,7,13,1,2,4,3,6,12,11,0,13,5,14,6,8,15,2,7,10,8,15,4,9,11,5,9,0,14,3,10,7,1,12),
        intArrayOf(7,10,1,15,0,12,11,5,14,9,8,3,9,7,4,8,13,6,2,1,6,11,12,2,3,0,5,14,10,13,15,4,13,3,4,9,6,10,1,12,11,0,2,5,0,13,14,2,8,15,7,4,15,1,10,7,5,6,12,11,3,8,9,14),
        intArrayOf(2,4,8,15,7,10,13,6,4,1,3,12,11,7,14,0,12,2,5,9,10,13,0,3,1,11,15,5,6,8,9,14,14,11,5,6,4,1,3,10,2,12,15,0,13,2,8,5,11,8,0,15,7,14,9,4,12,7,10,9,1,13,6,3),
        intArrayOf(12,9,0,7,9,2,14,1,10,15,3,4,6,12,5,11,1,14,13,0,2,8,7,13,15,5,4,10,8,3,11,6,10,4,6,11,7,9,0,6,4,2,13,1,9,15,3,8,15,3,1,14,12,5,11,0,2,12,14,7,5,10,8,13),
        intArrayOf(4,1,3,10,15,12,5,0,2,11,9,6,8,7,6,9,11,4,12,15,0,3,10,5,14,13,7,8,13,14,1,2,13,6,14,9,4,1,2,14,11,13,5,0,1,10,8,3,0,11,3,5,9,4,15,2,7,8,12,15,10,7,6,12),
        intArrayOf(13,7,10,0,6,9,5,15,8,4,3,10,11,14,12,5,2,11,9,6,15,12,0,3,4,1,14,13,1,2,7,8,1,2,12,15,10,4,0,3,13,14,6,9,7,8,9,6,15,1,5,12,3,10,14,5,8,7,11,0,4,13,2,11)
    )

    private fun shuffle(tbl: IntArray, bits: Int, value: Long): Long {
        var r = 0L
        for (p in 0 until bits) {
            val s = tbl[p]
            if (s >= 0) r = r or (((value ushr s) and 1L) shl p)
        }
        return r
    }

    private fun execBlock(blk: Long, rkeys: LongArray): Long {
        val v = shuffle(IPERM, 64, blk)
        var lo = v and 0xFFFFFFFFL
        var hi = (v ushr 32) and 0xFFFFFFFFL
        for (rk in rkeys) {
            val e = shuffle(EXP, 64, hi) xor rk
            var s = 0
            for (b in 0 until 8) {
                val six = ((e ushr (b * 8)) and 0x3FL).toInt()
                s = s or (SBOX[b][six] shl (b * 4))
            }
            val p = shuffle(ROUNDP, 32, s.toLong())
            val t = lo
            lo = hi
            hi = t xor p
        }
        val pre = (lo shl 32) or hi
        return shuffle(FPERM, 64, pre)
    }

    private fun buildRoundKeys(keyVal: Long, forDecrypt: Boolean): LongArray {
        var cv = shuffle(KPC1, 56, keyVal)
        val keys = LongArray(16)
        for (r in 0 until 16) {
            val amt = ROT[r]
            val m = ROTMASK[amt]
            cv = ((cv and m) shl (28 - amt)) or ((cv and m.inv()) ushr amt)
            keys[r] = shuffle(KPC2, 64, cv and 0xFFFFFFFFFFFFFFFL)
        }
        if (forDecrypt) keys.reverse()
        return keys
    }

    private fun readU64LE(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return v
    }

    private fun writeU64LE(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) b[off + i] = ((v ushr (8 * i)) and 0xFF).toByte()
    }

    /** DES 解密（ECB，8 字节分组，密钥 "ylzsxkwm"） */
    fun desDecrypt(cipher: ByteArray, key: ByteArray): ByteArray {
        require(cipher.size % 8 == 0) { "密文长度必须是 8 的倍数" }
        val rk = buildRoundKeys(readU64LE(key, 0), true)
        val out = ByteArray(cipher.size)
        var i = 0
        while (i < cipher.size) {
            writeU64LE(out, i, execBlock(readU64LE(cipher, i), rk))
            i += 8
        }
        return out
    }

    // ------------------------------------------------------------ TC-TEA
    private const val DELTA = 0x9E3779B9L
    private const val M32 = 0xFFFFFFFFL

    private fun teaDecryptBlock(block: ByteArray, bo: Int, key: ByteArray): ByteArray {
        var v0 = ((block[bo].toLong() and 0xFF) shl 24) or ((block[bo + 1].toLong() and 0xFF) shl 16) or ((block[bo + 2].toLong() and 0xFF) shl 8) or (block[bo + 3].toLong() and 0xFF)
        var v1 = ((block[bo + 4].toLong() and 0xFF) shl 24) or ((block[bo + 5].toLong() and 0xFF) shl 16) or ((block[bo + 6].toLong() and 0xFF) shl 8) or (block[bo + 7].toLong() and 0xFF)
        fun k(i: Int): Long = ((key[i].toLong() and 0xFF) shl 24) or ((key[i + 1].toLong() and 0xFF) shl 16) or ((key[i + 2].toLong() and 0xFF) shl 8) or (key[i + 3].toLong() and 0xFF)
        val k0 = k(0); val k1 = k(4); val k2 = k(8); val k3 = k(12)
        var sum = (DELTA * 16) and M32
        for (i in 0 until 16) {
            val t1 = ((v0 shl 4) + k2) and M32
            val t2 = (v0 + sum) and M32
            val t3 = ((v0 ushr 5) + k3) and M32
            v1 = (v1 - (t1 xor t2 xor t3)) and M32
            val u1 = ((v1 shl 4) + k0) and M32
            val u2 = (v1 + sum) and M32
            val u3 = ((v1 ushr 5) + k1) and M32
            v0 = (v0 - (u1 xor u2 xor u3)) and M32
            sum = (sum - DELTA) and M32
        }
        return byteArrayOf((v0 ushr 24).toByte(), (v0 ushr 16).toByte(), (v0 ushr 8).toByte(), v0.toByte(),
            (v1 ushr 24).toByte(), (v1 ushr 16).toByte(), (v1 ushr 8).toByte(), v1.toByte())
    }

    private fun xor8(a: ByteArray, b: ByteArray, bo: Int = 0): ByteArray {
        val o = ByteArray(8)
        for (i in 0 until 8) o[i] = (a[i].toInt() xor b[bo + i].toInt()).toByte()
        return o
    }

    /** 腾讯 TEA（CBC 变体）解密 */
    fun teaDecrypt(input: ByteArray, key: ByteArray): ByteArray {
        val saltLen = 2; val zeroLen = 7
        val n = input.size
        require(n % 8 == 0 && n >= 16) { "TC-TEA 输入长度非法: $n" }
        var dec = teaDecryptBlock(input, 0, key)
        val pad = dec[0].toInt() and 0x7
        val outLen = n - 1 - pad - saltLen - zeroLen
        require(outLen >= 0) { "TC-TEA 填充非法" }
        val output = ByteArray(outLen)
        var ivPrev = ByteArray(8)
        var ivCur = input.copyOfRange(0, 8)
        var pos = 8
        var dest = 1 + pad
        fun nextBlock() {
            ivPrev = ivCur
            ivCur = input.copyOfRange(pos, pos + 8)
            dec = teaDecryptBlock(xor8(dec, ivCur), 0, key)
            pos += 8
            dest = 0
        }
        var i = 1
        while (i <= saltLen) { if (dest < 8) { dest++; i++ } else nextBlock() }
        var op = 0
        while (op < outLen) {
            if (dest < 8) { output[op] = (dec[dest].toInt() xor ivPrev[dest].toInt()).toByte(); dest++; op++ } else nextBlock()
        }
        i = 1
        while (i <= zeroLen) {
            if (dest < 8) {
                if (dec[dest] != ivPrev[dest]) throw IllegalArgumentException("TC-TEA 尾部校验失败")
                dest++; i++
            } else nextBlock()
        }
        return output
    }

    // ------------------------------------------------------------ 密钥派生
    private fun b64(s: String): ByteArray = Base64.getDecoder().decode(s)
    private fun b64(b: ByteArray): String = String(b, Charsets.ISO_8859_1)

    /** ekey（base64）→ rawKey（base64 文本） */
    fun extractRawKey(ekey: String): String {
        val dec = desDecrypt(b64(ekey.trim()), MAGIC_DES_KEY.toByteArray(Charsets.US_ASCII))
        var end = dec.size
        while (end > 0 && dec[end - 1].toInt() == 0) end--
        val trimmed = dec.copyOfRange(0, end)
        for (len in intArrayOf(704, 364)) {
            if (trimmed.size < len) continue
            val cand = String(trimmed, trimmed.size - len, len, Charsets.ISO_8859_1)
            try {
                Base64.getDecoder().decode(cand)
                return cand
            } catch (_: Exception) {
            }
        }
        throw IllegalArgumentException("无法从 ekey 提取 QMC raw key")
    }

    private fun simpleMakeKey(salt: Int, length: Int): ByteArray = ByteArray(length) { i -> (abs(tan((salt + i * 0.1).toDouble())) * 100.0).toInt().toByte() }

    private fun deriveKeyV1(raw: ByteArray): ByteArray {
        require(raw.size >= 16)
        val simple = simpleMakeKey(106, 8)
        val teaKey = ByteArray(16)
        for (i in 0 until 8) { teaKey[i * 2] = simple[i]; teaKey[i * 2 + 1] = raw[i] }
        val dec = teaDecrypt(raw.copyOfRange(8, raw.size), teaKey)
        return raw.copyOfRange(0, 8) + dec
    }

    private fun deriveKeyV2(raw: ByteArray): ByteArray {
        var buf = teaDecrypt(raw, V2_KEY1)
        buf = teaDecrypt(buf, V2_KEY2)
        return b64(b64(buf))
    }

    fun deriveQmcKey(rawKey: String): ByteArray {
        var decoded = b64(rawKey)
        val prefix = V2_PREFIX.toByteArray(Charsets.US_ASCII)
        if (decoded.size >= prefix.size && prefix.indices.all { decoded[it] == prefix[it] }) {
            decoded = deriveKeyV2(decoded.copyOfRange(prefix.size, decoded.size))
        }
        return deriveKeyV1(decoded)
    }

    /** 由 ekey 构造解密器 */
    fun cipherFromEkey(ekey: String): QmcCipher {
        val key = deriveQmcKey(extractRawKey(ekey))
        require(key.isNotEmpty()) { "QMC key 为空" }
        return if (key.size > 300) Rc4Cipher(key) else MapCipher(key)
    }

    /** 解密整个字节数组（整文件，仅测试/校验用） */
    fun decryptAll(data: ByteArray, ekey: String): ByteArray {
        val c = cipherFromEkey(ekey)
        val out = data.copyOf()
        c.decrypt(out, 0, out.size, 0)
        return out
    }

    /** 根据文件头判断是否为需要 QMC 解密的加密音频（明文 FLAC 以 fLaC 开头，MP3 以 ID3 / 帧同步开头，OGG 以 OggS 开头，M4A 含 ftyp） */
    fun looksEncrypted(head: ByteArray): Boolean {
        if (head.size < 4) return false
        val magic = String(head, 0, 4, Charsets.ISO_8859_1)
        if (magic == "fLaC" || magic == "OggS") return false
        if (head[0].toInt() == 0x49 && head[1].toInt() == 0x44 && head[2].toInt() == 0x33) return false // ID3
        if ((head[0].toInt() and 0xFF) == 0xFF && (head[1].toInt() and 0xE0) == 0xE0) return false          // MPEG 帧同步
        if (head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") return false
        return true
    }
}

/** QMC v1/v2-Map：key ≤ 300 字节，按偏移平方映射取掩码字节 */
class MapCipher(private val key: ByteArray) : QmcCipher {
    init { require(key.isNotEmpty()) { "Map cipher key 不能为空" } }

    private fun mask(offset: Int): Int {
        val norm = if (offset > 0x7FFF) offset % 0x7FFF else offset
        val idx = ((norm.toLong() * norm + 71214L) % key.size).toInt()
        val v = key[idx].toInt() and 0xFF
        val r = (idx + 4) and 7
        // 与参考实现一致：不循环移位，只是左移 r 位再右移 r 位，最后截 8 位
        return if (r == 0) v else ((v shl r) or (v ushr r)) and 0xFF
    }

    override fun decrypt(data: ByteArray, offset: Int, len: Int, fileOffset: Int) {
        for (i in 0 until len) data[offset + i] = (data[offset + i].toInt() xor mask(fileOffset + i)).toByte()
    }
}

/** QMC v2-RC4：key > 300 字节，首 128 字节查表、其后 5120 字节分段 RC4 */
class Rc4Cipher(private val key: ByteArray) : QmcCipher {
    private val size = key.size
    private val box: IntArray
    private val hash: Long
    private val firstKeystream: ByteArray

    init {
        require(size > 0) { "RC4 cipher key 不能为空" }
        box = IntArray(size) { it and 0xFF }
        var j = 0
        for (i in 0 until size) {
            j = (j + box[i] + (key[i].toInt() and 0xFF)) % size
            val t = box[i]; box[i] = box[j]; box[j] = t
        }
        hash = hashBase(key)
        val ks = ByteArray(128)
        for (i in 0 until 128) ks[i] = key[segmentSkip(i)]
        firstKeystream = ks
    }

    private fun hashBase(k: ByteArray): Long {
        var h = 1L
        for (b in k) {
            val v = (b.toInt() and 0xFF).toLong()
            if (v == 0L) continue
            val nx = (h * v) and 0xFFFFFFFFL
            if (nx == 0L || nx <= h) break
            h = nx
        }
        return h
    }

    private fun segmentSkip(seg: Int): Int {
        val seed = key[seg % size].toInt() and 0xFF
        if (seed == 0) return 0
        // 与参考实现一致：双精度 (hash / ((seg+1)*seed)) * 100 后截断取整，再对 key 长度取模
        val skip = ((hash.toDouble() / ((seg + 1).toDouble() * seed.toDouble())) * 100.0).toLong()
        return (skip % size).toInt()
    }

    override fun decrypt(data: ByteArray, offset: Int, len: Int, fileOffset: Int) {
        if (len <= 0) return
        var to = len; var done = 0; var pos = fileOffset
        if (pos < FIRST_SEGMENT) {
            val bs = minOf(to, FIRST_SEGMENT - pos)
            for (i in 0 until bs) data[offset + done + i] = (data[offset + done + i].toInt() xor firstKeystream[pos + i].toInt()).toByte()
            pos += bs; to -= bs; done += bs
        }
        while (to > 0) {
            val bs = minOf(to, SEGMENT_SIZE - (pos % SEGMENT_SIZE))
            val b = box.copyOf()
            var j = 0; var k = 0
            val seg = pos / SEGMENT_SIZE
            val skip = (pos % SEGMENT_SIZE) + segmentSkip(seg)
            val total = skip + bs
            var outIdx = 0
            for (idx in 0 until total) {
                j = (j + 1) % size
                k = (b[j] + k) % size
                val t = b[j]; b[j] = b[k]; b[k] = t
                if (idx >= skip) {
                    val ks = b[(b[j] + b[k]) % size] and 0xFF
                    data[offset + done + outIdx] = (data[offset + done + outIdx].toInt() xor ks).toByte()
                    outIdx++
                }
            }
            pos += bs; to -= bs; done += bs
        }
    }

    companion object {
        const val FIRST_SEGMENT = 128
        const val SEGMENT_SIZE = 5120
    }
}
