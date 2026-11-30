package com.edupulse.retrievalpost.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Questions with their relevance criteria ({@code eval/golden-set.json}).
 * <p>
 * Relevance is marked by source and a phrase of the answer, never by {@code chunk_index}, so the
 * set stays valid when the chunk size changes: a chunk is relevant when it matches any criterion
 * of its question.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record GoldenSet(String description, List<Question> questions) {

    public GoldenSet {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("golden set: no questions");
        }
        questions = List.copyOf(questions);
        Set<String> ids = new HashSet<>();
        for (Question question : questions) {
            if (!ids.add(question.id())) {
                throw new IllegalArgumentException("golden set: duplicate id " + question.id());
            }
        }
    }

    /**
     * @param id       unique id, e.g. {@code q07}
     * @param type     {@code direct} (uses the document's words) or {@code paraphrased}
     * @param question the question, sent as {@code q}
     * @param relevant criteria; any of them makes a chunk relevant
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Question(String id, String type, String question, List<Criterion> relevant) {

        public Question {
            if (id == null || id.isBlank() || question == null || question.isBlank()) {
                throw new IllegalArgumentException("golden set: every question needs an id and a text");
            }
            if (relevant == null || relevant.isEmpty()) {
                throw new IllegalArgumentException("golden set: question " + id + " has no relevance criterion");
            }
            type = type == null || type.isBlank() ? "unspecified" : type;
            relevant = List.copyOf(relevant);
        }

        /** @return whether a chunk with this source and content answers the question */
        public boolean isRelevant(String source, String content) {
            return relevant.stream().anyMatch(criterion -> criterion.matches(source, content));
        }
    }

    /**
     * @param source   exact {@code source} metadata of the chunk
     * @param contains phrase the chunk content must contain (case and whitespace are ignored)
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Criterion(String source, String contains) {

        public Criterion {
            if (source == null || source.isBlank() || contains == null || contains.isBlank()) {
                throw new IllegalArgumentException("golden set: a criterion needs a source and a phrase");
            }
        }

        public boolean matches(String chunkSource, String content) {
            return source.equals(chunkSource) && content != null && normalize(content).contains(normalize(contains));
        }

        /** Lower case, every run of whitespace (including line breaks from the PDF) as one space. */
        static String normalize(String text) {
            return text.replaceAll("\\s+", " ").strip().toLowerCase(Locale.ROOT);
        }
    }
}
