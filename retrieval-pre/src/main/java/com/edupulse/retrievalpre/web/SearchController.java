package com.edupulse.retrievalpre.web;

import com.edupulse.retrievalpre.config.SearchProperties;
import com.edupulse.retrievalpre.filter.FilterParser;
import com.edupulse.retrievalpre.filter.InvalidFilterException;
import com.edupulse.retrievalpre.filter.SearchFilter;
import com.edupulse.retrievalpre.search.LogText;
import com.edupulse.retrievalpre.search.QueryValidator;
import com.edupulse.retrievalpre.search.SearchQuery;
import com.edupulse.retrievalpre.search.SearchResult;
import com.edupulse.retrievalpre.search.SearchService;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * {@code GET /search?q=...&k=5&minScore=0.5&filter=source:eq:a.pdf&filter=page:gte:2&match=all}
 * <p>
 * Every parameter is validated before the query is embedded or the database is touched. The
 * parameters are read from the raw map on purpose: binding {@code filter} to a
 * {@code List<String>} would split a single value at its commas and break {@code in} lists.
 */
@RestController
public class SearchController {

    static final Set<String> PARAMETERS = Set.of("q", "k", "minScore", "filter", "match");
    private static final Pattern K_PATTERN = Pattern.compile("\\d{1,4}");
    private static final Pattern SCORE_PATTERN = Pattern.compile("[01](\\.\\d{1,4})?");

    private final SearchService searchService;
    private final QueryValidator queryValidator;
    private final SearchProperties properties;

    public SearchController(SearchService searchService, QueryValidator queryValidator, SearchProperties properties) {
        this.searchService = searchService;
        this.queryValidator = queryValidator;
        this.properties = properties;
    }

    @GetMapping("/search")
    public SearchResult search(@RequestParam MultiValueMap<String, String> params) {
        rejectUnknownParameters(params);
        SearchQuery query = queryValidator.validate(single(params, "q"));
        int topK = topK(single(params, "k"));
        double minScore = minScore(single(params, "minScore"));
        SearchFilter filter = FilterParser.parse(params.getOrDefault("filter", List.of()), single(params, "match"));
        return searchService.search(query, topK, minScore, filter);
    }

    /** A misspelled or unsupported parameter (e.g. {@code source=a.pdf}) must not silently be ignored. */
    private static void rejectUnknownParameters(MultiValueMap<String, String> params) {
        List<String> unknown = params.keySet().stream().filter(name -> !PARAMETERS.contains(name)).sorted().toList();
        if (!unknown.isEmpty()) {
            String names = unknown.stream().map(LogText::of).collect(Collectors.joining("', '", "'", "'"));
            throw new InvalidFilterException(
                    List.of("unknown parameter " + names + "; accepted parameters: q, k, minScore, filter, match; "
                            + "filters are sent as " + FilterParser.SYNTAX),
                    unknown);
        }
    }

    private static String single(MultiValueMap<String, String> params, String name) {
        List<String> values = params.get(name);
        if (values == null || values.isEmpty()) {
            return null;
        }
        if (values.size() > 1) {
            throw badRequest("Parameter '" + name + "' must be given only once");
        }
        return values.getFirst();
    }

    private int topK(String k) {
        if (k == null) {
            return properties.defaultTopK();
        }
        int value = K_PATTERN.matcher(k).matches() ? Integer.parseInt(k) : -1;
        if (value < 1 || value > properties.maxTopK()) {
            throw badRequest("Parameter 'k' must be a whole number from 1 to " + properties.maxTopK());
        }
        return value;
    }

    /** Optional per-request threshold, e.g. 0 to get every chunk; defaults to {@code app.search.min-score}. */
    private double minScore(String minScore) {
        if (minScore == null) {
            return properties.minScore();
        }
        double value = SCORE_PATTERN.matcher(minScore).matches() ? Double.parseDouble(minScore) : -1;
        if (value < 0 || value > 1) {
            throw badRequest("Parameter 'minScore' must be a number from 0 to 1 with at most 4 decimals, e.g. 0.5");
        }
        return value;
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
