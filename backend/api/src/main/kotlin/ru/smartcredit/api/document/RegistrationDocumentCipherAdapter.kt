package ru.smartcredit.api.document

import org.springframework.stereotype.Component
import ru.smartcredit.api.auth.EncryptedRegistrationPayload
import ru.smartcredit.api.auth.RegistrationDocumentCipher

/** Адаптирует общий DocumentVault к порту, которым пользуется процесс регистрации. */
@Component
class RegistrationDocumentCipherAdapter(private val vault: DocumentVault) : RegistrationDocumentCipher {
    override fun seal(plaintext: ByteArray): EncryptedRegistrationPayload =
        vault.seal(plaintext, ByteArray(0)).let { EncryptedRegistrationPayload(it.file, it.wrappedKey) }

    override fun open(ciphertext: ByteArray, wrappedKey: ByteArray): ByteArray = vault.openFile(ciphertext, wrappedKey)
}
