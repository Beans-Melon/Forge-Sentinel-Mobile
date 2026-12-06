package com.codelinecore.forgesentinel;

import org.junit.Test;

public final class SegmentedDownloaderRegressionTest {
    @Test(timeout = 100_000)
    public void verifiesRangeIntegrityAndResumesInterruptedSegments() throws Exception {
        SegmentedDownloaderHostTest.main(new String[0]);
    }
}
