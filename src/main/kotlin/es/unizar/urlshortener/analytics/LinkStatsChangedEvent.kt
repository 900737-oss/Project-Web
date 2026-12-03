package es.unizar.urlshortener.analytics

/** Published when the committed analytics representation changes. */
data class LinkStatsChangedEvent(
    val hash: String,
)
