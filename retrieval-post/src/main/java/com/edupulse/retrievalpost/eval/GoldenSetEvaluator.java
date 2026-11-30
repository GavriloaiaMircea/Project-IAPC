package com.edupulse.retrievalpost.eval;

import com.edupulse.retrievalpost.config.EvalProperties;
import com.edupulse.retrievalpost.eval.EvalReport.CutoffMetrics;
import com.edupulse.retrievalpost.eval.EvalReport.Percentiles;
import com.edupulse.retrievalpost.eval.EvalReport.QuestionResult;
import com.edupulse.retrievalpost.eval.EvalReport.TypeSummary;
import com.edupulse.retrievalpost.eval.EvalReport.Variant;
import com.edupulse.retrievalpost.rerank.RankedChunk;
import com.edupulse.retrievalpost.rerank.RerankQuery;
import com.edupulse.retrievalpost.rerank.RerankResult;
import com.edupulse.retrievalpost.rerank.RerankService;
import com.edupulse.retrievalpost.rerank.RerankerClient;
import com.edupulse.retrievalpost.rerank.RerankerClient.RerankerInfo;
import com.edupulse.retrievalpost.rerank.RerankerException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Runs the golden set against the running services, once in vector order ({@code rerank=false})
 * and once reranked, through the same {@link RerankService} as {@code GET /search}.
 * <p>
 * Every question is searched with {@code k = n}, so the full order of the N candidates is known;
 * MRR@k and recall@k for each cutoff are computed from it. One warm-up request per variant is
 * made first and not counted, so the latency does not include the first, slower model calls.
 */
@Service
public class GoldenSetEvaluator {

    private static final Logger log = LoggerFactory.getLogger(GoldenSetEvaluator.class);

    private final RerankService rerankService;
    private final RerankerClient rerankerClient;
    private final EvalProperties properties;

    public GoldenSetEvaluator(RerankService rerankService, RerankerClient rerankerClient, EvalProperties properties) {
        this.rerankService = rerankService;
        this.rerankerClient = rerankerClient;
        this.properties = properties;
    }

    public EvalReport evaluate(GoldenSet goldenSet, int n) {
        List<Integer> cutoffs = properties.cutoffs();
        RerankerInfo info = rerankerInfo();
        log.info("Evaluation started: {} questions, n={}, cutoffs={}, reranker={}", goldenSet.questions().size(), n,
                cutoffs, info == null ? "unavailable" : info.modelId() + "@" + info.modelSha());

        String warmUp = goldenSet.questions().getFirst().question();
        rerankService.search(new RerankQuery(warmUp, n, n, List.of(), null, false));
        rerankService.search(new RerankQuery(warmUp, n, n, List.of(), null, true));

        List<QuestionResult> details = new ArrayList<>();
        List<Long> latencyWithout = new ArrayList<>();
        List<Long> latencyWith = new ArrayList<>();
        List<Long> rerankLatency = new ArrayList<>();
        int failures = 0;
        int inCandidates = 0;
        for (GoldenSet.Question question : goldenSet.questions()) {
            RerankResult without = rerankService.search(new RerankQuery(question.question(), n, n, List.of(), null, false));
            RerankResult with = rerankService.search(new RerankQuery(question.question(), n, n, List.of(), null, true));
            Integer rankWithout = firstRelevant(question, without);
            Integer rankWith = firstRelevant(question, with);
            if (rankWithout != null) {
                inCandidates++;
            }
            if (!with.reranked()) {
                failures++;
            }
            latencyWithout.add(without.latencyMs().total());
            latencyWith.add(with.latencyMs().total());
            if (with.latencyMs().rerank() != null) {
                rerankLatency.add(with.latencyMs().rerank());
            }
            details.add(new QuestionResult(question.id(), question.type(), question.question(), rankWithout, rankWith,
                    with.reranked(), without.latencyMs().total(), with.latencyMs().total()));
        }

        Variant withoutRerank = new Variant(metrics(details, QuestionResult::rankWithout, cutoffs),
                percentiles(latencyWithout), null);
        Variant withRerank = new Variant(metrics(details, QuestionResult::rankWith, cutoffs),
                percentiles(latencyWith), rerankLatency.isEmpty() ? null : percentiles(rerankLatency));
        double candidateRecall = round((double) inCandidates / details.size());
        Map<String, TypeSummary> byType = byType(details, cutoffs.getLast());
        List<String> markdown = markdown(withoutRerank, withRerank, cutoffs, info, n, details.size(), inCandidates,
                failures);

        log.info("Evaluation finished: n={} without rerank {} | with rerank {} | relevant in top-N {}/{} | "
                        + "reranker failures {}", n, withoutRerank.metrics(), withRerank.metrics(), inCandidates,
                details.size(), failures);
        return new EvalReport(properties.goldenSet(), details.size(), n, info, candidateRecall, failures, withoutRerank,
                withRerank, byType, markdown, details);
    }

