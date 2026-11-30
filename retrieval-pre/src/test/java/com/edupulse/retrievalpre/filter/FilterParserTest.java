package com.edupulse.retrievalpre.filter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

class FilterParserTest {

    @Test
    void noFilterParametersGiveANullFilter() {
        assertThat(FilterParser.parse(List.of(), null)).isNull();
        assertThat(FilterParser.parse(null, null)).isNull();
        assertThat(FilterParser.parse(List.of(), "any")).isNull();
    }

    @Test
    void parsesASimpleEquality() {
        SearchFilter filter = FilterParser.parse(List.of("source:eq:retention-schedule-table.pdf"), null);

        assertThat(filter.match()).isEqualTo(MatchMode.ALL);
        assertThat(filter.conditions()).containsExactly(
                FieldCondition.of(FilterField.SOURCE, FilterOperator.EQ, "retention-schedule-table.pdf"));
    }

    @Test
    void joinsSeveralFiltersWithAndByDefault() {
        SearchFilter filter = FilterParser.parse(List.of("source:eq:a.pdf", "page:gte:2"), null);

        assertThat(filter.match()).isEqualTo(MatchMode.ALL);
        assertThat(filter).hasToString("source eq \"a.pdf\" AND page gte 2");
    }

    @Test
    void joinsFiltersWithOrWhenMatchIsAny() {
        SearchFilter filter = FilterParser.parse(List.of("source:eq:a.pdf", "source:eq:b.pdf"), "any");

        assertThat(filter.match()).isEqualTo(MatchMode.ANY);
        assertThat(filter).hasToString("source eq \"a.pdf\" OR source eq \"b.pdf\"");
    }

    @Test
    void parsesAnInList() {
        SearchFilter filter = FilterParser.parse(List.of("source:in:a.pdf,b.pdf,c.pdf"), null);

        FieldCondition condition = filter.conditions().getFirst();
        assertThat(condition.operator()).isEqualTo(FilterOperator.IN);
        assertThat(condition.values()).containsExactly("a.pdf", "b.pdf", "c.pdf");
    }

    @Test
    void parsesANumericRangeIntoIntegers() {
        SearchFilter filter = FilterParser.parse(List.of("page:gte:1", "page:lte:2"), "all");

        assertThat(filter.conditions()).extracting(FieldCondition::value).containsExactly(1, 2);
        assertThat(filter).hasToString("page gte 1 AND page lte 2");
    }

    @Test
    void onlyTheFirstTwoColonsSeparateTheParts() {
        SearchFilter filter = FilterParser.parse(List.of("source_url:eq:https://www.gov.uk/data-protection"), null);

        assertThat(filter.conditions().getFirst().value()).isEqualTo("https://www.gov.uk/data-protection");
    }

    @Test
    void acceptsAUrlWithParenthesesAndAComma() {
        SearchFilter filter = FilterParser.parse(List.of(
                "source_url:eq:https://en.wikipedia.org/wiki/Python_(programming_language)",
                "source_url:eq:https://example.org/list?ids=1,2"), "any");

        assertThat(filter.conditions()).extracting(FieldCondition::value).containsExactly(
                "https://en.wikipedia.org/wiki/Python_(programming_language)", "https://example.org/list?ids=1,2");
    }

    @Test
    void inSplitsAUrlListAtCommas() {
        SearchFilter filter = FilterParser.parse(
                List.of("source_url:in:https://a.org/x_(1),https://b.org/y"), null);

        assertThat(filter.conditions().getFirst().values()).containsExactly("https://a.org/x_(1)", "https://b.org/y");
    }

    @Test
    void rejectsAnUnknownFieldAndListsTheAllowedOnes() {
        InvalidFilterException e = reject(List.of("author:eq:smith"), null);

        assertThat(e.getErrors()).singleElement().asString()
                .contains("unknown field 'author'")
                .contains("doc_id, version, source, page, chunk_index, checksum, source_url");
    }

    @Test
    void rejectsAnUnknownOperator() {
        InvalidFilterException e = reject(List.of("source:like:a%"), null);

        assertThat(e.getErrors()).singleElement().asString().contains("unknown operator 'like'");
    }

    @Test
    void rejectsARangeOperatorOnAStringField() {
        InvalidFilterException e = reject(List.of("source:gt:a.pdf"), null);

        assertThat(e.getErrors()).singleElement().asString()
                .contains("operator 'gt' is not allowed for string field 'source'; allowed: eq, ne, in");
    }

