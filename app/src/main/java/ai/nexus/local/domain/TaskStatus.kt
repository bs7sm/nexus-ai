package ai.nexus.local.domain
enum class TaskStatus { PLANNED, QUEUED, RUNNING, WAITING_APPROVAL, SUCCEEDED, FAILED, CANCELLED }
object TaskTransitions {
    private val allowed = mapOf(
        TaskStatus.PLANNED to setOf(TaskStatus.QUEUED, TaskStatus.CANCELLED),
        TaskStatus.QUEUED to setOf(TaskStatus.RUNNING, TaskStatus.CANCELLED),
        TaskStatus.RUNNING to setOf(TaskStatus.WAITING_APPROVAL, TaskStatus.SUCCEEDED, TaskStatus.FAILED, TaskStatus.CANCELLED),
        TaskStatus.WAITING_APPROVAL to setOf(TaskStatus.QUEUED, TaskStatus.CANCELLED),
        TaskStatus.SUCCEEDED to emptySet(),
        TaskStatus.FAILED to setOf(TaskStatus.QUEUED, TaskStatus.CANCELLED),
        TaskStatus.CANCELLED to emptySet()
    )
    fun canTransition(from: TaskStatus, to: TaskStatus): Boolean = allowed[from]?.contains(to) == true
}
