package com.yourname.assistant

object AppFilter {
    fun matches(query: String, label: String, packageName: String): Boolean {
        val normalized = query.trim().lowercase()
        if (normalized.isEmpty()) return true
        return label.lowercase().contains(normalized) || packageName.lowercase().contains(normalized)
    }
}
