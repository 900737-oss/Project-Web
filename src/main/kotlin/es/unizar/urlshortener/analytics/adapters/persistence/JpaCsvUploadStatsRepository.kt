package es.unizar.urlshortener.analytics.adapters.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface JpaCsvUploadStatsRepository : JpaRepository<CsvUploadStatsEntity, UUID>
