package com.inkframe.feature.canvas

import java.util.concurrent.atomic.AtomicBoolean

/** Exactly one thread resolves a prepared archive. Epoch or ownership drift fails closed. */
internal class ArchiveCommitGate(private val epochAtStage: Long) {
    enum class Claim { COMMIT, ABORT, ALREADY_RESOLVED }
    private val claimed = AtomicBoolean(false)

    fun detach(): Boolean = claimed.compareAndSet(false, true)

    fun claimOnGl(currentEpoch: Long, stillOwnsPublication: Boolean): Claim {
        if (!claimed.compareAndSet(false, true)) return Claim.ALREADY_RESOLVED
        return if (currentEpoch == epochAtStage && stillOwnsPublication) Claim.COMMIT else Claim.ABORT
    }
}
