package ee.tlu.partnerservice.shared.adapter.web

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset

fun Instant.toOffset(): OffsetDateTime = atOffset(ZoneOffset.UTC)
