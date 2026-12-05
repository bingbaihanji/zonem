package com.bingbaihanji.fxgl3d.method.geometry

import com.bingbaihanji.fxgl3d.method.geometry.PoissonReconstruction
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals

class PoissonReconstructionTest {

    @Test
    fun `downsample step caps working set above max points`() {
        assertEquals(1, PoissonReconstruction.downsampleStep(PoissonReconstruction.MAX_POINTS))
        assertEquals(2, PoissonReconstruction.downsampleStep(PoissonReconstruction.MAX_POINTS + 1))
        assertEquals(2, PoissonReconstruction.downsampleStep(PoissonReconstruction.MAX_POINTS * 2))
        assertEquals(3, PoissonReconstruction.downsampleStep(PoissonReconstruction.MAX_POINTS * 2 + 1))
    }
}
