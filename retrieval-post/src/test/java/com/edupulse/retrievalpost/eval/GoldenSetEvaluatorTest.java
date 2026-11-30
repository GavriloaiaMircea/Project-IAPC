package com.edupulse.retrievalpost.eval;

import com.edupulse.retrievalpost.candidates.Candidate;
import com.edupulse.retrievalpost.candidates.CandidateList;
import com.edupulse.retrievalpost.candidates.RetrievalPreClient;
import com.edupulse.retrievalpost.config.EvalProperties;
import com.edupulse.retrievalpost.eval.EvalReport.CutoffMetrics;
import com.edupulse.retrievalpost.rerank.RerankService;
import com.edupulse.retrievalpost.rerank.RerankerClient;
import com.edupulse.retrievalpost.rerank.RerankerException;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Two questions, cutoffs 1 and 3, metrics computed by hand. The real {@link RerankService} runs
 * with mocked retrieval-pre and reranker clients.
 * <ul>
 *   <li>Q1: vector order puts the answer 3rd, the reranker 1st.</li>
 *   <li>Q2: vector order puts the answer 1st, the reranker 2nd.</li>
 * </ul>
 */
class GoldenSetEvaluatorTest {

    private static final GoldenSet SET = new GoldenSet("test", List.of(
            new GoldenSet.Question("q1", "paraphrased", "Q1", List.of(new GoldenSet.Criterion("a.pdf", "answer one"))),
            new GoldenSet.Question("q2", "direct", "Q2", List.of(new GoldenSet.Criterion("b.pdf", "answer two")))));

    private RetrievalPreClient retrievalPre;
    private RerankerClient reranker;
    private GoldenSetEvaluator evaluator;

    @BeforeEach
    void setUp() {
        retrievalPre = mock(RetrievalPreClient.class);
        reranker = mock(RerankerClient.class);
        when(retrievalPre.search(eq("Q1"), anyInt(), anyList(), any())).thenReturn(candidates("Q1",
                chunk("x.pdf", "noise"), chunk("a.pdf", "other text"), chunk("a.pdf", "This is ANSWER one.")));
        when(retrievalPre.search(eq("Q2"), anyInt(), anyList(), any())).thenReturn(candidates("Q2",
                chunk("b.pdf", "answer two"), chunk("x.pdf", "noise"), chunk("y.pdf", "more noise")));
        when(reranker.rerank(eq("Q1"), anyList())).thenReturn(new double[]{0.1, 0.2, 0.9});
        when(reranker.rerank(eq("Q2"), anyList())).thenReturn(new double[]{0.5, 0.8, 0.1});
        when(reranker.info()).thenReturn(new RerankerClient.RerankerInfo("BAAI/bge-reranker-base", "2cfc18c", "1.9.4"));
        RerankService service = new RerankService(retrievalPre, reranker, TestProperties.rerank("http://pre", "http://tei"));
        evaluator = new GoldenSetEvaluator(service, reranker,
                new EvalProperties("classpath:eval/golden-set.json", List.of(3, 1)));
    }

    private static Candidate chunk(String source, String content) {
        return new Candidate(content, 0.5, "doc", source, 1, 0, null);
    }

    private static CandidateList candidates(String query, Candidate... chunks) {
        return new CandidateList(query, null, null, List.of(chunks));
    }

    @Test
    void computesMrrAndRecallForBothOrders() {
        EvalReport report = evaluator.evaluate(SET, 3);

        assertThat(report.questions()).isEqualTo(2);
        assertThat(report.n()).isEqualTo(3);
        // vector order: ranks 3 and 1 -> MRR@1 = (0 + 1)/2, MRR@3 = (1/3 + 1)/2
        assertThat(report.withoutRerank().metrics()).containsExactly(
                new CutoffMetrics(1, 0.5, 0.5), new CutoffMetrics(3, 0.667, 1.0));
        // reranked: ranks 1 and 2 -> MRR@1 = (1 + 0)/2, MRR@3 = (1 + 1/2)/2
        assertThat(report.withRerank().metrics()).containsExactly(
                new CutoffMetrics(1, 0.5, 0.5), new CutoffMetrics(3, 0.75, 1.0));
        assertThat(report.details()).extracting(EvalReport.QuestionResult::rankWithout).containsExactly(3, 1);
        assertThat(report.details()).extracting(EvalReport.QuestionResult::rankWith).containsExactly(1, 2);
        assertThat(report.candidateRecall()).isEqualTo(1.0);
        assertThat(report.rerankFailures()).isZero();
        assertThat(report.reranker().modelId()).isEqualTo("BAAI/bge-reranker-base");
        assertThat(report.withRerank().rerankMs()).isNotNull();
        assertThat(report.withoutRerank().rerankMs()).isNull();
        assertThat(report.byType()).containsOnlyKeys("paraphrased", "direct");
        assertThat(report.byType().get("paraphrased").mrrWith()).isEqualTo(1.0);
        assertThat(report.byType().get("paraphrased").mrrWithout()).isEqualTo(0.333);
        assertThat(report.markdown().getFirst()).isEqualTo(
                "| Variant (N=3) | MRR@1 | recall@1 | MRR@3 | recall@3 | p50 ms | p95 ms |");
        assertThat(report.markdown().get(3)).startsWith("| reranked (BAAI/bge-reranker-base) | 0.500 | 0.500 | 0.750 | 1.000 |");
    }

    @Test
    void countsRerankerFailuresAndUsesTheOriginalOrderForThem() {
        when(reranker.rerank(eq("Q2"), anyList())).thenThrow(new RerankerException("reranker timed out after 5000 ms"));

        EvalReport report = evaluator.evaluate(SET, 3);

        assertThat(report.rerankFailures()).isEqualTo(1);
        assertThat(report.details().get(1).reranked()).isFalse();
        assertThat(report.details().get(1).rankWith()).isEqualTo(1);
        assertThat(report.markdown().getLast()).contains("reranker failures: 1");
    }

    @Test
    void aQuestionWithoutRelevantCandidateCountsAsZero() {
        when(retrievalPre.search(eq("Q2"), anyInt(), anyList(), any())).thenReturn(candidates("Q2",
                chunk("x.pdf", "noise"), chunk("y.pdf", "noise"), chunk("z.pdf", "noise")));

        EvalReport report = evaluator.evaluate(SET, 3);

        assertThat(report.candidateRecall()).isEqualTo(0.5);
        assertThat(report.details().get(1).rankWithout()).isNull();
        assertThat(report.withRerank().metrics().getLast()).isEqualTo(new CutoffMetrics(3, 0.5, 0.5));
    }

    @Test
    void worksWithoutRerankerInfo() {
        when(reranker.info()).thenThrow(new RerankerException("reranker info unavailable"));

        EvalReport report = evaluator.evaluate(SET, 3);

        assertThat(report.reranker()).isNull();
        assertThat(report.markdown().get(3)).startsWith("| reranked |");
    }
}
