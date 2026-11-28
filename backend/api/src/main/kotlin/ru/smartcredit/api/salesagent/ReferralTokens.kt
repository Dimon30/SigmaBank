package ru.smartcredit.api.salesagent

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** На повторе тот же владелец предъявляет исходный ключ запроса. В БД остаются только его хеш и случайный seed. */
internal object ReferralTokens {
    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val format = Regex("[A-Za-z0-9_-]{43}")

    fun newSeed(): ByteArray = ByteArray(32).also(random::nextBytes)
    fun hash(value: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
    fun valid(token: String): Boolean = format.matches(token)

    fun issue(seed: ByteArray, request: UUID): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(seed, "HmacSHA256"))
        return encoder.encodeToString(mac.doFinal(request.toString().toByteArray(Charsets.UTF_8)))
    }
}
