
package es.unizar.urlshortener.links

import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

internal class MutableClock private constructor(
    private val current: AtomicReference<Instant>,
    private val zone: ZoneId,
) : Clock() {
    constructor(initialInstant: Instant) :
        this(
            AtomicReference(initialInstant),
            ZoneOffset.UTC,
        )

    override fun instant(): Instant = current.get()

    override fun getZone(): ZoneId = zone

    override fun withZone(zone: ZoneId): Clock = MutableClock(current, zone)

    fun setInstant(instant: Instant) {
        current.set(instant)
    }
}
