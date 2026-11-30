package com.edupulse.retrievalpost.web;

import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.rerank.RerankQuery;
import com.edupulse.retrievalpost.rerank.RerankResult;
import com.edupulse.retrievalpost.rerank.RerankService;
import com.edupulse.retrievalpost.support.LogText;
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
 * {@code GET /search?q=..&k=5&n=20&filter=..&match=..&rerank=true|false}
 * <p>
 * {@code k}, {@code n} and {@code rerank} are validated here ({@code 1 <= k <= n <= max}); the query,
 * {@code filter} and {@code match} are validated by retrieval-pre, whose 400 problem is passed on.
 * The parameters are read from the raw map, as in retrieval-pre, so a {@code filter} value with
 * commas ({@code in} lists) is not split.
 */
@RestController
public class SearchController {

    static final Set<String> PARAMETERS = Set.of("q", "k", "n", "filter", "match", "rerank");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,4}");

    private final RerankService rerankService;
    private final RerankProperties properties;

    public SearchController(RerankService rerankService, RerankProperties properties) {
        this.rerankService = rerankService;
        this.properties = properties;
    }

    @GetMapping("/search")
    public RerankResult search(@RequestParam MultiValueMap<String, String> params) {
        rejectUnknownParameters(params);
        int n = number(single(params, "n"), "n", properties.defaultCandidates(), properties.maxCandidates());
        int k = number(single(params, "k"), "k", Math.min(properties.defaultTopK(), n), properties.maxCandidates());
        if (k > n) {
            throw badRequest("Parameter 'k' (" + k + ") must not be larger than 'n' (" + n
                    + "): k chunks are chosen from the n candidates");
        }
        boolean rerank = rerank(single(params, "rerank"));
        RerankQuery query = new RerankQuery(single(params, "q"), k, n, params.getOrDefault("filter", List.of()),
                single(params, "match"), rerank);
        return rerankService.search(query);
    }

    private static void rejectUnknownParameters(MultiValueMap<String, String> params) {
        List<String> unknown = params.keySet().stream().filter(name -> !PARAMETERS.contains(name)).sorted().toList();
        if (!unknown.isEmpty()) {
            String names = unknown.stream().map(LogText::of).collect(Collectors.joining("', '", "'", "'"));
            throw badRequest("Unknown parameter " + names + "; accepted parameters: q, k, n, filter, match, rerank");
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

    private static int number(String value, String name, int defaultValue, int max) {
        if (value == null) {
            return defaultValue;
        }
        int parsed = NUMBER.matcher(value).matches() ? Integer.parseInt(value) : -1;
        if (parsed < 1 || parsed > max) {
            throw badRequest("Parameter '" + name + "' must be a whole number from 1 to " + max);
        }
        return parsed;
    }

    private static boolean rerank(String value) {
        if (value == null || value.equalsIgnoreCase("true")) {
            return true;
        }
        if (value.equalsIgnoreCase("false")) {
            return false;
        }
        throw badRequest("Parameter 'rerank' must be true or false");
    }

    private static ResponseStatusException badRequest(String reason) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
