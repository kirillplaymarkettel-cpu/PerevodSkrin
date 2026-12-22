package com.avitohunter.app.service

import com.avitohunter.app.domain.model.ReplyStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AssistTaskStoreTest {

    @Test
    fun `task expires strictly after 20 second kill-switch timeout`() {
        var now = 1_000_000L
        var reportedOutcome: AssistOutcome? = null

        val store = AssistTaskStore(clockMillis = { now })
        store.setOutcomeListener { _, outcome, _ -> reportedOutcome = outcome }

        store.enqueueOneShotTask(
            listingId = 10L,
            avitoItemId = "399000111",
            sellerCanonicalKey = "avito.ru/user/abc",
            messageText = "Здравствуйте!",
            autoSend = false
        )

        now += 19_999L
        assertNotNull(store.getValidTask())
        assertNull(reportedOutcome)

        now += 1L
        assertNull(store.getValidTask())
        assertEquals(AssistOutcome.CANCELLED_TIMEOUT, reportedOutcome)
    }

    @Test
    fun `completing task consumes it once and clears active state`() {
        val store = AssistTaskStore(clockMillis = { 500_000L })
        var calls = 0
        var lastStatus: ReplyStatus? = null
        store.setOutcomeListener { _, _, status ->
            calls++
            lastStatus = status
        }

        val task = store.enqueueOneShotTask(
            listingId = 20L,
            avitoItemId = "399000222",
            sellerCanonicalKey = "avito.ru/user/xyz",
            messageText = "Актуально?",
            autoSend = true
        )

        store.completeTask(task.taskId, AssistOutcome.AUTO_SENT, ReplyStatus.SENT)
        store.completeTask(task.taskId, AssistOutcome.AUTO_SENT, ReplyStatus.SENT)

        assertNull(store.getValidTask())
        assertEquals(1, calls)
        assertEquals(ReplyStatus.SENT, lastStatus)
    }
}
