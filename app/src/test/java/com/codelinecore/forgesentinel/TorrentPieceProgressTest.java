package com.codelinecore.forgesentinel;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class TorrentPieceProgressTest {
    @Test
    public void waitsForMetadataWithoutCreatingEmptyBars() {
        TorrentPieceProgress progress = TorrentPieceProgress.read(0, 0, piece -> false,
                visitor -> fail("Metadata is required before requesting active pieces"));
        assertEquals(0, progress.groupCount());
    }

    @Test
    public void mapsOutOfOrderPiecesWithoutFillingEarlierBars() {
        TorrentPieceProgress progress = TorrentPieceProgress.read(5, 2,
                piece -> piece == 1 || piece == 4, visitor -> {
                    visitor.accept(3);
                    visitor.accept(4);
                    visitor.accept(-1);
                    visitor.accept(5);
                });

        assertEquals(5, progress.groupCount());
        assertEquals(2, progress.verifiedCount);
        assertEquals(0f, progress.fraction(0), 0f);
        assertEquals(1f, progress.fraction(1), 0f);
        assertEquals(0f, progress.fraction(3), 0f);
        assertEquals(1f, progress.fraction(4), 0f);
        assertTrue(progress.isActive(3));
        assertFalse(progress.isActive(4));
    }

    @Test
    public void mapsEveryUnevenGroupBoundaryToTheCorrectBar() {
        for (int total = 33; total <= 100; total++) {
            for (int group = 0; group < 32; group++) {
                int start = group * total / 32;
                int end = (group + 1) * total / 32;
                TorrentPieceProgress progress = TorrentPieceProgress.read(total, 1,
                        piece -> piece == start, visitor -> visitor.accept(end - 1));
                assertEquals(32, progress.groupCount());
                assertEquals(1f / (end - start), progress.fraction(group), 0f);
                assertEquals(end - start > 1, progress.isActive(group));
            }
        }
    }

    @Test
    public void showsEveryGroupCompleteWithoutReadingTheQueueOrIndividualBits() {
        TorrentPieceProgress progress = TorrentPieceProgress.read(65, 65, piece -> {
            fail("Complete torrents do not need per-piece lookups");
            return false;
        }, visitor -> fail("Complete torrents have no active requests"));
        assertEquals(65, progress.pieceCount);
        for (int group = 0; group < progress.groupCount(); group++) {
            assertEquals(1f, progress.fraction(group), 0f);
            assertFalse(progress.isActive(group));
        }
    }
}
