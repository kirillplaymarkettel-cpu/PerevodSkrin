package com.avitohunter.app.service

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.avitohunter.app.domain.model.ReplyStatus
import com.avitohunter.app.ui.webview.AvitoWebSelectors
import java.util.Locale
import kotlin.random.Random

class AvitoAssistService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val taskStore: AssistTaskStore = AssistTaskStore.shared

    private var watchdogRunning = false
    private var lastWriteClickAtMillis = 0L
    private var pendingAutoSendRunnable: Runnable? = null

    private val killSwitchWatchdog = object : Runnable {
        override fun run() {
            val task = taskStore.getValidTask()
            if (task == null) {
                stopWatchdogAndCallbacks()
                return
            }

            val activePackage = rootInActiveWindow?.packageName?.toString()
            if (activePackage == AVITO_PACKAGE) {
                taskStore.markEnteredAvito(task.taskId)
            } else if (task.hasEnteredAvito) {
                cancelPendingAutoSend()
                taskStore.completeTask(task.taskId, AssistOutcome.CANCELLED_APP_MINIMIZED)
                stopWatchdogAndCallbacks()
                return
            }

            mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val eventPkg = event.packageName?.toString()
        if (eventPkg != AVITO_PACKAGE) return

        val task = taskStore.getValidTask() ?: return
        ensureWatchdogRunning()
        taskStore.markEnteredAvito(task.taskId)

        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() != AVITO_PACKAGE) return

        when (task.stage) {
            AssistTaskStage.WAITING_WRITE_BUTTON -> {
                val inputNode = findMessageInputNode(root)
                if (inputNode != null) {
                    if (taskStore.updateStage(task.taskId, AssistTaskStage.WAITING_INPUT_FIELD)) {
                        handleInsertText(task, inputNode)
                    }
                    return
                }

                val now = System.currentTimeMillis()
                if (now - lastWriteClickAtMillis < CLICK_DEBOUNCE_MS) return

                val writeButton = findWriteButtonNode(root)
                if (writeButton != null) {
                    lastWriteClickAtMillis = now
                    val clicked = writeButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    if (clicked) {
                        taskStore.updateStage(task.taskId, AssistTaskStage.WAITING_INPUT_FIELD)
                    }
                }
            }

            AssistTaskStage.WAITING_INPUT_FIELD -> {
                val inputNode = findMessageInputNode(root) ?: return
                handleInsertText(task, inputNode)
            }

            AssistTaskStage.PENDING_AUTO_SEND -> Unit
        }
    }

    override fun onInterrupt() {
        cancelPendingAutoSend()
        taskStore.killActiveTask(AssistOutcome.CANCELLED_MANUAL)
        stopWatchdogAndCallbacks()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        cancelPendingAutoSend()
        taskStore.killActiveTask(AssistOutcome.CANCELLED_MANUAL)
        stopWatchdogAndCallbacks()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cancelPendingAutoSend()
        stopWatchdogAndCallbacks()
        super.onDestroy()
    }

    private fun handleInsertText(task: PendingAssistTask, inputNode: AccessibilityNodeInfo) {
        val inserted = insertTextWithFallback(inputNode, task.messageText)
        if (!inserted) return

        if (!task.autoSend) {
            taskStore.completeTask(
                taskId = task.taskId,
                outcome = AssistOutcome.INSERTED_MANUAL_SEND,
                replyStatus = ReplyStatus.CHAT_OPENED
            )
            stopWatchdogAndCallbacks()
            return
        }

        if (!taskStore.updateStage(task.taskId, AssistTaskStage.PENDING_AUTO_SEND)) return

        val pauseMs = Random.nextLong(MIN_AUTO_SEND_DELAY_MS, MAX_AUTO_SEND_DELAY_MS + 1L)
        cancelPendingAutoSend()

        val runnable = Runnable {
            executeDelayedAutoSend(task.taskId)
        }
        pendingAutoSendRunnable = runnable
        mainHandler.postDelayed(runnable, pauseMs)
    }

    private fun executeDelayedAutoSend(expectedTaskId: String) {
        pendingAutoSendRunnable = null

        val task = taskStore.getValidTask() ?: return
        if (task.taskId != expectedTaskId) return

        val root = rootInActiveWindow
        if (root == null || root.packageName?.toString() != AVITO_PACKAGE) {
            taskStore.completeTask(task.taskId, AssistOutcome.CANCELLED_APP_MINIMIZED)
            stopWatchdogAndCallbacks()
            return
        }

        val sendButton = findSendButtonNode(root)
        if (sendButton != null && sendButton.isEnabled) {
            val clicked = sendButton.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (clicked) {
                taskStore.completeTask(
                    taskId = task.taskId,
                    outcome = AssistOutcome.AUTO_SENT,
                    replyStatus = ReplyStatus.SENT
                )
            } else {
                taskStore.completeTask(
                    taskId = task.taskId,
                    outcome = AssistOutcome.FAILED_SEND_BUTTON_NOT_FOUND,
                    replyStatus = ReplyStatus.CHAT_OPENED
                )
            }
        } else {
            taskStore.completeTask(
                taskId = task.taskId,
                outcome = AssistOutcome.FAILED_SEND_BUTTON_NOT_FOUND,
                replyStatus = ReplyStatus.CHAT_OPENED
            )
        }
        stopWatchdogAndCallbacks()
    }

    private fun insertTextWithFallback(
        inputNode: AccessibilityNodeInfo,
        text: String
    ): Boolean {
        inputNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }

        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText(CLIPBOARD_LABEL, text))
        inputNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        return inputNode.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findWriteButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findFirstNode(root) { node ->
            val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val isWriteLabel = text == "написать" ||
                text.startsWith("написать сообщ") ||
                desc == "написать" ||
                desc.startsWith("написать сообщ")

            isWriteLabel && node.isVisibleToUser
        }?.let { findClickableAncestor(it) }
    }

    private fun findMessageInputNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findFirstNode(root) { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@findFirstNode false
            val className = node.className?.toString().orEmpty()
            val isInputClass = node.isEditable || className.endsWith("EditText")
            if (!isInputClass) return@findFirstNode false

            val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()
            val hint = node.hintText?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val isSearchField = viewId.contains("search") ||
                hint.contains("поиск") ||
                hint.contains("искать")

            !isSearchField
        }
    }

    private fun findSendButtonNode(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        return findFirstNode(root) { node ->
            if (!node.isVisibleToUser || !node.isEnabled) return@findFirstNode false
            val text = node.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val desc = node.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val viewId = node.viewIdResourceName?.lowercase(Locale.ROOT).orEmpty()

            text == "отправить" ||
                desc.contains("отправить") ||
                desc == "send" ||
                viewId.contains("send_button") ||
                viewId.endsWith("send")
        }?.let { findClickableAncestor(it) }
    }

    private fun findClickableAncestor(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var current: AccessibilityNodeInfo? = node
        repeat(MAX_PARENT_HOPS) {
            if (current == null) return null
            if (current!!.isClickable && current!!.isEnabled) return current
            current = current!!.parent
        }
        return if (node.isEnabled) node else null
    }

    private fun findFirstNode(
        root: AccessibilityNodeInfo,
        predicate: (AccessibilityNodeInfo) -> Boolean
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0

        while (queue.isNotEmpty() && visited < MAX_TRAVERSAL_NODES) {
            val current = queue.removeFirst()
            visited++
            if (predicate(current)) {
                return current
            }
            val childCount = current.childCount
            for (i in 0 until childCount) {
                current.getChild(i)?.let { queue.addLast(it) }
            }
        }
        return null
    }

    private fun ensureWatchdogRunning() {
        if (!watchdogRunning) {
            watchdogRunning = true
            mainHandler.postDelayed(killSwitchWatchdog, WATCHDOG_INTERVAL_MS)
        }
    }

    private fun cancelPendingAutoSend() {
        pendingAutoSendRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingAutoSendRunnable = null
    }

    private fun stopWatchdogAndCallbacks() {
        watchdogRunning = false
        mainHandler.removeCallbacks(killSwitchWatchdog)
        cancelPendingAutoSend()
    }

    companion object {
        private const val AVITO_PACKAGE = AvitoWebSelectors.AVITO_PACKAGE_NAME
        private const val CLIPBOARD_LABEL = "AvitoHunterReply"
        private const val WATCHDOG_INTERVAL_MS = 1_000L
        private const val CLICK_DEBOUNCE_MS = 1_500L
        private const val MIN_AUTO_SEND_DELAY_MS = 2_000L
        private const val MAX_AUTO_SEND_DELAY_MS = 5_000L
        private const val MAX_PARENT_HOPS = 5
        private const val MAX_TRAVERSAL_NODES = 400
    }
}
