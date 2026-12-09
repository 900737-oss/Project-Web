package es.unizar.urlshortener

import org.springframework.context.annotation.Configuration
import org.springframework.web.ErrorResponse
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer
import java.net.URI

@Configuration(proxyBeanMethods = false)
class ProblemDetailsConfiguration : WebMvcConfigurer {
    override fun addErrorResponseInterceptors(interceptors: MutableList<ErrorResponse.Interceptor>) {
        interceptors.add(
            ErrorResponse.Interceptor { problem, _ ->
                if (problem.type == null) {
                    problem.type = URI.create("about:blank")
                }
            },
        )
    }
}
