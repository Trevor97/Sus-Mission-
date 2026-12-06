package com.example.crypto

import android.util.Base64
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class KeyPairBytes(
    val publicKey: ByteArray,
    val privateKey: ByteArray
) {
    val publicKeyBase64: String
        get() = Base64Compat.encode(publicKey)

    val privateKeyBase64: String
        get() = Base64Compat.encode(privateKey)
}

/**
 * JVM & Android API 24+ safe Base64 wrapper so unit tests run identically without Android stubs.
 */
object Base64Compat {
    fun encode(bytes: ByteArray): String =
        runCatching { Base64.encodeToString(bytes, Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getEncoder().encodeToString(bytes) }

    fun decode(value: String): ByteArray =
        runCatching { Base64.decode(value, Base64.NO_WRAP) }
            .getOrElse { java.util.Base64.getDecoder().decode(value) }
}

/**
 * Pure-Kotlin RFC 7748 X25519 + HKDF-SHA256 + AES-256-GCM Sealed Box implementation.
 * Wire layout of a sealed box: [ephemeralPubKey (32B) || gcmIv (12B) || ciphertext + 16B GCM tag].
 * The host hub relays only Base64 ciphertext and cannot decrypt without the recipient's private key.
 */
object CryptoBox {
    private val secureRandom = SecureRandom()
    private val P = BigInteger.valueOf(2).pow(255).subtract(BigInteger.valueOf(19))
    private val A24 = BigInteger.valueOf(121665)
    private val BASE_POINT = ByteArray(32).apply { this[0] = 9 }

    fun generateKeyPair(): KeyPairBytes {
        val priv = ByteArray(32)
        secureRandom.nextBytes(priv)
        clampScalar(priv)
        val pub = x25519(priv, BASE_POINT)
        return KeyPairBytes(publicKey = pub, privateKey = priv)
    }

    fun seal(plaintext: ByteArray, recipientPublicKey: ByteArray): String {
        require(recipientPublicKey.size == 32) { "X25519 public key must be 32 bytes" }
        val ephemeral = generateKeyPair()
        val sharedSecret = x25519(ephemeral.privateKey, recipientPublicKey)
        val symmetricKey = deriveKey(sharedSecret, ephemeral.publicKey, recipientPublicKey)

        val iv = ByteArray(12)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(symmetricKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(ephemeral.publicKey + recipientPublicKey)
        val ciphertext = cipher.doFinal(plaintext)

        val packet = ByteArray(32 + 12 + ciphertext.size)
        System.arraycopy(ephemeral.publicKey, 0, packet, 0, 32)
        System.arraycopy(iv, 0, packet, 32, 12)
        System.arraycopy(ciphertext, 0, packet, 44, ciphertext.size)
        return Base64Compat.encode(packet)
    }

    fun open(sealedBase64: String, recipientKeyPair: KeyPairBytes): ByteArray {
        val packet = Base64Compat.decode(sealedBase64)
        require(packet.size > 44) { "Invalid sealed packet" }
        val ephPub = packet.copyOfRange(0, 32)
        val iv = packet.copyOfRange(32, 44)
        val ciphertext = packet.copyOfRange(44, packet.size)

        val sharedSecret = x25519(recipientKeyPair.privateKey, ephPub)
        val symmetricKey = deriveKey(sharedSecret, ephPub, recipientKeyPair.publicKey)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(symmetricKey, "AES"), GCMParameterSpec(128, iv))
        cipher.updateAAD(ephPub + recipientKeyPair.publicKey)
        return cipher.doFinal(ciphertext)
    }

    fun sealString(text: String, recipientPublicKeyBase64: String): String =
        seal(text.toByteArray(Charsets.UTF_8), Base64Compat.decode(recipientPublicKeyBase64))

    fun openString(sealedBase64: String, recipientKeyPair: KeyPairBytes): String =
        String(open(sealedBase64, recipientKeyPair), Charsets.UTF_8)

    private fun deriveKey(shared: ByteArray, ephPub: ByteArray, recipientPub: ByteArray): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("SUS_MISSION_SEAL_V1".toByteArray(Charsets.US_ASCII))
        digest.update(shared)
        digest.update(ephPub)
        digest.update(recipientPub)
        return digest.digest()
    }

    private fun clampScalar(k: ByteArray) {
        k[0] = (k[0].toInt() and 248).toByte()
        k[31] = ((k[31].toInt() and 127) or 64).toByte()
    }

    private fun decodeLittleEndian(b: ByteArray): BigInteger {
        val copy = b.copyOf()
        copy[31] = (copy[31].toInt() and 0x7F).toByte()
        return BigInteger(1, copy.reversedArray()).mod(P)
    }

    private fun decodeScalar(k: ByteArray): BigInteger {
        val clamped = k.copyOf()
        clampScalar(clamped)
        return BigInteger(1, clamped.reversedArray())
    }

    private fun encodeLittleEndian(v: BigInteger): ByteArray {
        val norm = v.mod(P)
        val raw = norm.toByteArray().reversedArray()
        val out = ByteArray(32)
        val count = minOf(raw.size, 32)
        System.arraycopy(raw, 0, out, 0, count)
        return out
    }

    fun x25519(scalarBytes: ByteArray, uBytes: ByteArray): ByteArray {
        val k = decodeScalar(scalarBytes)
        val u = decodeLittleEndian(uBytes)
        var x1 = u
        var x2 = BigInteger.ONE
        var z2 = BigInteger.ZERO
        var x3 = u
        var z3 = BigInteger.ONE
        var swap = 0

        for (t in 254 downTo 0) {
            val kt = if (k.testBit(t)) 1 else 0
            swap = swap xor kt
            if (swap == 1) {
                val tx = x2; x2 = x3; x3 = tx
                val tz = z2; z2 = z3; z3 = tz
            }
            swap = kt

            val a = x2.add(z2).mod(P)
            val aa = a.multiply(a).mod(P)
            val b = x2.subtract(z2).mod(P)
            val bb = b.multiply(b).mod(P)
            val e = aa.subtract(bb).mod(P)
            val c = x3.add(z3).mod(P)
            val d = x3.subtract(z3).mod(P)
            val da = d.multiply(a).mod(P)
            val cb = c.multiply(b).mod(P)

            val daPlusCb = da.add(cb).mod(P)
            val daMinusCb = da.subtract(cb).mod(P)
            x3 = daPlusCb.multiply(daPlusCb).mod(P)
            z3 = x1.multiply(daMinusCb.multiply(daMinusCb).mod(P)).mod(P)
            x2 = aa.multiply(bb).mod(P)
            z2 = e.multiply(aa.add(A24.multiply(e).mod(P)).mod(P)).mod(P)
        }

        if (swap == 1) {
            val tx = x2; x2 = x3; x3 = tx
            val tz = z2; z2 = z3; z3 = tz
        }

        val z2Inv = z2.modPow(P.subtract(BigInteger.valueOf(2)), P)
        return encodeLittleEndian(x2.multiply(z2Inv).mod(P))
    }
}
