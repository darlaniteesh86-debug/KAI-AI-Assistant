package dev.jarvis

/** Display state is never an authorization to perform a device action. */
enum class ActivityState(val label: String) {
    Idle("Ready for text"), Listening("Listening"), Thinking("Thinking"),
    Searching("Searching"), Speaking("Speaking"), Executing("Working"),
    Completed("Complete"), Error("Needs attention")
}

interface VoicePort {
    suspend fun monitorStop(ready: () -> Unit, detect: (String) -> Boolean): String
    suspend fun listen(language: String, meter: (Float) -> Unit, partial: (String) -> Unit): String
    suspend fun speak(text: String, language: String, rate: Float, style: SpeechStyle)
}

sealed interface DeviceAction {
    data class Launch(val allowedPackage: String) : DeviceAction
    data class Timer(val seconds: Int) : DeviceAction
}

interface ActionPort {
    suspend fun prepare(action: DeviceAction): Checkpoint
    suspend fun execute(approved: Checkpoint): Result<Unit>
    fun stop()
}

data class Checkpoint(val action: DeviceAction, val permission: String?, val summary: String)

/** Future opt-in, redacted observations only. No screen service in Phase 1. */
interface ScreenPort { suspend fun observeWithConsent(): List<String> }

interface Planner {
    suspend fun propose(goal: String): List<DeviceAction>
}
