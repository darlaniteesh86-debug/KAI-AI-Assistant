package dev.jarvis

/** Keep just the last two seconds of PCM in RAM for an uninterrupted follow-up. */
internal class StopWindow(capacity: Int = 32000) {
    private val samples = ShortArray(capacity)
    private var next = 0
    private var used = 0

    fun append(block: ShortArray, count: Int) {
        require(count in 0..minOf(samples.size, block.size))
        val first = minOf(count, samples.size - next)
        block.copyInto(samples, next, 0, first)
        if (count > first) block.copyInto(samples, 0, first, count)
        next = (next + count) % samples.size
        used = minOf(used + count, samples.size)
    }

    fun recent(): ShortArray {
        if (used < samples.size) return samples.copyOf(used)
        return samples.copyOfRange(next, used) + samples.copyOf(next)
    }
}

// Constrained hypotheses are only a signal to cut audio. Never submit their words.
internal fun stopSignal(hypothesis: String): String? {
    val words = hypothesis.split(' ')
    return when {
        "stop" in words -> "stop"
        "end conversation" in hypothesis -> "end conversation"
        else -> null
    }
}

internal const val STOP_GRAMMAR = """["stop","stop listening","end conversation","shop","[unk]"]"""
