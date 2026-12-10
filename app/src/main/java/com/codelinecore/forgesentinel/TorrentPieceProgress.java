package com.codelinecore.forgesentinel;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntPredicate;

/** An immutable view of contiguous groups of BitTorrent pieces in file order. */
final class TorrentPieceProgress {
    private static final int MAX_GROUPS = 32;
    static final TorrentPieceProgress EMPTY = new TorrentPieceProgress(0, 0, new float[0], new boolean[0]);

    final int pieceCount;
    final int verifiedCount;
    private final float[] verifiedFractions;
    private final boolean[] activeGroups;

    private TorrentPieceProgress(int pieceCount, int verifiedCount, float[] verifiedFractions,
                                 boolean[] activeGroups) {
        this.pieceCount = pieceCount;
        this.verifiedCount = verifiedCount;
        this.verifiedFractions = verifiedFractions;
        this.activeGroups = activeGroups;
    }

    static TorrentPieceProgress read(int pieces, int verified, IntPredicate hasPiece,
                                     Consumer<IntConsumer> visitActivePieces) {
        if (pieces <= 0) return EMPTY;

        int groupCount = Math.min(pieces, MAX_GROUPS);
        float[] fractions = new float[groupCount];
        boolean[] active = new boolean[groupCount];

        if (verified > 0) {
            for (int group = 0; group < groupCount; group++) {
                int start = boundary(group, pieces, groupCount);
                int end = boundary(group + 1, pieces, groupCount);
                if (verified == pieces) {
                    fractions[group] = 1f;
                    continue;
                }
                int count = 0;
                for (int piece = start; piece < end; piece++) {
                    if (hasPiece.test(piece)) count++;
                }
                fractions[group] = (float) count / (end - start);
            }
        }

        if (verified < pieces) {
            visitActivePieces.accept(piece -> {
                if (piece < 0 || piece >= pieces || hasPiece.test(piece)) return;
                int group = (int) ((((piece + 1L) * groupCount) - 1) / pieces);
                active[group] = true;
            });
        }
        return new TorrentPieceProgress(pieces, verified, fractions, active);
    }

    private static int boundary(int group, int pieces, int groupCount) {
        return (int) ((long) group * pieces / groupCount);
    }

    int groupCount() {
        return verifiedFractions.length;
    }

    float fraction(int group) {
        return verifiedFractions[group];
    }

    boolean isActive(int group) {
        return activeGroups[group];
    }
}
