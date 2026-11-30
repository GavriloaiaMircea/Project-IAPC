package com.edupulse.retrievalpost.eval;

import java.util.Collection;
import java.util.List;

/**
 * Ranking metrics of the evaluation. A question is described by the 1-based rank of its first
 * relevant chunk, or {@code null} when no returned chunk is relevant.
 * <ul>
 *   <li><b>MRR@k</b>: mean over the questions of {@code 1/rank} when {@code rank <= k}, otherwise 0.</li>
 *   <li><b>recall@k</b>: share of questions with a relevant chunk in the top k. The criteria of a
 *       question are alternative ways to find its answer (any one is enough), so recall here is the
 *       share of answered questions (also called hit rate).</li>
 *   <li><b>p50/p95</b>: nearest-rank percentile, the smallest value with at least p% of the
 *       values at or below it.</li>
 * </ul>
 */
public final class RankingMetrics {

    private RankingMetrics() {
    }

    /** @return 1-based rank of the first {@code true}, or {@code null} */
    public static Integer firstRelevantRank(List<Boolean> relevance) {
        for (int i = 0; i < relevance.size(); i++) {
            if (relevance.get(i)) {
                return i + 1;
            }
        }
        return null;
    }

    public static double reciprocalRank(Integer rank, int k) {
        return rank != null && rank <= k ? 1.0 / rank : 0.0;
    }

    public static boolean hit(Integer rank, int k) {
        return rank != null && rank <= k;
    }

    public static double meanReciprocalRank(Collection<Integer> ranks, int k) {
        requireValues(ranks);
        return ranks.stream().mapToDouble(rank -> reciprocalRank(rank, k)).sum() / ranks.size();
    }

    public static double recall(Collection<Integer> ranks, int k) {
        requireValues(ranks);
        return (double) ranks.stream().filter(rank -> hit(rank, k)).count() / ranks.size();
    }

    /** Nearest-rank percentile of {@code values}, {@code 0 < p <= 100}. */
    public static long percentile(Collection<Long> values, double p) {
        requireValues(values);
        if (p <= 0 || p > 100) {
            throw new IllegalArgumentException("percentile must be in (0, 100], got " + p);
        }
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(p / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, index));
    }

    private static void requireValues(Collection<?> values) {
        if (values == null || values.isEmpty()) {
            throw new IllegalArgumentException("no values");
        }
    }
}
