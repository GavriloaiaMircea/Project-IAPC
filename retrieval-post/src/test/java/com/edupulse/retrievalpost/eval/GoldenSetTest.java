package com.edupulse.retrievalpost.eval;

import com.edupulse.retrievalpost.config.EvalProperties;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoldenSetTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    static GoldenSet committedSet() {
        EvalProperties properties = new EvalProperties("classpath:eval/golden-set.json", List.of(3, 5));
        return new GoldenSetLoader(new DefaultResourceLoader(), JSON, properties).load();
    }

    @Test
    void theCommittedSetHas20To30EnglishQuestionsOfBothTypes() {
        GoldenSet set = committedSet();

        assertThat(set.questions()).hasSizeBetween(20, 30);
        assertThat(set.questions()).extracting(GoldenSet.Question::id).doesNotHaveDuplicates();
        Set<String> types = set.questions().stream().map(GoldenSet.Question::type).collect(Collectors.toSet());
        assertThat(types).containsExactlyInAnyOrder("direct", "paraphrased");
        // English only: no Romanian letters
        assertThat(set.questions()).allSatisfy(question -> assertThat(question.question()).doesNotContainPattern("[ăâîșşțţĂÂÎȘŞȚŢ]"));
    }

    @Test
    void criteriaUseSourcesAndPhrasesNotChunkIndexes() {
        Set<String> sources = committedSet().questions().stream()
                .flatMap(question -> question.relevant().stream())
                .map(GoldenSet.Criterion::source)
                .collect(Collectors.toSet());

        assertThat(sources).isSubsetOf("retention-schedule-table.pdf", "data-protection-policy.pdf",
                "audit-report-two-columns.pdf", "en.wikipedia.org/wiki/Retrieval-augmented_generation",
                "arxiv.org/pdf/2005.11401", "github.com/pgvector/pgvector");
    }

    @Test
    void aCriterionMatchesItsSourceIgnoringCaseAndLineBreaks() {
        GoldenSet.Criterion criterion = new GoldenSet.Criterion("a.pdf", "Exam results 50 years");

        assertThat(criterion.matches("a.pdf", "Record type ... EXAM RESULTS\n50   years Public task")).isTrue();
        assertThat(criterion.matches("b.pdf", "Exam results 50 years")).isFalse();
        assertThat(criterion.matches("a.pdf", "Exam results 10 years")).isFalse();
        assertThat(criterion.matches("a.pdf", null)).isFalse();
    }

    @Test
    void anyCriterionMakesAChunkRelevant() {
        GoldenSet.Question question = new GoldenSet.Question("q1", "paraphrased", "who approves it?", List.of(
                new GoldenSet.Criterion("p.pdf", "approved by the board"),
                new GoldenSet.Criterion("p.pdf", "version is 3.2")));

        assertThat(question.isRelevant("p.pdf", "The current version is 3.2.")).isTrue();
        assertThat(question.isRelevant("p.pdf", "It is approved by the board.")).isTrue();
        assertThat(question.isRelevant("p.pdf", "Unrelated")).isFalse();
    }

    @Test
    void rejectsAnInvalidSet() {
        assertThatThrownBy(() -> JSON.readValue("{\"questions\":[]}", GoldenSet.class))
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> JSON.readValue("""
                {"questions":[{"id":"q1","question":"x?","relevant":[{"source":"a.pdf","contains":"y"}]},
                              {"id":"q1","question":"z?","relevant":[{"source":"a.pdf","contains":"y"}]}]}
                """, GoldenSet.class))
                .hasRootCauseMessage("golden set: duplicate id q1");
        assertThatThrownBy(() -> JSON.readValue("{\"questions\":[{\"id\":\"q1\",\"question\":\"x?\",\"relevant\":[]}]}",
                GoldenSet.class))
                .hasRootCauseMessage("golden set: question q1 has no relevance criterion");
    }
}
