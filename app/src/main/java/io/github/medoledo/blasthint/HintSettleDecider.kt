package io.github.medoledo.blasthint

/**
 * Decides when a freshly read screen may replace the current hint plan.
 *
 * The game animates drops, clears and refills. A capture taken mid-animation
 * yields a half-updated state; planning from it made the hint flicker to a
 * wrong plan while a piece was still being moved. Rules:
 *  - a signature equal to the confirmed one is always kept,
 *  - a tray-only change (board identical to the confirmed board) is a drag or
 *    refill transient and is never applied,
 *  - any other change must repeat on two consecutive reads before it applies.
 */
class HintSettleDecider {

    enum class Action { KEEP, WATCH, APPLY }

    private var pendingSignature: String? = null

    fun decide(
        board: Long,
        signature: String,
        confirmedSignature: String?,
        confirmedBoard: Long?
    ): Action {
        if (signature == confirmedSignature) {
            pendingSignature = null
            return Action.KEEP
        }
        if (confirmedBoard != null && board == confirmedBoard) {
            pendingSignature = null
            return Action.KEEP
        }
        if (signature == pendingSignature) {
            pendingSignature = null
            return Action.APPLY
        }
        pendingSignature = signature
        return Action.WATCH
    }

    fun reset() {
        pendingSignature = null
    }
}
