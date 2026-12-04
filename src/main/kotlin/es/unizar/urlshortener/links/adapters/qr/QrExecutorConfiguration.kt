package es.unizar.urlshortener.links.adapters.qr

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor
import java.util.concurrent.ThreadPoolExecutor

@Configuration(proxyBeanMethods = false)
class QrExecutorConfiguration {
    @Bean(name = ["qrExecutor"], defaultCandidate = false)
    fun qrExecutor(): ThreadPoolTaskExecutor =
        ThreadPoolTaskExecutor().apply {
            corePoolSize = 2
            maxPoolSize = 2
            setQueueCapacity(32)
            setThreadNamePrefix("qr-")

            setRejectedExecutionHandler(
                ThreadPoolExecutor.AbortPolicy(),
            )

            setWaitForTasksToCompleteOnShutdown(true)
            setAwaitTerminationSeconds(5)
        }
}
