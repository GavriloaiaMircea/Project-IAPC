package com.edupulse.retrievalpost.rerank;

import com.edupulse.retrievalpost.candidates.Candidate;
import com.edupulse.retrievalpost.candidates.CandidateList;
import com.edupulse.retrievalpost.candidates.RetrievalPreClient;
import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.support.LogText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;

/**
 * S4T1: takes a wider top-N from retrieval-pre and reorders it with the cross-encoder, keeping
 * the best k.
 * <p>
 * If the reranker fails (down, timeout, invalid answer) the request still succeeds: the original
 * vector order is kept, cut to k, with {@code reranked: false} and the reason in
 * {@code rerankError}, and a WARN is logged. Errors of retrieval-pre are not handled here: without
 * candidates there is nothing to return.
 */
@Service
public class RerankService {

    private static final Logger log = LoggerFactory.getLogger(RerankService.class);

    private final RetrievalPreClient retrievalPre;
    private final RerankerClient reranker;
    private final RerankProperties properties;

    public RerankService(RetrievalPreClient retrievalPre, RerankerClient reranker, RerankProperties properties) {
        this.retrievalPre = retrievalPre;
        this.reranker = reranker;
        this.properties = properties;
    }

    public RerankResult search(RerankQuery request) {
        long start = System.nanoTime();
        CandidateList candidates = retrievalPre.search(request.query(), request.n(), request.filters(), request.match());
        long searchMs = millisSince(start);
        List<Candidate> pool = candidates.results();

        List<RankedChunk> results;
        boolean reranked = false;
        String rerankError = null;
        Long rerankMs = null;
        if (!request.rerank() || pool.isEmpty()) {
            results = originalOrder(pool, request.k());
        } else {
            long rerankStart = System.nanoTime();
            try {
                double[] scores = reranker.rerank(candidates.query(), pool.stream().map(Candidate::content).toList());
                results = rerankedOrder(pool, scores, request.k());
                reranked = true;
            } catch (RuntimeException e) {
                // RerankerException carries a short reason; anything else is unexpected but must
                // not fail the search either
                rerankError = e instanceof RerankerException
                        ? e.getMessage()
                        : "unexpected reranker error (" + LogText.reason(e) + ")";
                results = originalOrder(pool, request.k());
                log.warn("Reranker failed for q=\"{}\", keeping the original order: {}",
                        LogText.of(candidates.query()), rerankError);
            }
            rerankMs = millisSince(rerankStart);
        }
        long totalMs = millisSince(start);

        log.info("Rerank search q=\"{}\" n={} k={} filter={} rerank={} reranked={} -> {} candidate(s), {} result(s); "
                        + "search {} ms, rerank {} ms, total {} ms",
                LogText.of(candidates.query()), request.n(), request.k(),
                candidates.filter() == null ? "none" : candidates.filter(), request.rerank(), reranked, pool.size(),
                results.size(), searchMs, rerankMs == null ? "-" : rerankMs, totalMs);
        return new RerankResult(candidates.query(), candidates.originalQuery(), candidates.filter(), request.k(),
                request.n(), request.rerank(), reranked, rerankError, request.rerank() ? properties.model() : null,
                pool.size(), results.size(), new RerankResult.Latency(searchMs, rerankMs, totalMs), results);
    }

    /** Vector order, cut to k. */
    static List<RankedChunk> originalOrder(List<Candidate> pool, int k) {
        return IntStream.range(0, Math.min(k, pool.size()))
                .mapToObj(i -> RankedChunk.of(i + 1, i + 1, pool.get(i), null))
                .toList();
    }

    /** Highest reranker score first; equal scores keep their vector order. Cut to k. */
    static List<RankedChunk> rerankedOrder(List<Candidate> pool, double[] scores, int k) {
        List<Integer> order = new ArrayList<>(IntStream.range(0, pool.size()).boxed().toList());
        order.sort(Comparator.comparingDouble((Integer i) -> scores[i]).reversed());
        List<RankedChunk> ranked = new ArrayList<>();
        for (int position = 0; position < Math.min(k, order.size()); position++) {
            int index = order.get(position);
            ranked.add(RankedChunk.of(position + 1, index + 1, pool.get(index), scores[index]));
        }
        return List.copyOf(ranked);
    }

    private static long millisSince(long startNanos) {
        return Math.round((System.nanoTime() - startNanos) / 1_000_000.0);
    }
}