    private RerankerInfo rerankerInfo() {
        try {
            return rerankerClient.info();
        } catch (RerankerException e) {
            log.warn("Evaluation: {}", e.getMessage());
            return null;
        }
    }

    static Integer firstRelevant(GoldenSet.Question question, RerankResult result) {
        List<Boolean> relevance = result.results().stream()
                .map((RankedChunk chunk) -> question.isRelevant(chunk.source(), chunk.content()))
                .toList();
        return RankingMetrics.firstRelevantRank(relevance);
    }

    static List<CutoffMetrics> metrics(List<QuestionResult> details, Function<QuestionResult, Integer> rank,
                                       List<Integer> cutoffs) {
        List<Integer> ranks = details.stream().map(rank).toList();
        return cutoffs.stream()
                .map(k -> new CutoffMetrics(k, round(RankingMetrics.meanReciprocalRank(ranks, k)),
                        round(RankingMetrics.recall(ranks, k))))
                .toList();
    }

    private static Percentiles percentiles(List<Long> values) {
        return new Percentiles(RankingMetrics.percentile(values, 50), RankingMetrics.percentile(values, 95));
    }

    private static Map<String, TypeSummary> byType(List<QuestionResult> details, int k) {
        Map<String, List<QuestionResult>> groups = details.stream()
                .collect(Collectors.groupingBy(QuestionResult::type, LinkedHashMap::new, Collectors.toList()));
        Map<String, TypeSummary> summary = new LinkedHashMap<>();
        groups.forEach((type, questions) -> {
            List<Integer> without = questions.stream().map(QuestionResult::rankWithout).toList();
            List<Integer> with = questions.stream().map(QuestionResult::rankWith).toList();
            summary.put(type, new TypeSummary(questions.size(), k,
                    round(RankingMetrics.meanReciprocalRank(without, k)), round(RankingMetrics.meanReciprocalRank(with, k)),
                    round(RankingMetrics.recall(without, k)), round(RankingMetrics.recall(with, k))));
        });
        return summary;
    }

    private static List<String> markdown(Variant without, Variant with, List<Integer> cutoffs, RerankerInfo info,
                                         int n, int questions, int inCandidates, int failures) {
        StringBuilder header = new StringBuilder("| Variant (N=" + n + ") |");
        StringBuilder rule = new StringBuilder("|---------|");
        for (int k : cutoffs) {
            header.append(" MRR@").append(k).append(" | recall@").append(k).append(" |");
            rule.append("------:|------:|");
        }
        header.append(" p50 ms | p95 ms |");
        rule.append("------:|------:|");
        String model = info == null ? "reranked" : "reranked (" + info.modelId() + ")";
        List<String> lines = new ArrayList<>(List.of(header.toString(), rule.toString(),
                row("vector order (no rerank)", without), row(model, with)));
        lines.add("");
        lines.add(String.format(Locale.ROOT, "%d questions; a relevant chunk is in the top-%d for %d of them; "
                + "reranker failures: %d; reranker alone p50 %s ms, p95 %s ms", questions, n, inCandidates, failures,
                with.rerankMs() == null ? "-" : with.rerankMs().p50(),
                with.rerankMs() == null ? "-" : with.rerankMs().p95()));
        return lines;
    }

    private static String row(String name, Variant variant) {
        StringBuilder row = new StringBuilder("| ").append(name).append(" |");
        for (CutoffMetrics metrics : variant.metrics()) {
            row.append(String.format(Locale.ROOT, " %.3f | %.3f |", metrics.mrr(), metrics.recall()));
        }
        row.append(' ').append(variant.latencyMs().p50()).append(" | ").append(variant.latencyMs().p95()).append(" |");
        return row.toString();
    }

    private static double round(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }
}
