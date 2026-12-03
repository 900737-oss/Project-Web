package es.unizar.urlshortener

import es.unizar.urlshortener.links.adapters.cache.RedisRedirectCache
import es.unizar.urlshortener.links.adapters.web.LinkController
import es.unizar.urlshortener.links.application.LinkService
import org.jmolecules.architecture.hexagonal.PrimaryAdapter
import org.jmolecules.architecture.hexagonal.SecondaryAdapter
import org.jmolecules.archunit.JMoleculesArchitectureRules.VerificationDepth.SEMI_STRICT
import org.jmolecules.archunit.JMoleculesArchitectureRules.ensureHexagonal
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.springframework.modulith.core.ApplicationModules.of
import org.springframework.modulith.core.VerificationOptions.defaults
import org.springframework.modulith.docs.Documenter
import org.jmolecules.architecture.hexagonal.Application as HexagonalApplication

class ModularityTests {
    private val modules = of(Application::class.java)

    @Test
    fun `package stereotypes are compiled and available to the verifier`() {
        assertTrue(LinkService::class.java.`package`.isAnnotationPresent(HexagonalApplication::class.java))
        assertTrue(
            LinkController::class.java.`package`.isAnnotationPresent(PrimaryAdapter::class.java),
        )
        assertTrue(
            RedisRedirectCache::class.java.`package`.isAnnotationPresent(
                SecondaryAdapter::class.java,
            ),
        )
    }

    @Test
    fun `verifies module structure and hexagonal stereotypes`() {
        val hexagonal = ensureHexagonal(SEMI_STRICT)
        modules.verify(defaults().withAdditionalVerifications(hexagonal))
    }

    @Test
    fun `writes module documentation`() {
        Documenter(modules).writeDocumentation()
    }
}
