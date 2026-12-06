package com.example.game

import com.example.model.AccessState

/**
 * Pure-Kotlin Host Anti-Cheat Access-Approval State Machine.
 * - Host starts LOCKED and cannot open the game room directly.
 * - Requesting access sends ACCESS_REQ to every approved guest/player.
 * - Unanimous Allow transitions to UNLOCKED; a single Deny immediately transitions to DENIED
 *   and surfaces who denied it.
 * - Leaving the game room resets state back to LOCKED.
 */
class AccessApprovalStateMachine {
    var state: AccessState = AccessState.LOCKED
        private set
    var activeRequestId: String? = null
        private set
    var deniedByName: String? = null
        private set

    private var expectedVoters: Set<String> = emptySet()
    private val approvals = mutableSetOf<String>()

    fun requestAccess(requestId: String, voterIds: Set<String>): AccessState {
        activeRequestId = requestId
        deniedByName = null
        approvals.clear()
        expectedVoters = voterIds
        state = if (voterIds.isEmpty()) AccessState.UNLOCKED else AccessState.REQUESTING
        return state
    }

    fun recordVote(requestId: String, playerId: String, playerName: String, allow: Boolean): AccessState {
        if (state != AccessState.REQUESTING || requestId != activeRequestId) {
            return state
        }
        if (playerId !in expectedVoters) {
            return state
        }
        if (!allow) {
            state = AccessState.DENIED
            deniedByName = playerName
            approvals.clear()
            return state
        }
        approvals.add(playerId)
        if (approvals.containsAll(expectedVoters)) {
            state = AccessState.UNLOCKED
        }
        return state
    }

    fun leaveGameRoom(): AccessState {
        state = AccessState.LOCKED
        activeRequestId = null
        deniedByName = null
        approvals.clear()
        expectedVoters = emptySet()
        return state
    }

    fun resetDenied(): AccessState {
        if (state == AccessState.DENIED) {
            state = AccessState.LOCKED
            deniedByName = null
            activeRequestId = null
        }
        return state
    }

    fun approvedCount(): Int = approvals.size
    fun expectedCount(): Int = expectedVoters.size
}
