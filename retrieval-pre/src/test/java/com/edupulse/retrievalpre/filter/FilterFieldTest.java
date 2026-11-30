package com.edupulse.retrievalpre.filter;

import com.edupulse.ingestcommon.document.ChunkMetadata;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FilterFieldTest {

    @Test
    void whitelistContainsOnlyStoredMetadataKeys() {
        assertThat(Arrays.stream(FilterField.values()).map(FilterField::key)).containsExactly(
                ChunkMetadata.DOC_ID, ChunkMetadata.VERSION, ChunkMetadata.SOURCE, ChunkMetadata.PAGE,
                ChunkMetadata.CHUNK_INDEX, ChunkMetadata.CHECKSUM, ChunkMetadata.SOURCE_URL);
    }

    @Test
    void stringFieldsAllowOnlyEqualityOperators() {
        assertThat(FilterField.SOURCE.info().operators()).containsExactly("eq", "ne", "in");
        assertThat(FieldType.STRING.allows(FilterOperator.GT)).isFalse();
    }

    @Test
    void numberFieldsAlsoAllowRangeOperators() {
        assertThat(FilterField.PAGE.info().operators()).containsExactly("eq", "ne", "in", "gt", "gte", "lt", "lte");
        assertThat(FilterField.PAGE.info().type()).isEqualTo("number");
    }

    @Test
    void parsesValidValuesToTheirType() {
        assertThat(FilterField.PAGE.parseValue("2")).isEqualTo(2);
        assertThat(FilterField.SOURCE.parseValue("retention-schedule-table.pdf")).isEqualTo("retention-schedule-table.pdf");
        assertThat(FilterField.SOURCE.parseValue("en.wikipedia.org/wiki/Retrieval-augmented_generation"))
                .isEqualTo("en.wikipedia.org/wiki/Retrieval-augmented_generation");
        assertThat(FilterField.SOURCE.parseValue("Regulament școlar (v2).pdf")).isEqualTo("Regulament școlar (v2).pdf");
        assertThat(FilterField.DOC_ID.parseValue("doc-de603175208b06a9")).isEqualTo("doc-de603175208b06a9");
        assertThat(FilterField.SOURCE_URL.parseValue("https://www.gov.uk/data-protection"))
                .isEqualTo("https://www.gov.uk/data-protection");
    }

    @ParameterizedTest
    @ValueSource(strings = {"two", "1.5", "-1", "1e3", "0x10", "1234567890", " 2", ""})
    void rejectsInvalidNumbers(String raw) {
        assertThatThrownBy(() -> FilterField.PAGE.parseValue(raw)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"a\"b", "a'b", "a\\b", "a,b", "a\nb", "a\u0000b", "$.page", "a|b", "a&&b"})
    void rejectsStringsOutsideTheCharacterSet(String raw) {
        assertThatThrownBy(() -> FilterField.SOURCE.parseValue(raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("value for 'source' must be");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://en.wikipedia.org/wiki/Python_(programming_language)",
            "https://example.org/a;b=1?x=1,2&y=*#top",
            "https://user@example.org/!list",
            "http://localhost:8080/docs/guide.pdf"})
    void acceptsUrlsWithParenthesesAndOtherSafeCharacters(String url) {
        assertThat(FilterField.SOURCE_URL.parseValue(url)).isEqualTo(url);
    }

    @Test
    void sourceAcceptsAHostWithPort() {
        assertThat(FilterField.SOURCE.parseValue("localhost:8080/docs/guide.pdf")).isEqualTo("localhost:8080/docs/guide.pdf");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "https://x.org/a\"b", "https://x.org/a'b", "https://x.org/a\\b", "https://x.org/a b",
            "https://x.org/a\tb", "https://x.org/a\nb", "https://x.org/a\u0000b", "https://x.org/$.page",
            "https://x.org/a<b>", "https://x.org/a|b", "javascript:alert(1)"})
    void sourceUrlStillRejectsQuotesBackslashesWhitespaceAndControlCharacters(String raw) {
        assertThatThrownBy(() -> FilterField.SOURCE_URL.parseValue(raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("value for 'source_url' must be");
    }

    @Test
    void enforcesPerFieldFormatsAndLength() {
        assertThatThrownBy(() -> FilterField.DOC_ID.parseValue("doc-XYZ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilterField.CHECKSUM.parseValue("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilterField.SOURCE_URL.parseValue("ftp://example.org/x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FilterField.SOURCE.parseValue("a".repeat(201)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void describesConditionsAndFilters() {
        SearchFilter filter = new SearchFilter(MatchMode.ALL, List.of(
                FieldCondition.of(FilterField.SOURCE, FilterOperator.EQ, "a.pdf"),
                FieldCondition.of(FilterField.PAGE, FilterOperator.GTE, 2)));
        assertThat(filter).hasToString("source eq \"a.pdf\" AND page gte 2");

        FieldCondition in = new FieldCondition(FilterField.SOURCE, FilterOperator.IN, List.of("a.pdf", "b.pdf"));
        assertThat(new SearchFilter(MatchMode.ANY, List.of(in, FieldCondition.of(FilterField.PAGE, FilterOperator.EQ, 1))))
                .hasToString("source in [\"a.pdf\", \"b.pdf\"] OR page eq 1");
    }

    @Test
    void conditionRejectsAnOperatorTheTypeDoesNotAllow() {
        assertThatThrownBy(() -> FieldCondition.of(FilterField.SOURCE, FilterOperator.GT, "a"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
