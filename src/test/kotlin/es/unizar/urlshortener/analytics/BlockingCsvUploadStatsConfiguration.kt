package es.unizar.urlshortener.analytics

import es.unizar.urlshortener.analytics.application.RecordCsvUploadStats
import es.unizar.urlshortener.links.CsvUploadCompletedEvent
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class BlockingCsvUploadStatsRecorder : RecordCsvUploadStats {
    val started = CountDownLatch(1)
    val release = CountDownLatch(1)

    override fun record(event: CsvUploadCompletedEvent) {
        started.countDown()

        check(release.await(15, TimeUnit.SECONDS)) {
            "The test did not release the analytics consumer."
        }
    }
}

@TestConfiguration(proxyBeanMethods = false)
class BlockingCsvUploadStatsConfiguration {
    @Bean
    @Primary
    fun blockingCsvUploadStatsRecorder() = BlockingCsvUploadStatsRecorder()
}
