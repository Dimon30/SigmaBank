package ru.smartcredit.api.auth

/** Минимальный порт для временного шифрования данных заявки и вложений регистрации. */
interface RegistrationDocumentCipher {
    fun seal(plaintext: ByteArray): EncryptedRegistrationPayload
    fun open(ciphertext: ByteArray, wrappedKey: ByteArray): ByteArray
}

data class EncryptedRegistrationPayload(val ciphertext: ByteArray, val wrappedKey: ByteArray)
