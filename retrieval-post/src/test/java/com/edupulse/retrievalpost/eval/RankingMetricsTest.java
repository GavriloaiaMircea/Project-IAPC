package com.edupulse.retrievalpost.eval;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** Small cases computed by hand. */
class RankingMetricsTest {

    /** First relevant chunk at rank 1, 3, none and 2. */
    private static final List<Integer> RANKS = Arrays.asList(1, 3, null, 2);

    @Test
    void firstRelevantRankIsOneBased() {
        assertThat(RankingMetrics.firstRelevantRank(List.of(false, false, true, true))).isEqualTo(3);
        assertThat(RankingMetrics.firstRelevantRank(List.of(true))).isEqualTo(1);
        assertThat(RankingMetrics.firstRelevantRank(List.of(false, false))).isNull();
        assertThat(RankingMetrics.firstRelevantRank(List.of())).isNull();
    }

    @Test
    void meanReciprocalRank() {
        // k=3: (1 + 1/3 + 0 + 1/2) / 4 = 1.8333 / 4
        assertThat(RankingMetrics.meanReciprocalRank(RANKS, 3)).isCloseTo(0.458333, within(1e-6));
        // k=2: the rank 3 no longer counts: (1 + 0 + 0 + 1/2) / 4
        assertThat(RankingMetrics.meanReciprocalRank(RANKS, 2)).isEqualTo(0.375);
        // k=1: only the first question: 1 / 4
        assertThat(RankingMetrics.meanReciprocalRank(RANKS, 1)).isEqualTo(0.25);
    }

    @Test
    void recallIsTheShareOfQuestionsAnsweredInTheTopK() {
        assertThat(RankingMetrics.recall(RANKS, 3)).isEqualTo(0.75);
        assertThat(RankingMetrics.recall(RANKS, 2)).isEqualTo(0.5);
        assertThat(RankingMetrics.recall(RANKS, 20)).isEqualTo(0.75);
    }

    @Test
    void reciprocalRankAndHitOfOneQuestion() {
        assertThat(RankingMetrics.reciprocalRank(4, 5)).isEqualTo(0.25);
        assertThat(RankingMetrics.reciprocalRank(6, 5)).isZero();
        assertThat(RankingMetrics.reciprocalRank(null, 5)).isZero();
        assertThat(RankingMetrics.hit(5, 5)).isTrue();
        assertThat(RankingMetrics.hit(6, 5)).isFalse();
    }

    @Test
    void nearestRankPercentile() {
        List<Long> five = List.of(5L, 1L, 9L, 3L, 7L); // sorted 1 3 5 7 9
        assertThat(RankingMetrics.percentile(five, 50)).isEqualTo(5);  // ceil(2.5) = 3rd value
        assertThat(RankingMetrics.percentile(five, 95)).isEqualTo(9);  // ceil(4.75) = 5th value
        List<Long> four = List.of(40L, 10L, 30L, 20L);
        assertThat(RankingMetrics.percentile(four, 50)).isEqualTo(20); // ceil(2) = 2nd value
        assertThat(RankingMetrics.percentile(four, 95)).isEqualTo(40);
        assertThat(RankingMetrics.percentile(List.of(7L), 95)).isEqualTo(7);
    }

    @Test
    void rejectsEmptyInput() {
        assertThatThrownBy(() -> RankingMetrics.meanReciprocalRank(List.of(), 5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RankingMetrics.percentile(List.of(), 50)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RankingMetrics.percentile(List.of(1L), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
