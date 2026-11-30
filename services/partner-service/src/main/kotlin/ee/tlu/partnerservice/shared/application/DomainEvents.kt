package ee.tlu.partnerservice.shared.application

/** Marker for events that cross module boundaries. Handled synchronously inside the same transaction. */
interface DomainEvent

fun interface DomainEventPublisher {
    fun publish(event: DomainEvent)
}
