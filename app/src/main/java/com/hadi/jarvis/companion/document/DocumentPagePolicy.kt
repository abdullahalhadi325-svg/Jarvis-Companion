package com.hadi.jarvis.companion.document

// README: paper OCR
class DocumentPagePolicy {
    fun isValidPageRange(startPage: Int, endPage: Int, totalPages: Int): Boolean {
        if (totalPages <= 0) return false
        return startPage >= 1 && endPage >= startPage && endPage <= totalPages
    }
}
