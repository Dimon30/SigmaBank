package ru.smartcredit.api.auth

import org.springframework.stereotype.Component
import ru.smartcredit.api.common.BadRequestException
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import javax.imageio.ImageReader
import javax.imageio.stream.MemoryCacheImageInputStream

/** Validates and downsizes passport photos; re-encoding removes embedded EXIF metadata. */
@Component
class PassportImageProcessor {
    fun process(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) throw BadRequestException("PASSPORT_PHOTO_REQUIRED", "Загрузите одно фото разворота паспорта со страницами 2 и 3")
        if (bytes.size > MAX_UPLOAD_BYTES) throw BadRequestException("PASSPORT_PHOTO_TOO_LARGE", "Фото разворота паспорта не должно превышать 5 МБ")

        val image = try {
            readImage(bytes)
        } catch (_: Exception) {
            throw BadRequestException("PASSPORT_PHOTO_INVALID", "Загрузите чёткое фото разворота паспорта со страницами 2 и 3 в формате JPG или PNG")
        }
        val width = image.width
        val height = image.height
        if (width < MIN_EDGE || height < MIN_EDGE) throw BadRequestException("PASSPORT_PHOTO_TOO_SMALL", "Фото разворота паспорта слишком маленькое")
        if (width.toLong() * height > MAX_PIXELS) throw BadRequestException("PASSPORT_PHOTO_DIMENSIONS", "Размер изображения превышает допустимый")

        val scale = minOf(1.0, MAX_EDGE.toDouble() / maxOf(width, height))
        val scaledWidth = (width * scale).toInt().coerceAtLeast(1)
        val scaledHeight = (height * scale).toInt().coerceAtLeast(1)
        val normalized = BufferedImage(scaledWidth, scaledHeight, BufferedImage.TYPE_INT_RGB)
        normalized.createGraphics().run {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            color = java.awt.Color.WHITE
            fillRect(0, 0, scaledWidth, scaledHeight)
            drawImage(image, 0, 0, scaledWidth, scaledHeight, null)
            dispose()
        }
        image.flush()

        val normalizedBytes = listOf(0.84f, 0.74f, 0.64f).asSequence()
            .map { quality -> jpeg(normalized, quality) }
            .firstOrNull { it.size <= MAX_STORED_BYTES }
            ?: throw BadRequestException("PASSPORT_PHOTO_TOO_LARGE", "Не удалось сжать фото до допустимого размера")
        normalized.flush()
        return normalizedBytes
    }

    private fun readImage(bytes: ByteArray): BufferedImage {
        val stream = MemoryCacheImageInputStream(ByteArrayInputStream(bytes))
        val readers = ImageIO.getImageReaders(stream)
        if (!readers.hasNext()) throw IllegalArgumentException("Unsupported image")
        val reader: ImageReader = readers.next()
        try {
            if (reader.formatName.uppercase() !in setOf("JPEG", "JPG", "PNG")) throw IllegalArgumentException("Unsupported format")
            reader.input = stream
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            if (width <= 0 || height <= 0 || width.toLong() * height > MAX_PIXELS) throw IllegalArgumentException("Invalid dimensions")
            return reader.read(0) ?: throw IllegalArgumentException("Image decode failed")
        } finally {
            reader.dispose()
            stream.close()
        }
    }

    private fun jpeg(image: BufferedImage, quality: Float): ByteArray {
        val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull()
            ?: throw IllegalStateException("JPEG writer unavailable")
        ByteArrayOutputStream().use { output ->
            ImageIO.createImageOutputStream(output).use { imageOutput ->
                writer.output = imageOutput
                val parameters = writer.defaultWriteParam
                parameters.compressionMode = javax.imageio.ImageWriteParam.MODE_EXPLICIT
                parameters.compressionQuality = quality
                writer.write(null, javax.imageio.IIOImage(image, null, null), parameters)
                imageOutput.flush()
            }
            writer.dispose()
            return output.toByteArray()
        }
    }

    companion object {
        const val MAX_UPLOAD_BYTES = 5 * 1024 * 1024
        private const val MAX_STORED_BYTES = 2 * 1024 * 1024
        private const val MAX_EDGE = 2000
        private const val MAX_PIXELS = 35_000_000L
        private const val MIN_EDGE = 240
    }
}
