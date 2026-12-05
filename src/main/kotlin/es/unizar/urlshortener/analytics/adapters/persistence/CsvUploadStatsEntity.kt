package es.unizar.urlshortener.analytics.adapters.persistence

import es.unizar.urlshortener.analytics.application.CsvUploadStats
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.PostLoad
import jakarta.persistence.PostPersist
import jakarta.persistence.Table
import jakarta.persistence.Transient
import org.springframework.data.domain.Persistable
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "csv_upload_stats")
class CsvUploadStatsEntity(
    @Id
    @Column(name = "upload_id", nullable = false, updatable = false)
    var uploadId: UUID,
    @Column(name = "total_rows", nullable = false)
    var total: Int,
    @Column(name = "created_rows", nullable = false)
    var created: Int,
    @Column(name = "rejected_rows", nullable = false)
    var rejected: Int,
    @Column(name = "occurred_at", nullable = false)
    var occurredAt: Instant,
) : Persistable<UUID> {
    @Transient
    private var newEntity = true

    override fun getId(): UUID = uploadId

    override fun isNew(): Boolean = newEntity

    @PostLoad
    @PostPersist
    fun markNotNew() {
        newEntity = false
    }
}

fun CsvUploadStats.toEntity() =
    CsvUploadStatsEntity(
        uploadId = uploadId,
        total = total,
        created = created,
        rejected = rejected,
        occurredAt = occurredAt,
    )

fun CsvUploadStatsEntity.toDomain() =
    CsvUploadStats(
        uploadId = uploadId,
        total = total,
        created = created,
        rejected = rejected,
        occurredAt = occurredAt,
    )
