package ru.smartcredit.api.crypto

/** Зашифрованные данные и ключ, необходимый для их последующего чтения. */
interface SealedPayload {
    val file: ByteArray
    val wrappedKey: ByteArray
}

interface EnvelopeEncryption {
    fun seal(file: ByteArray, metadata: ByteArray): SealedPayload
    fun openFile(file: ByteArray, wrappedKey: ByteArray): ByteArray
}
