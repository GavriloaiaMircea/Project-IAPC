package com.edupulse.retrievalpost.rerank;

import com.edupulse.retrievalpost.support.FakeHttpServer;
import com.edupulse.retrievalpost.support.TestProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RerankerClientTest {

    private static final List<String> TEXTS = List.of("first", "second", "third");

    private FakeHttpServer tei;

    @BeforeEach
    void setUp() {
        tei = new FakeHttpServer();
    }

    @AfterEach
    void tearDown() {
        tei.close();
    }

    private RerankerClient client(String url, Duration timeout) {
        return new RerankerClient(RestClient.builder(), TestProperties.rerank("http://127.0.0.1:1", url, timeout));
    }

    private RerankerClient client() {
        return client(tei.baseUrl(), Duration.ofSeconds(2));
    }

    @Test
    void returnsTheScoresInTheOrderOfTheTexts() {
        // TEI sorts by score; the client maps them back by index
        tei.json("/rerank", 200, """
                [{"index":2,"score":0.97},{"index":0,"score":0.41},{"index":1,"score":0.003}]
                """);

        double[] scores = client().rerank("which one", TEXTS);

        assertThat(scores).containsExactly(0.41, 0.003, 0.97);
    }

    @Test
    void sendsQueryTextsAndNormalizedScores() {
        tei.json("/rerank", 200, "[{\"index\":0,\"score\":0.5},{\"index\":1,\"score\":0.4},{\"index\":2,\"score\":0.3}]");

        client().rerank("which one", TEXTS);

        FakeHttpServer.Request request = tei.requests().getFirst();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri().getPath()).isEqualTo("/rerank");
        JsonNode body = JsonMapper.builder().build().readTree(request.body());
        assertThat(body.get("query").asString()).isEqualTo("which one");
        assertThat(body.get("texts").size()).isEqualTo(3);
        assertThat(body.get("texts").get(2).asString()).isEqualTo("third");
        assertThat(body.get("raw_scores").asBoolean()).isFalse();
        assertThat(body.get("truncate").asBoolean()).isTrue();
    }

    @Test
    void connectionRefusedIsAShortReason() {
        String url = FakeHttpServer.closedPortUrl();

        assertThatThrownBy(() -> client(url, Duration.ofSeconds(2)).rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker is not reachable at " + url + " (connection refused)");
    }

    @Test
    void aSlowRerankerTimesOut() {
        tei.respond("/rerank", 200, "application/json", "[]", Duration.ofSeconds(2));

        long start = System.nanoTime();
        assertThatThrownBy(() -> client(tei.baseUrl(), Duration.ofMillis(300)).rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker timed out after 300 ms");
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(1500);
    }

    @Test
    void anHttpErrorIsReported() {
        tei.json("/rerank", 413, "{\"error\":\"batch size 40 > maximum allowed batch size 32\",\"error_type\":\"Validation\"}");

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessageContaining("HTTP 413")
                .hasMessageContaining("maximum allowed batch size");
    }

    @Test
    void aBodyThatIsNotJsonIsInvalid() {
        tei.respond("/rerank", 200, "application/json", "<html>gateway</html>", Duration.ZERO);

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessageContaining("invalid response");
    }

    @Test
    void tooFewScoresAreInvalid() {
        tei.json("/rerank", 200, "[{\"index\":0,\"score\":0.5}]");

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker returned 1 scores for 3 texts");
    }

    @Test
    void anIndexOutOfRangeIsInvalid() {
        tei.json("/rerank", 200, "[{\"index\":0,\"score\":0.5},{\"index\":1,\"score\":0.4},{\"index\":7,\"score\":0.3}]");

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker returned index 7 for 3 texts");
    }

    @Test
    void aDuplicateIndexIsInvalid() {
        tei.json("/rerank", 200, "[{\"index\":0,\"score\":0.5},{\"index\":0,\"score\":0.4},{\"index\":2,\"score\":0.3}]");

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker returned index 0 twice");
    }

    @Test
    void aMissingScoreIsInvalid() {
        tei.json("/rerank", 200, "[{\"index\":0},{\"index\":1,\"score\":0.4},{\"index\":2,\"score\":0.3}]");

        assertThatThrownBy(() -> client().rerank("q", TEXTS))
                .isInstanceOf(RerankerException.class)
                .hasMessage("reranker returned an item without index or score");
    }

    @Test
    void readsTheModelInfo() {
        tei.json("/info", 200, """
                {"model_id":"BAAI/bge-reranker-base","model_sha":"2cfc18c9415c912f9d8155881c133215df768a70",
                 "model_dtype":"float32","version":"1.9.4","max_input_length":512}
                """);

        RerankerClient.RerankerInfo info = client().info();

        assertThat(info.modelId()).isEqualTo("BAAI/bge-reranker-base");
        assertThat(info.modelSha()).isEqualTo("2cfc18c9415c912f9d8155881c133215df768a70");
        assertThat(info.version()).isEqualTo("1.9.4");
    }
}
