package es.unizar.urlshortener.links.application

import es.unizar.urlshortener.links.domain.ShortUrl
import org.jmolecules.architecture.hexagonal.PrimaryPort
import org.jmolecules.architecture.hexagonal.SecondaryPort
import java.time.Instant
import java.util.Optional
import java.util.concurrent.CompletableFuture

@SecondaryPort
interface ShortUrlStore {
    fun insert(shortUrl: ShortUrl): ShortUrl

    fun findByHash(hash: String): Optional<ShortUrl>

    fun deactivate(hash: String): DeactivationOutcome

    fun findByHashForQr(hash: String): Optional<ShortUrl>
}

@SecondaryPort
interface RedirectCache {
    fun findTarget(hash: String): Optional<String>

    fun putTarget(
        hash: String,
        target: String,
    )

    fun evict(hash: String)
}

@SecondaryPort
fun interface UrlValidator {
    fun isValid(url: String): Boolean
}

@SecondaryPort
fun interface ShortCodeSource {
    fun next(): String
}

@SecondaryPort
fun interface PublishRedirectClick {
    fun publish(
        hash: String,
        occurredAt: Instant,
    )
}

data class CreatedShortUrl(
    val hash: String,
    val target: String,
)

data class Redirection(
    val target: String,
)

enum class DeactivationOutcome {
    DEACTIVATED,
    ALREADY_DEACTIVATED,
    NOT_FOUND,
}

class InvalidUrlException(
    url: String,
) : RuntimeException("[$url] is not a supported URL")

class LinkNotFoundException(
    hash: String,
) : RuntimeException("[$hash] is not known")

class LinkGoneException(
    hash: String,
    reason: String = "has been deactivated",
) : RuntimeException("[$hash] $reason")

@PrimaryPort
fun interface CreateShortUrl {
    fun create(url: String): CreatedShortUrl
}

@PrimaryPort
fun interface RedirectShortUrl {
    fun redirect(hash: String): Redirection
}

@PrimaryPort
fun interface DeactivateShortUrl {
    fun deactivate(hash: String)
}

@PrimaryPort
fun interface GenerateQrCode {
    fun generate(
        hash: String,
        publicUrl: String,
    ): CompletableFuture<ByteArray>
}

@PrimaryPort
fun interface GetQrSource {
    fun find(hash: String): ShortUrl
}

@SecondaryPort
fun interface QrRenderer {
    fun render(content: String): CompletableFuture<ByteArray>
}

class QrEncodingException(
    cause: Throwable,
) : RuntimeException("QR code encoding failed", cause)

class QrGenerationRejectedException(
    cause: Throwable,
) : RuntimeException("QR code generation was rejected", cause)
