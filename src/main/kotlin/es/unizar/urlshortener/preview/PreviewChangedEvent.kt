package es.unizar.urlshortener.preview

/** Notification only; consumers read the committed preview through its owning module. */
data class PreviewChangedEvent(
    val hash: String,
)
