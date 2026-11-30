package com.edupulse.retrievalpre.search;

import com.edupulse.retrievalpre.config.SearchProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class QueryValidatorTest {

    /** Shared with the controller test. */
    public static final List<String> SMALL_TALK = List.of("salut", "buna", "buna ziua", "ce faci", "ce mai faci",
            "multumesc", "hello", "hi", "hey", "how are you", "whats up", "thanks", "thank you", "ok", "test");

    /** Shared with the controller test. */
    public static final List<String> SHORT_TERMS = List.of("AI", "ML", "HR", "IT");

    private final QueryValidator validator = new QueryValidator(properties());

    static SearchProperties properties() {
        return new SearchProperties(5, 20, 1000, 0.5, 3, SMALL_TALK, SHORT_TERMS);
    }

    // normalization

    @Test
    void keepsAnOrdinaryQuestionUnchanged() {
        SearchQuery query = validator.validate("how long are exam results kept?");

        assertThat(query.text()).isEqualTo("how long are exam results kept?");
        assertThat(query.originalIfChanged()).isNull();
    }

    @Test
    void trimsAndCollapsesWhitespace() {
        SearchQuery query = validator.validate("  breach \t notification\n 72   hours ");

        assertThat(query.text()).isEqualTo("breach notification 72 hours");
        assertThat(query.originalIfChanged()).isEqualTo("  breach \t notification\n 72   hours ");
    }

    @Test
    void dropsConsecutiveRepeatedWords() {
        assertThat(validator.validate("breach breach breach").text()).isEqualTo("breach");
        assertThat(validator.validate("Breach, breach notification notification").text())
                .isEqualTo("Breach, notification");
        assertThat(validator.validate("very very important rules").text()).isEqualTo("very important rules");
    }

    @Test
    void keepsRepeatedWordsThatAreNotConsecutive() {
        assertThat(validator.validate("data in, data out").text()).isEqualTo("data in, data out");
    }

    // a) no letters

    @ParameterizedTest
    @ValueSource(strings = {"???", "12345", "!!!", "... --- ...", "2026 11 30"})
    void rejectsQueriesWithoutLetters(String raw) {
        assertRejected(raw, "The query contains no letters; ask a question in words");
    }

    @Test
    void acceptsDigitsNextToWords() {
        assertThat(validator.validate("72 hours").text()).isEqualTo("72 hours");
    }

    // b) too short

    @ParameterizedTest
    @ValueSource(strings = {"a", "ab", "x?", "1 b"})
    void rejectsQueriesWithTooFewLetters(String raw) {
        assertRejected(raw, "The query is too short: at least 3 letters are needed");
    }

    @Test
    void acceptsShortButMeaningfulQueries() {
        assertThat(validator.validate("GDPR").text()).isEqualTo("GDPR");
        assertThat(validator.validate("RAG?").text()).isEqualTo("RAG?");
    }

    @ParameterizedTest
    @ValueSource(strings = {"AI", "ai?", "HR", "AI ML", "IT!"})
    void acceptsAllowedAcronymsAlthoughTheyAreShort(String raw) {
        assertThat(validator.validate(raw).text()).isEqualTo(raw);
    }

    @Test
    void aRepeatedAcronymIsSearchedOnce() {
        assertThat(validator.validate("AI AI").text()).isEqualTo("AI");
    }

    @ParameterizedTest
    @ValueSource(strings = {"XY", "ab?", "Z"})
    void otherShortQueriesAreStillRejected(String raw) {
        assertRejected(raw, "The query is too short: at least 3 letters are needed");
    }

    @Test
    void acronymsCanBeTurnedOff() {
        QueryValidator noAcronyms = new QueryValidator(new SearchProperties(5, 20, 1000, 0.5, 3, SMALL_TALK, List.of()));

        assertThatThrownBy(() -> noAcronyms.validate("AI")).hasMessage("The query is too short: at least 3 letters are needed");
    }

    // c) one word repeated

    @ParameterizedTest
    @ValueSource(strings = {"salut salut", "a a a a", "hi hi hi", "ok ok"})
    void rejectsOneTrivialWordRepeated(String raw) {
        assertThatThrownBy(() -> validator.validate(raw))
                .isInstanceOf(InvalidQueryException.class)
                .hasMessageStartingWith("The query only repeats the word '");
    }

    @Test
    void acceptsARepeatedMeaningfulWordAsTheWordItself() {
        assertThat(validator.validate("breach breach breach").text()).isEqualTo("breach");
    }

    // d) one character repeated

    @ParameterizedTest
    @ValueSource(strings = {"kkkkkk", "aaaaaa", "kkkkkk kkkkkk", "zzzzzzzz ab", "aaaaAAAA"})
    void rejectsMostlyRepeatedCharacters(String raw) {
        assertRejected(raw, "The query is mostly one character repeated (like 'kkkkkk')");
    }

    @ParameterizedTest
    @ValueSource(strings = {"bookkeeping", "coffee bookkeeping rules", "hmmmm what is gdpr", "Mississippi"})
    void acceptsNormalWordsWithDoubleLetters(String raw) {
        assertThat(validator.validate(raw).text()).isEqualTo(raw);
    }

    // e) only greetings or small talk

    @ParameterizedTest
    @ValueSource(strings = {"salut", "Salut, ce faci?", "Bună ziua!", "hello", "Hi, how are you?", "thanks",
            "Mulțumesc", "test", "ok, thanks", "what's up", "hey ce mai faci"})
    void rejectsOnlySmallTalk(String raw) {
        assertRejected(raw, "The query is only a greeting or small talk; ask a question about the documents");
    }

    @ParameterizedTest
    @ValueSource(strings = {"salut, cât timp se păstrează notele?", "hello, what is retrieval augmented generation",
            "thanks for the retention schedule", "test results retention", "ce faci cu datele personale?"})
    void acceptsQuestionsThatAlsoContainSmallTalk(String raw) {
        assertThat(validator.validate(raw).text()).isEqualTo(raw);
    }

    @Test
    void smallTalkCheckCanBeTurnedOff() {
        QueryValidator noList = new QueryValidator(new SearchProperties(5, 20, 1000, 0.5, 3, List.of(), SHORT_TERMS));

        assertThat(noList.validate("hello").text()).isEqualTo("hello");
    }

    // missing or too long

    @Test
    void rejectsAMissingOrBlankQuery() {
        assertRejected(null, "Parameter 'q' (the search text) is required");
        assertRejected("   ", "Parameter 'q' (the search text) is required");
    }

    @Test
    void rejectsATooLongQuery() {
        assertRejected("data ".repeat(201), "The query must be at most 1000 characters");
    }

    @Test
    void tokensIgnoreCaseDiacriticsAndPunctuation() {
        assertThat(QueryValidator.tokens("Bună, ce faci? What's up!")).containsExactly("buna", "ce", "faci", "whats", "up");
        assertThat(QueryValidator.tokens("Mulțumesc / ȘTIINȚĂ")).containsExactly("multumesc", "stiinta");
    }

    private void assertRejected(String raw, String reason) {
        assertThatThrownBy(() -> validator.validate(raw))
                .isInstanceOf(InvalidQueryException.class)
                .hasMessage(reason);
    }
}
