package com.heaventreat.obhod.update.model

internal data class ReleaseVersion(private val parts: List<Int?>) : Comparable<ReleaseVersion> {
    override fun compareTo(other: ReleaseVersion): Int {
        val maxParts = maxOf(parts.size, other.parts.size)
        for (index in 0 until maxParts) {
            val self = parts.getOrElse(index) { 0 } ?: 0
            val target = other.parts.getOrElse(index) { 0 } ?: 0
            val comparison = self.compareTo(target)
            if (comparison != 0) return comparison
        }
        return 0
    }

    fun hasWildcard(): Boolean = parts.any { it == null }

    fun matches(other: ReleaseVersion): Boolean {
        val maxParts = maxOf(parts.size, other.parts.size)
        for (index in 0 until maxParts) {
            val self = parts.getOrElse(index) { 0 }
            val target = other.parts.getOrElse(index) { 0 }
            if (self == null || target == null) continue
            if (self != target) return false
        }
        return true
    }

    companion object {
        private const val WILDCARDS = "xX*"
        private val VERSION_PATTERN = Regex("^v?((?:\\d+|x|X|\\*)(?:\\.(?:\\d+|x|X|\\*))*)$")

        fun parse(value: String): ReleaseVersion? {
            val match = VERSION_PATTERN.matchEntire(value) ?: return null
            val parts = match.groupValues[1].split('.').map { part ->
                if (part.length == 1 && part[0] in WILDCARDS) null
                else part.toIntOrNull() ?: return null
            }
            return ReleaseVersion(parts)
        }
    }
}
