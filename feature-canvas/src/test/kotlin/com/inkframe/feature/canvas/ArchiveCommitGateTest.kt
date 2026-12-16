package com.inkframe.feature.canvas

import org.junit.Assert.*
import org.junit.Test

class ArchiveCommitGateTest {
    @Test fun currentPublicationCommitsExactlyOnce() {
        val gate = ArchiveCommitGate(1)
        assertEquals(ArchiveCommitGate.Claim.COMMIT, gate.claimOnGl(1, true))
        assertFalse(gate.detach())
        assertEquals(ArchiveCommitGate.Claim.ALREADY_RESOLVED, gate.claimOnGl(1, true))
    }

    @Test fun changedContextOrLostPublicationAborts() {
        assertEquals(ArchiveCommitGate.Claim.ABORT, ArchiveCommitGate(1).claimOnGl(2, true))
        assertEquals(ArchiveCommitGate.Claim.ABORT, ArchiveCommitGate(1).claimOnGl(1, false))
    }

    @Test fun aDetachedViewCannotLaterCommit() {
        val gate = ArchiveCommitGate(1)
        assertTrue(gate.detach())
        assertEquals(ArchiveCommitGate.Claim.ALREADY_RESOLVED, gate.claimOnGl(1, true))
    }
}
