package es.unizar.urlshortener.preview.adapters.fetch

import es.unizar.urlshortener.preview.application.OpenGraphFetchException
import java.io.ByteArrayOutputStream
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow

/** Cancels the upstream before accepting more than the configured body limit. */
internal class LimitedBodySubscriber(
    private val target: String,
    private val maximumBytes: Int,
) : HttpResponse.BodySubscriber<ByteArray> {
    private val result = CompletableFuture<ByteArray>()
    private val buffer = ByteArrayOutputStream()
    private lateinit var subscription: Flow.Subscription

    override fun getBody(): CompletionStage<ByteArray> = result

    override fun onSubscribe(subscription: Flow.Subscription) {
        this.subscription = subscription
        subscription.request(1)
    }

    override fun onNext(items: List<ByteBuffer>) {
        for (item in items) {
            if (item.remaining() > maximumBytes - buffer.size()) {
                subscription.cancel()
                result.completeExceptionally(OpenGraphFetchException(target))
                return
            }
            val bytes = ByteArray(item.remaining())
            item.get(bytes)
            buffer.write(bytes)
        }
        subscription.request(1)
    }

    override fun onError(throwable: Throwable) {
        result.completeExceptionally(throwable)
    }

    override fun onComplete() {
        result.complete(buffer.toByteArray())
    }
}
