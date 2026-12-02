package com.scare.app.analysis.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RepetitionMotionEvidenceTest {
    private val evidence = RepetitionMotionEvidence(
        RepetitionMotionThresholds(0.08, 0.10, minimumSecondaryTravel = 0.025)
    )

    @Test fun `a slightly shallower shoulder frame can contain the valid coordinated bottom`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(100, 130.0, 103.0), atDepth = true)
        evidence.observe(sample(180, 124.0, 110.0), atDepth = true)
        val finish = sample(320, 102.0, 105.0)
        evidence.observe(finish, atDepth = false)
        assertNull(evidence.rejectionAt(finish))
    }

    @Test fun `shoulder and hip travel from different frames cannot be combined into a repetition`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(100, 130.0, 102.0), atDepth = true)
        evidence.observe(sample(180, 106.0, 115.0), atDepth = true)
        val finish = sample(320, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.BODY_TRAVEL, evidence.rejectionAt(finish))
    }

    @Test fun `a disconnected best bottom is reported as an observation gap`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(600, 130.0, 110.0), atDepth = true)
        val finish = sample(900, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.OBSERVATION_GAP, evidence.rejectionAt(finish))
    }

    @Test fun `a rejected support reading stays distinct from insufficient depth`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(150, 130.0, 110.0).copy(support = ImagePoint(30.0, 0.0)), atDepth = true)
        val finish = sample(300, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.SUPPORT_MOVED, evidence.rejectionAt(finish))
    }

    @Test fun `regular observations with sustained support movement are not a camera gap`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(100, 130.0, 110.0), atDepth = true)
        evidence.observe(sample(200, 130.0, 110.0), atDepth = true)
        for (time in 300L..900L step 100L) {
            evidence.observe(sample(time, 130.0, 110.0).copy(support = ImagePoint(30.0, 0.0)), atDepth = true)
        }
        val finish = sample(1000, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.SUPPORT_MOVED, evidence.rejectionAt(finish))
    }

    @Test fun `a foot sliding at depth cannot be hidden by a stable ankle`() {
        val planted = FootSupport(ImagePoint(0.0, 0.0), ImagePoint(15.0, 0.0))
        val sliding = FootSupport(ImagePoint(20.0, 0.0), ImagePoint(35.0, 0.0))
        evidence.start(sample(0, 100.0, 100.0).copy(footSupport = planted))
        for (time in 100L..800L step 100L) {
            evidence.observe(sample(time, 130.0, 110.0).copy(footSupport = sliding), atDepth = true)
        }
        val finish = sample(900, 100.0, 100.0).copy(footSupport = planted)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.SUPPORT_MOVED, evidence.rejectionAt(finish))
    }

    @Test fun `one deep spike between near-start observations does not count even in a long attempt`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(200, 102.0, 100.5), atDepth = false)
        evidence.observe(sample(240, 130.0, 110.0), atDepth = true)
        evidence.observe(sample(280, 101.0, 100.0), atDepth = false)
        val finish = sample(340, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertEquals(RepetitionRejection.UNCONFIRMED_DEPTH, evidence.rejectionAt(finish))
    }

    @Test fun `a fast complete motion may have only one bottom frame when adjacent motion agrees`() {
        evidence.start(sample(0, 100.0, 100.0))
        evidence.observe(sample(95, 112.0, 104.0), atDepth = false)
        evidence.observe(sample(135, 130.0, 110.0), atDepth = true)
        evidence.observe(sample(175, 111.0, 105.0), atDepth = false)
        val finish = sample(225, 100.0, 100.0)
        evidence.observe(finish, atDepth = false)
        assertNull(evidence.rejectionAt(finish))
    }

    private fun sample(time: Long, shoulder: Double, hip: Double) =
        MotionObservation(time, ImagePoint(0.0, shoulder), ImagePoint(0.0, 0.0), ImagePoint(0.0, 0.0),
            bodyScale = 100.0, secondaryMoving = ImagePoint(0.0, hip))
}
