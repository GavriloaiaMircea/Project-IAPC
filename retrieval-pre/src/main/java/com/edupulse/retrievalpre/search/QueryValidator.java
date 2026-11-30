package com.edupulse.retrievalpre.search;

import com.edupulse.retrievalpre.config.SearchProperties;
import org.springframework.stereotype.Component;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Normalizes the search text and rejects queries that cannot be a real question, before the
 * query is embedded or the database is touched. The rules are simple and deterministic:
 * <ol>
 *   <li>normalize: trim, collapse whitespace, drop consecutive repeated words
 *       ({@code breach breach breach -> breach})</li>
 *   <li>no letters at all ({@code ???}, {@code 12345})</li>
 *   <li>mostly one character repeated 4+ times in a row ({@code kkkkkk}; {@code bookkeeping} passes)</li>
 *   <li>one word repeated and nothing else that counts ({@code salut salut}, {@code a a a a})</li>
 *   <li>fewer letters than {@code app.search.min-query-letters}, unless every word is an acronym
 *       from {@code app.search.short-terms} ({@code AI}, {@code HR?})</li>
 *   <li>only greetings / small talk from {@code app.search.small-talk} ({@code salut, ce faci?});
 *       a question that also contains other words passes</li>
 * </ol>
 */
@Component
public class QueryValidator {

    /** Characters in runs of at least this length count as "repeated". */
    static final int REPEAT_RUN = 4;

    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern NOT_WORD = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern APOSTROPHES = Pattern.compile("['’]");
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");

    private final int maxLength;
    private final int minLetters;
    private final Set<List<String>> smallTalk;
    private final Set<String> shortTerms;

    public QueryValidator(SearchProperties properties) {
        this.maxLength = properties.maxQueryLength();
        this.minLetters = properties.minQueryLetters();
        this.smallTalk = properties.smallTalk().stream()
                .map(QueryValidator::tokens)
                .filter(phrase -> !phrase.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.shortTerms = properties.shortTerms().stream()
                .flatMap(term -> tokens(term).stream())
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * @param raw the {@code q} parameter, possibly {@code null}
     * @return the normalized query
     * @throws InvalidQueryException with the reason when the query is rejected
     */
    public SearchQuery validate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new InvalidQueryException("Parameter 'q' (the search text) is required", raw);
        }
        if (raw.length() > maxLength) {
            throw new InvalidQueryException("The query must be at most " + maxLength + " characters", raw);
        }

        List<String> words = Arrays.asList(WHITESPACE.split(raw.strip()));
        List<String> kept = withoutConsecutiveRepeats(words);
        String text = String.join(" ", kept);

        long letters = text.codePoints().filter(Character::isLetter).count();
        if (letters == 0) {
            throw new InvalidQueryException("The query contains no letters; ask a question in words", raw);
        }
        if (isMostlyRepeatedCharacters(text)) {
            throw new InvalidQueryException("The query is mostly one character repeated (like 'kkkkkk')", raw);
        }
        boolean onlySmallTalk = isOnlySmallTalk(text);
        boolean tooShort = letters < minLetters && !isOnlyShortTerms(text);
        if (words.size() > 1 && kept.size() == 1 && (tooShort || onlySmallTalk)) {
            throw new InvalidQueryException("The query only repeats the word '" + LogText.of(kept.getFirst()) + "'", raw);
        }
        if (tooShort) {
            throw new InvalidQueryException("The query is too short: at least " + minLetters + " letters are needed", raw);
        }
        if (onlySmallTalk) {
            throw new InvalidQueryException(
                    "The query is only a greeting or small talk; ask a question about the documents", raw);
        }
        return new SearchQuery(text, raw);
    }

    /** Drops a word equal (ignoring case, diacritics and punctuation) to the one before it. */
    private static List<String> withoutConsecutiveRepeats(List<String> words) {
        List<String> kept = new ArrayList<>();
        String previousKey = null;
        for (String word : words) {
            String key = String.join(" ", tokens(word));
            if (key.isEmpty()) {
                key = word;
            }
            if (!key.equals(previousKey)) {
                kept.add(word);
            }
            previousKey = key;
        }
        return kept;
    }

    /** True when more than half of the non-space characters are in runs of {@value #REPEAT_RUN}+ equal characters. */
    static boolean isMostlyRepeatedCharacters(String text) {
        int[] chars = text.toLowerCase(Locale.ROOT).codePoints().filter(c -> !Character.isWhitespace(c)).toArray();
        int inRuns = 0;
        int i = 0;
        while (i < chars.length) {
            int j = i;
            while (j < chars.length && chars[j] == chars[i]) {
                j++;
            }
            if (j - i >= REPEAT_RUN) {
                inRuns += j - i;
            }
            i = j;
        }
        return chars.length > 0 && inRuns * 2 > chars.length;
    }

    /** True when every word is an allowed acronym ({@code AI}, {@code ai?}, {@code AI ML}). */
    private boolean isOnlyShortTerms(String text) {
        List<String> tokens = tokens(text);
        return !tokens.isEmpty() && shortTerms.containsAll(tokens);
    }

    /** True when the whole text can be split into small-talk words and phrases. */
    private boolean isOnlySmallTalk(String text) {
        List<String> tokens = tokens(text);
        if (tokens.isEmpty() || smallTalk.isEmpty()) {
            return false;
        }
        boolean[] reachable = new boolean[tokens.size() + 1];
        reachable[0] = true;
        for (int start = 0; start < tokens.size(); start++) {
            if (!reachable[start]) {
                continue;
            }
            for (List<String> phrase : smallTalk) {
                int end = start + phrase.size();
                if (end <= tokens.size() && tokens.subList(start, end).equals(phrase)) {
                    reachable[end] = true;
                }
            }
        }
        return reachable[tokens.size()];
    }

    /** Lower-case words without diacritics or punctuation: {@code "Bună, ce faci?" -> [buna, ce, faci]}. */
    static List<String> tokens(String text) {
        String plain = MARKS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        plain = APOSTROPHES.matcher(plain.toLowerCase(Locale.ROOT)).replaceAll("");
        return Arrays.stream(NOT_WORD.split(plain)).filter(token -> !token.isEmpty()).toList();
    }
}
