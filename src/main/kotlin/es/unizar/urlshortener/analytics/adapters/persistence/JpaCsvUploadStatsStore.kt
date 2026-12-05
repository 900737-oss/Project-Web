package es.unizar.urlshortener.analytics.adapters.persistence

import es.unizar.urlshortener.analytics.application.CsvUploadStats
import es.unizar.urlshortener.analytics.application.CsvUploadStatsStore
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Component
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionTemplate
import java.sql.SQLException
import java.util.UUID

@Component
class JpaCsvUploadStatsStore(
    private val repository: JpaCsvUploadStatsRepository,
    transactionManager: PlatformTransactionManager,
) : CsvUploadStatsStore {
    private val insertTransaction =
        TransactionTemplate(transactionManager).apply {
            propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
        }

    override fun findByUploadId(uploadId: UUID): CsvUploadStats? =
        repository
            .findById(uploadId)
            .map { it.toDomain() }
            .orElse(null)

    override fun insertIfAbsent(stats: CsvUploadStats): Boolean =
        try {
            insertTransaction.execute {
                repository.saveAndFlush(stats.toEntity())
                true
            } == true
        } catch (exception: DataIntegrityViolationException) {
            if (exception.isUniqueConstraintViolation()) {
                false
            } else {
                throw exception
            }
        }
}

private fun DataIntegrityViolationException.isUniqueConstraintViolation(): Boolean {
    var cause: Throwable? = this

    while (cause != null) {
        if (cause is SQLException && cause.sqlState == UNIQUE_VIOLATION_SQL_STATE) {
            return true
        }

        cause = cause.cause
    }

    return false
}

private const val UNIQUE_VIOLATION_SQL_STATE = "23505"
