package ai.nexus.local
import ai.nexus.local.domain.TaskStatus
import ai.nexus.local.domain.TaskTransitions
import org.junit.Assert.*
import org.junit.Test
class TaskTransitionsTest {
    @Test fun plannedCanQueue() = assertTrue(TaskTransitions.canTransition(TaskStatus.PLANNED, TaskStatus.QUEUED))
    @Test fun succeededIsTerminal() = assertFalse(TaskTransitions.canTransition(TaskStatus.SUCCEEDED, TaskStatus.QUEUED))
    @Test fun runningCanWaitForApproval() = assertTrue(TaskTransitions.canTransition(TaskStatus.RUNNING, TaskStatus.WAITING_APPROVAL))
    @Test fun cannotSkipQueue() = assertFalse(TaskTransitions.canTransition(TaskStatus.PLANNED, TaskStatus.RUNNING))
}
