
package es.unizar.urlshortener.links

import es.unizar.urlshortener.links.application.GetQrSource
import es.unizar.urlshortener.links.application.LinkGoneException
import es.unizar.urlshortener.links.application.LinkNotFoundException
import es.unizar.urlshortener.links.application.QrCodeService
import es.unizar.urlshortener.links.application.QrRenderer
import es.unizar.urlshortener.links.domain.ShortUrl
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.verifyNoInteractions
import org.mockito.Mockito.`when`
import java.util.concurrent.CompletableFuture

class QrCodeServiceTests {
    private val source = mock(GetQrSource::class.java)
    private val renderer = mock(QrRenderer::class.java)
    private val service = QrCodeService(source, renderer)

    @Test
    fun `valid hash is sent to renderer`() {
        val hash = "valid123"
        val publicUrl = "http://localhost:8080/$hash"
        val shortUrl =
            ShortUrl(
                hash = hash,
                target = "https://example.com",
            )
        val expectedBytes = byteArrayOf(1, 2, 3)
        val expectedResult = CompletableFuture.completedFuture(expectedBytes)

        `when`(source.find(hash)).thenReturn(shortUrl)
        `when`(renderer.render(publicUrl)).thenReturn(expectedResult)

        val result = service.generate(hash, publicUrl)

        assertSame(expectedResult, result)
        assertArrayEquals(expectedBytes, result.join())

        verify(source).find(hash)
        verify(renderer).render(publicUrl)
    }

    @Test
    fun `unknown hash does not reach renderer`() {
        val hash = "unknown123"
        val publicUrl = "http://localhost:8080/$hash"

        `when`(source.find(hash)).thenThrow(LinkNotFoundException(hash))

        assertThrows(LinkNotFoundException::class.java) {
            service.generate(hash, publicUrl)
        }

        verify(source).find(hash)
        verifyNoInteractions(renderer)
    }

    @Test
    fun `deactivated link does not reach renderer`() {
        val hash = "inactive123"
        val publicUrl = "http://localhost:8080/$hash"

        `when`(source.find(hash)).thenThrow(
            LinkGoneException(hash, "link is deactivated"),
        )

        assertThrows(LinkGoneException::class.java) {
            service.generate(hash, publicUrl)
        }

        verify(source).find(hash)
        verifyNoInteractions(renderer)
    }

    @Test
    fun `expired link does not reach renderer`() {
        val hash = "expired123"
        val publicUrl = "http://localhost:8080/$hash"

        `when`(source.find(hash)).thenThrow(
            LinkGoneException(hash, "link has expired"),
        )

        assertThrows(LinkGoneException::class.java) {
            service.generate(hash, publicUrl)
        }

        verify(source).find(hash)
        verifyNoInteractions(renderer)
    }
}
