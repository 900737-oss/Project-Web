package es.unizar.urlshortener.links.application

import org.springframework.stereotype.Service
import java.util.concurrent.CompletableFuture

@Service
class QrCodeService(
    private val getQrSource: GetQrSource,
    private val renderer: QrRenderer,
) : GenerateQrCode {
    override fun generate(
        hash: String,
        publicUrl: String,
    ): CompletableFuture<ByteArray> {
        getQrSource.find(hash)

        return renderer.render(publicUrl)
    }
}
