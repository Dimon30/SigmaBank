package ru.smartcredit.api.document

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Component
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import java.net.URI
import java.time.Duration

@Component
@ConditionalOnProperty(name=["app.documents.storage"],havingValue="s3")
class S3DocumentStorage(@Value("\${app.documents.s3.endpoint}") endpoint: String,
    @Value("\${app.documents.s3.bucket}") private val bucket: String,
    @Value("\${app.documents.s3.access-key}") accessKey: String,
    @Value("\${app.documents.s3.secret-key}") secretKey: String,
    @Value("\${app.documents.s3.region:us-east-1}") region: String) : DocumentStorage, AutoCloseable {
    private val client=S3Client.builder().endpointOverride(URI(endpoint)).region(Region.of(region)).forcePathStyle(true)
        .serviceConfiguration(software.amazon.awssdk.services.s3.S3Configuration.builder().chunkedEncodingEnabled(false).build())
        .requestChecksumCalculation(software.amazon.awssdk.core.checksums.RequestChecksumCalculation.WHEN_REQUIRED)
        .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(accessKey,secretKey)))
        .httpClientBuilder(UrlConnectionHttpClient.builder().connectionTimeout(Duration.ofSeconds(3)).socketTimeout(Duration.ofSeconds(30)))
        .overrideConfiguration { it.apiCallTimeout(Duration.ofSeconds(45)) }.build()
    override fun put(key: String, bytes: ByteArray) { client.putObject({ it.bucket(bucket).key(key) },RequestBody.fromBytes(bytes)) }
    override fun get(key: String): ByteArray = client.getObjectAsBytes { it.bucket(bucket).key(key) }.asByteArray()
    override fun delete(key: String) { client.deleteObject { it.bucket(bucket).key(key) } }
    fun exists(key: String): Boolean = try { client.headObject { it.bucket(bucket).key(key) }; true }
        catch (e: software.amazon.awssdk.services.s3.model.S3Exception) { if (e.statusCode()==404) false else throw e }
    fun ensureBucket() {
        try { client.headBucket { it.bucket(bucket) } }
        catch (e: software.amazon.awssdk.services.s3.model.S3Exception) {
            if (e.statusCode()!=404) throw e
            client.createBucket { it.bucket(bucket) }
        }
    }
    override fun close() { client.close() }
}