    @ParameterizedTest
    @ValueSource(strings = {"page:gte:two", "page:eq:1.5", "page:lt:-1", "chunk_index:eq:99999999999"})
    void rejectsInvalidNumbers(String raw) {
        InvalidFilterException e = reject(List.of(raw), null);

        assertThat(e.getErrors()).singleElement().asString().contains("must be a whole number");
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "source:eq", "source:eq:", ":eq:a.pdf", "source::a.pdf", "a.pdf"})
    void rejectsMalformedFilters(String raw) {
        InvalidFilterException e = reject(List.of(raw), null);

        assertThat(e.getErrors()).singleElement().asString().contains("expected <field>:<operator>:<value>");
    }

    @Test
    void rejectsAnEmptyFilter() {
        assertThat(reject(List.of(""), null).getErrors()).singleElement().asString().contains("empty filter");
    }

    @Test
    void namesAreCaseSensitive() {
        assertThat(reject(List.of("SOURCE:eq:a.pdf"), null).getErrors()).hasSize(1);
        assertThat(reject(List.of("source:EQ:a.pdf"), null).getErrors()).hasSize(1);
    }

    @Test
    void rejectsTooManyFilters() {
        List<String> filters = Collections.nCopies(FilterParser.MAX_FILTERS + 1, "page:gte:1");

        assertThat(reject(filters, null).getErrors()).singleElement().asString()
                .isEqualTo("at most 10 filters are allowed, got 11");
    }

    @Test
    void rejectsTooManyInValues() {
        String values = IntStream.rangeClosed(0, FilterParser.MAX_IN_VALUES).mapToObj(Integer::toString)
                .collect(Collectors.joining(","));

        assertThat(reject(List.of("page:in:" + values), null).getErrors()).singleElement().asString()
                .contains("'in' accepts at most 20 values, got 21");
    }

    @Test
    void rejectsAnEmptyItemInAnInList() {
        assertThat(reject(List.of("source:in:a.pdf,,b.pdf"), null).getErrors()).singleElement().asString()
                .contains("empty value for 'source'");
    }

    @Test
    void rejectsAnUnknownMatchMode() {
        assertThat(reject(List.of("page:eq:1"), "either").getErrors()).singleElement().asString()
                .isEqualTo("match must be 'all' or 'any', got 'either'");
    }

    @Test
    void rejectsAFilterThatIsTooLong() {
        String raw = "source:eq:" + "a".repeat(FilterParser.MAX_FILTER_LENGTH);

        assertThat(reject(List.of(raw), null).getErrors()).singleElement().asString().contains("longer than 2000");
    }

    @Test
    void reportsEveryProblemAtOnce() {
        InvalidFilterException e = reject(List.of("author:eq:x", "page:gte:two", "source:eq:ok.pdf"), "maybe");

        assertThat(e.getErrors()).hasSize(3);
        assertThat(e.getRejected()).contains("author:eq:x", "match=maybe");
    }

    @Test
    void neverReturnsAFilterWhenSomeConditionIsInvalid() {
        assertThatThrownBy(() -> FilterParser.parse(List.of("source:eq:a.pdf", "page:gt:x"), null))
                .isInstanceOf(InvalidFilterException.class);
    }

    /**
     * Attempts to break out of the JSON path string literal ({@code "}), the SQL string literal
     * ({@code '}), or to add JSON path / SQL syntax. None can pass the whitelist.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "source:eq:x\" || $.page > 0 || $.source == \"y",
            "source:eq:a.pdf' OR '1'='1",
            "source:eq:a.pdf'::jsonpath; DROP TABLE vector_store; --",
            "source:eq:a\\\" || true",
            "source:ne:a.pdf\n|| $.page >= 0",
            "doc_id:eq:doc-de603175208b06a9\" || \"\" == \"",
            "source:in:a.pdf,b.pdf\" || $.x == \"",
            "source_url:eq:https://x.org/\" || $.page > 0 || \"",
            "source_url:eq:https://x.org/(a)'||'1'='1",
            "source_url:eq:https://x.org/a)\\\"||(\"",
            "source_url:eq:https://x.org/a;DROP\tTABLE",
            "source:eq:host:8080\" || \"\" == \"",
            "page:eq:1 || $.page > 0",
            "page:eq:1) OR (1=1"
    })
    void rejectsInjectionAttempts(String raw) {
        InvalidFilterException e = reject(List.of(raw), null);

        assertThat(e.getErrors()).isNotEmpty();
    }

    private static InvalidFilterException reject(List<String> filters, String match) {
        InvalidFilterException e = catchThrowableOfType(InvalidFilterException.class,
                () -> FilterParser.parse(filters, match));
        assertThat(e).as("expected the filter to be rejected").isNotNull();
        return e;
    }
}
