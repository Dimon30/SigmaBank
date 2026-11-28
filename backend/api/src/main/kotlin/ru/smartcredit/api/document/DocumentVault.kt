package ru.smartcredit.api.document

import ru.smartcredit.api.config.AppProperties
import ru.smartcredit.api.crypto.EnvelopeEncryption
import ru.smartcredit.api.crypto.SealedPayload
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** Envelope encryption: a random AES-256 key per document, protected by a host-local master key. */
@Component
class DocumentVault(props: AppProperties) : EnvelopeEncryption {
    private val random = SecureRandom()
    private val masterKey = loadMasterKey(Path.of(props.documents.masterKeyFile))

    override fun seal(file: ByteArray, metadata: ByteArray): SealedDocument {
        val dataKey = ByteArray(KEY_BYTES).also(random::nextBytes)
        return SealedDocument(
            file = encrypt(dataKey, file),
            wrappedKey = encrypt(masterKey, dataKey),
            metadata = encrypt(dataKey, metadata),
        )
    }

    override fun openFile(file: ByteArray, wrappedKey: ByteArray): ByteArray = decrypt(unwrap(wrappedKey), file)

    fun openMetadata(metadata: ByteArray, wrappedKey: ByteArray): ByteArray = decrypt(unwrap(wrappedKey), metadata)

    fun encryptMetadata(metadata: ByteArray, wrappedKey: ByteArray): ByteArray = encrypt(unwrap(wrappedKey), metadata)

    private fun unwrap(wrappedKey: ByteArray): ByteArray = decrypt(masterKey, wrappedKey).also {
        require(it.size == KEY_BYTES) { "Invalid document data key" }
    }

    private fun encrypt(key: ByteArray, plaintext: ByteArray): ByteArray {
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
        return byteArrayOf(VERSION) + nonce + cipher.doFinal(plaintext)
    }

    private fun decrypt(key: ByteArray, ciphertext: ByteArray): ByteArray {
        require(ciphertext.size >= 1 + NONCE_BYTES + TAG_BYTES && ciphertext[0] == VERSION) { "Invalid encrypted document payload" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, ciphertext.copyOfRange(1, 1 + NONCE_BYTES)))
        return cipher.doFinal(ciphertext, 1 + NONCE_BYTES, ciphertext.size - 1 - NONCE_BYTES)
    }

    private fun loadMasterKey(path: Path): ByteArray {
        val parent = path.toAbsolutePath().parent
        Files.createDirectories(parent)
        runCatching { Files.setPosixFilePermissions(parent, setOf(
            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE,
        )) }
        val lockPath = path.resolveSibling(path.fileName.toString() + ".lock")
        FileChannel.open(lockPath, StandardOpenOption.CREATE, StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                if (!Files.exists(path)) {
                    val key = ByteArray(KEY_BYTES).also(random::nextBytes)
                    try {
                        Files.write(path, key, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
                    } catch (_: java.nio.file.FileAlreadyExistsException) {
                        // Another process created the key while this process was waiting for the lock.
                    }
            }
            return readKey(path)
        }
        }
    }

    private fun readKey(path: Path): ByteArray {
        val key = Files.readAllBytes(path)
        require(key.size == KEY_BYTES) { "Document master key must contain exactly $KEY_BYTES bytes: $path" }
        runCatching { Files.setPosixFilePermissions(path, setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)) }
        return key
    }

    companion object {
        private const val KEY_BYTES = 32
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val TAG_BYTES = TAG_BITS / 8
        private const val VERSION: Byte = 1
    }
}

data class SealedDocument(override val file: ByteArray, override val wrappedKey: ByteArray, val metadata: ByteArray) : SealedPayload
