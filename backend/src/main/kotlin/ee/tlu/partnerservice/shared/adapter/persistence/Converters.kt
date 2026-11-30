package ee.tlu.partnerservice.shared.adapter.persistence

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** Stores a small set of codes (roles, entitlements, ids) as a comma separated text column. */
@Converter
class StringSetConverter : AttributeConverter<Set<String>, String> {
    override fun convertToDatabaseColumn(attribute: Set<String>?): String = attribute.orEmpty().sorted().joinToString(",")
    override fun convertToEntityAttribute(dbData: String?): Set<String> =
        dbData.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSortedSet()
}

fun <T : Any> org.springframework.data.domain.Page<T>.toPage() =
    ee.tlu.partnerservice.shared.application.Page(content, number, size, totalElements)

fun ee.tlu.partnerservice.shared.application.PageRequest.toSpring(sort: org.springframework.data.domain.Sort) =
    org.springframework.data.domain.PageRequest.of(page, size, sort)
