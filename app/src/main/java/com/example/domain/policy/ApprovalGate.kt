package com.example.domain.policy

import com.example.domain.model.ApprovalSpec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class ApprovalRequest(
    val id: String,
    val toolName: String,
    val spec: ApprovalSpec
)

sealed interface Decision {
    data object Approve : Decision
    data object ApproveAlways : Decision
    data object Reject : Decision
}

/**
 * Suspends agent execution until the user approves, always-approves, or rejects a sensitive tool.
 * Fixes the PDF cancellation leak by cleaning up `_pending` and `waiter` inside `finally`.
 */
class ApprovalGate {
    private val counter = AtomicLong(0)
    private val requestMutex = Mutex()

    private val _pending = MutableStateFlow<ApprovalRequest?>(null)
    val pending: StateFlow<ApprovalRequest?> = _pending.asStateFlow()

    private val alwaysApprovedSet: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val _alwaysApproved = MutableStateFlow<Set<String>>(emptySet())
    val alwaysApproved: StateFlow<Set<String>> = _alwaysApproved.asStateFlow()

    @Volatile
    private var waiter: CompletableDeferred<Decision>? = null

    suspend fun request(toolName: String, spec: ApprovalSpec): Decision = requestMutex.withLock {
        if (toolName in alwaysApprovedSet) return@withLock Decision.Approve

        val request = ApprovalRequest(
            id = "ap-${counter.incrementAndGet()}",
            toolName = toolName,
            spec = spec
        )
        val deferred = CompletableDeferred<Decision>()
        waiter = deferred
        _pending.value = request

        val decision = try {
            deferred.await()
        } finally {
            waiter = null
            if (_pending.value?.id == request.id) {
                _pending.value = null
            }
        }

        if (decision == Decision.ApproveAlways) {
            alwaysApprovedSet.add(toolName)
            _alwaysApproved.value = alwaysApprovedSet.toSet()
        }
        decision
    }

    fun resolve(decision: Decision) {
        waiter?.complete(decision)
    }

    fun cancelPending() {
        waiter?.complete(Decision.Reject)
        waiter = null
        _pending.value = null
    }

    fun resetAlways() {
        alwaysApprovedSet.clear()
        _alwaysApproved.value = emptySet()
    }
}
