package ee.tlu.partnerservice.shared.application

data class PageRequest(val page: Int, val size: Int) {
    init {
        require(page >= 0) { "page must be >= 0" }
        require(size in 1..100) { "size must be 1..100" }
    }
}

data class Page<T>(val items: List<T>, val page: Int, val size: Int, val totalElements: Long) {
    fun <R> map(transform: (T) -> R) = Page(items.map(transform), page, size, totalElements)
}
