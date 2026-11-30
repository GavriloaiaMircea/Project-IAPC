package com.edupulse.retrievalpost;

import com.edupulse.retrievalpost.config.EvalProperties;
import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.eval.GoldenSetLoader;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The application starts without retrieval-pre or the reranker running (both are only called per
 * request), binds its settings and finds the committed golden set. The values that a local
 * {@code .env} could change are fixed here.
 */
@SpringBootTest(properties = {"app.rerank.retrieval-pre-url=http://localhost:8083",
        "app.rerank.reranker-url=http://localhost:8090", "app.rerank.default-top-k=5",
        "app.rerank.default-candidates=20", "app.rerank.max-candidates=20", "app.rerank.reranker-timeout=5s"})
class RetrievalPostApplicationTest {

    @Autowired
    private RerankProperties rerank;

    @Autowired
    private EvalProperties eval;

    @Autowired
    private GoldenSetLoader loader;

    @Test
    void bindsTheDefaults() {
        assertThat(rerank.retrievalPreUrl()).isEqualTo("http://localhost:8083");
        assertThat(rerank.rerankerUrl()).isEqualTo("http://localhost:8090");
        assertThat(rerank.defaultTopK()).isEqualTo(5);
        assertThat(rerank.defaultCandidates()).isEqualTo(20);
        assertThat(rerank.maxCandidates()).isEqualTo(20);
        assertThat(rerank.rerankerTimeout()).isEqualTo(Duration.ofSeconds(5));
        assertThat(eval.cutoffs()).containsExactly(3, 5);
    }

    @Test
    void loadsTheCommittedGoldenSet() {
        assertThat(loader.load().questions()).hasSizeBetween(20, 30);
    }
}
