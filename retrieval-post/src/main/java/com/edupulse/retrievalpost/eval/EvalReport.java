package com.edupulse.retrievalpost.eval;

import com.edupulse.retrievalpost.rerank.RerankerClient.RerankerInfo;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;
import java.util.Map;

/**
 * Result of {@code POST /eval}: the same golden-set questions searched without and with reranking.
 *
 * @param goldenSet          location of the golden set
 * @param questions          number of questions
 * @param n                  candidates taken from retrieval-pre for every question
 * @param reranker           model id, revision and TEI version reported by the reranker, when reachable
 * @param candidateRecall    share of questions with a relevant chunk anywhere in the top-N: the best
 *                           recall any reordering of the candidates can reach
 * @param rerankFailures     questions where the reranker failed and the original order was used
 * @param withoutRerank      vector order (retrieval-pre)
 * @param withRerank         cross-encoder order
 * @param byType             MRR and recall at the largest cutoff per question type (direct, paraphrased)
 * @param markdown           the summary table, ready for the README
 * @param details            per question: rank of the first relevant chunk (1..N, {@code null} if none) in both orders
 */
public record EvalReport(
        String goldenSet,
        int questions,
        int n,
        @JsonInclude(JsonInclude.Include.NON_NULL) RerankerInfo reranker,
        double candidateRecall,
        int rerankFailures,
        Variant withoutRerank,
        Variant withRerank,
        Map<String, TypeSummary> byType,
        List<String> markdown,
        List<QuestionResult> details) {

    /**
     * @param metrics   MRR and recall per cutoff
     * @param latencyMs latency of the whole request (search, plus reranking when used)
     * @param rerankMs  latency of the reranker call alone, only for the reranked variant
     */
    public record Variant(List<CutoffMetrics> metrics, Percentiles latencyMs,
                          @JsonInclude(JsonInclude.Include.NON_NULL) Percentiles rerankMs) {
    }

    public record CutoffMetrics(int k, double mrr, double recall) {
    }

    public record Percentiles(long p50, long p95) {
    }

    public record TypeSummary(int questions, int k, double mrrWithout, double mrrWith, double recallWithout,
                              double recallWith) {
    }

    public record QuestionResult(String id, String type, String question, Integer rankWithout, Integer rankWith,
                                 boolean reranked, long msWithout, long msWith) {
    }
}
