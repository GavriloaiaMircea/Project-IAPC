package com.edupulse.retrievalpost.rerank;

import com.edupulse.retrievalpost.candidates.Candidate;
import com.edupulse.retrievalpost.candidates.CandidateList;
import com.edupulse.retrievalpost.candidates.RetrievalPreClient;
import com.edupulse.retrievalpost.candidates.RetrievalPreUnavailableException;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RerankServiceTest {

    private RetrievalPreClient retrievalPre;
    private RerankerClient reranker;
    private RerankService service;

    @BeforeEach
    void setUp() {
        retrievalPre = mock(RetrievalPreClient.class);
        reranker = mock(RerankerClient.class);
        service = new RerankService(retrievalPre, reranker, TestProperties.rerank("http://pre", "http://tei"));
    }

    /** Candidates c1..cN with decreasing vector scores. */
    static CandidateList candidates(int count) {
        List<Candidate> list = IntStream.rangeClosed(1, count)
                .mapToObj(i -> new Candidate("text " + i, 0.9 - i * 0.01, "doc-" + i, "s" + i + ".pdf", 1, i, null))
                .toList();
        return new CandidateList("normalized q", null, null, list);
    }

    private void givenCandidates(int count) {
        when(retrievalPre.search(any(), anyInt(), anyList(), any())).thenReturn(candidates(count));
    }

    @Test
    void reordersByRerankerScoreAndKeepsBothRankings() {
        givenCandidates(4);
        when(reranker.rerank(eq("normalized q"), eq(List.of("text 1", "text 2", "text 3", "text 4"))))
                .thenReturn(new double[]{0.10, 0.95, 0.02, 0.60});

        RerankResult result = service.search(new RerankQuery("q", 4, 4, List.of(), null, true));

        assertThat(result.reranked()).isTrue();
        assertThat(result.rerankError()).isNull();
        assertThat(result.results()).extracting(RankedChunk::content)
                .containsExactly("text 2", "text 4", "text 1", "text 3");
        assertThat(result.results()).extracting(RankedChunk::rank).containsExactly(1, 2, 3, 4);
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(2, 4, 1, 3);
        assertThat(result.results()).extracting(RankedChunk::rerankScore).containsExactly(0.95, 0.60, 0.10, 0.02);
        assertThat(result.results().getFirst().score()).isEqualTo(0.88); // vector score kept
        assertThat(result.model()).isEqualTo(TestProperties.MODEL);
        assertThat(result.latencyMs().rerank()).isNotNull();
    }

    @Test
    void cutsToKAfterReranking() {
        givenCandidates(20);
        double[] scores = new double[20];
        scores[17] = 0.9; // c18 is the best, c5 the second
        scores[4] = 0.8;
        when(reranker.rerank(anyString(), anyList())).thenReturn(scores);

        RerankResult result = service.search(new RerankQuery("q", 2, 20, List.of(), null, true));

        assertThat(result.candidates()).isEqualTo(20);
        assertThat(result.count()).isEqualTo(2);
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(18, 5);
        verify(retrievalPre).search("q", 20, List.of(), null);
    }

    @Test
    void equalScoresKeepTheVectorOrder() {
        givenCandidates(3);
        when(reranker.rerank(anyString(), anyList())).thenReturn(new double[]{0.5, 0.7, 0.5});

        RerankResult result = service.search(new RerankQuery("q", 3, 3, List.of(), null, true));

        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(2, 1, 3);
    }

    @Test
    void zeroCandidatesNeedNoReranker() {
        givenCandidates(0);

        RerankResult result = service.search(new RerankQuery("q", 5, 20, List.of(), null, true));

        assertThat(result.count()).isZero();
        assertThat(result.results()).isEmpty();
        assertThat(result.reranked()).isFalse();
        assertThat(result.rerankError()).isNull();
        assertThat(result.latencyMs().rerank()).isNull();
        verify(reranker, never()).rerank(anyString(), anyList());
    }

    @Test
    void fewerCandidatesThanKAreAllReturned() {
        givenCandidates(2);
        when(reranker.rerank(anyString(), anyList())).thenReturn(new double[]{0.1, 0.2});

        RerankResult result = service.search(new RerankQuery("q", 5, 20, List.of(), null, true));

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(2, 1);
    }

    @Test
    void rerankFalseKeepsTheVectorOrderWithoutCallingTheReranker() {
        givenCandidates(20);

        RerankResult result = service.search(new RerankQuery("q", 5, 20, List.of(), null, false));

        assertThat(result.rerank()).isFalse();
        assertThat(result.reranked()).isFalse();
        assertThat(result.model()).isNull();
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(1, 2, 3, 4, 5);
        assertThat(result.results()).extracting(RankedChunk::rerankScore).containsOnlyNulls();
        verify(reranker, never()).rerank(anyString(), anyList());
    }

    @Test
    void rerankerFailureKeepsTheOriginalOrderWithTheReason() {
        givenCandidates(20);
        when(reranker.rerank(anyString(), anyList()))
                .thenThrow(new RerankerException("reranker timed out after 5000 ms"));

        RerankResult result = service.search(new RerankQuery("q", 5, 20, List.of(), null, true));

        assertThat(result.rerank()).isTrue();
        assertThat(result.reranked()).isFalse();
        assertThat(result.rerankError()).isEqualTo("reranker timed out after 5000 ms");
        assertThat(result.count()).isEqualTo(5);
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(1, 2, 3, 4, 5);
        assertThat(result.results()).extracting(RankedChunk::rerankScore).containsOnlyNulls();
        assertThat(result.latencyMs().rerank()).isNotNull();
    }

    @Test
    void anUnexpectedRerankerErrorAlsoFallsBack() {
        givenCandidates(3);
        when(reranker.rerank(anyString(), anyList())).thenThrow(new IllegalStateException("boom"));

        RerankResult result = service.search(new RerankQuery("q", 3, 3, List.of(), null, true));

        assertThat(result.reranked()).isFalse();
        assertThat(result.rerankError()).isEqualTo("unexpected reranker error (IllegalStateException: boom)");
        assertThat(result.results()).extracting(RankedChunk::originalRank).containsExactly(1, 2, 3);
    }

    @Test
    void passesQueryFiltersAndMatchToRetrievalPre() {
        when(retrievalPre.search(any(), anyInt(), anyList(), any()))
                .thenReturn(new CandidateList("q", "q  ", "source eq \"a.pdf\"", List.of()));

        RerankResult result = service.search(
                new RerankQuery("q  ", 3, 10, List.of("source:eq:a.pdf", "page:gte:2"), "any", true));

        verify(retrievalPre).search("q  ", 10, List.of("source:eq:a.pdf", "page:gte:2"), "any");
        assertThat(result.originalQuery()).isEqualTo("q  ");
        assertThat(result.filter()).isEqualTo("source eq \"a.pdf\"");
    }

    @Test
    void retrievalPreErrorsAreNotHidden() {
        when(retrievalPre.search(any(), anyInt(), anyList(), any()))
                .thenThrow(new RetrievalPreUnavailableException("retrieval-pre is not reachable"));

        assertThatThrownBy(() -> service.search(new RerankQuery("q", 5, 20, List.of(), null, true)))
                .isInstanceOf(RetrievalPreUnavailableException.class);
    }

    @Test
    void kMustNotExceedN() {
        assertThatThrownBy(() -> new RerankQuery("q", 6, 5, List.of(), null, true))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
