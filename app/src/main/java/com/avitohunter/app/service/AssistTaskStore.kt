package com.avitohunter.app.service

import com.avitohunter.app.domain.model.ReplyStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

enum class AssistTaskStage {
    WAITING_WRITE_BUTTON,
    WAITING_INPUT_FIELD,
    PENDING_AUTO_SEND
}

enum class AssistOutcome {
    INSERTED_MANUAL_SEND,
    AUTO_SENT,
    CANCELLED_TIMEOUT,
    CANCELLED_APP_MINIMIZED,
    CANCELLED_MANUAL,
    FAILED_SEND_BUTTON_NOT_FOUND
}

data class PendingAssistTask(
    val taskId: String = UUID.randomUUID().toString(),
    val listingId: Long,
    val avitoItemId: String,
    val sellerCanonicalKey: String,
    val messageText: String,
    val autoSend: Boolean,
    val createdAtMillis: Long,
    val expiresAtMillis: Long,
    val stage: AssistTaskStage = AssistTaskStage.WAITING_WRITE_BUTTON,
    val hasEnteredAvito: Boolean = false
)

fun interface AssistOutcomeListener {
    fun onAssistFinished(
        task: PendingAssistTask,
        outcome: AssistOutcome,
        replyStatus: ReplyStatus?
    )
}

class AssistTaskStore(
    private val clockMillis: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val _activeTask = MutableStateFlow<PendingAssistTask?>(null)
    val activeTask: StateFlow<PendingAssistTask?> = _activeTask.asStateFlow()

    @Volatile
    private var outcomeListener: AssistOutcomeListener? = null

    fun setOutcomeListener(listener: AssistOutcomeListener?) {
        outcomeListener = listener
    }

    fun enqueueOneShotTask(
        listingId: Long,
        avitoItemId: String,
        sellerCanonicalKey: String,
        messageText: String,
        autoSend: Boolean,
        timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS
    ): PendingAssistTask {
        val now = clockMillis()
        val safeTimeout = timeoutMillis.coerceIn(5_000L, MAX_TIMEOUT_MILLIS)
        val task = PendingAssistTask(
            listingId = listingId,
            avitoItemId = avitoItemId,
            sellerCanonicalKey = sellerCanonicalKey,
            messageText = messageText,
            autoSend = autoSend,
            createdAtMillis = now,
            expiresAtMillis = now + safeTimeout
        )
        synchronized(lock) {
            _activeTask.value = task
        }
        return task
    }

    fun getValidTask(): PendingAssistTask? {
        val expiredTask: PendingAssistTask?
        val current: PendingAssistTask?
        synchronized(lock) {
            val task = _activeTask.value ?: return null
            if (clockMillis() >= task.expiresAtMillis) {
                _activeTask.value = null
                expiredTask = task
                current = null
            } else {
                expiredTask = null
                current = task
            }
        }
        if (expiredTask != null) {
            outcomeListener?.onAssistFinished(expiredTask, AssistOutcome.CANCELLED_TIMEOUT, null)
        }
        return current
    }

    fun markEnteredAvito(taskId: String) {
        synchronized(lock) {
            val current = _activeTask.value ?: return
            if (current.taskId == taskId && !current.hasEnteredAvito) {
                _activeTask.value = current.copy(hasEnteredAvito = true)
            }
        }
    }

    fun updateStage(taskId: String, newStage: AssistTaskStage): Boolean {
        synchronized(lock) {
            val current = _activeTask.value ?: return false
            if (current.taskId != taskId || clockMillis() >= current.expiresAtMillis) {
                return false
            }
            _activeTask.value = current.copy(stage = newStage)
            return true
        }
    }

    fun completeTask(
        taskId: String,
        outcome: AssistOutcome,
        replyStatus: ReplyStatus? = null
    ) {
        val finished: PendingAssistTask? = synchronized(lock) {
            val current = _activeTask.value
            if (current != null && current.taskId == taskId) {
                _activeTask.value = null
                current
            } else {
                null
            }
        }
        if (finished != null) {
            outcomeListener?.onAssistFinished(finished, outcome, replyStatus)
        }
    }

    fun killActiveTask(reason: AssistOutcome = AssistOutcome.CANCELLED_MANUAL) {
        val cancelled: PendingAssistTask? = synchronized(lock) {
            val current = _activeTask.value
            _activeTask.value = null
            current
        }
        if (cancelled != null) {
            outcomeListener?.onAssistFinished(cancelled, reason, null)
        }
    }

    companion object {
        const val DEFAULT_TIMEOUT_MILLIS: Long = 20_000L
        const val MAX_TIMEOUT_MILLIS: Long = 30_000L

        val shared: AssistTaskStore = AssistTaskStore()
    }
}
