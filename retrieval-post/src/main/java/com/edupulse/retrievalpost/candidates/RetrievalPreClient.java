package com.edupulse.retrievalpost.candidates;

import com.edupulse.retrievalpost.config.HttpClients;
import com.edupulse.retrievalpost.config.RerankProperties;
import com.edupulse.retrievalpost.support.LogText;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriBuilder;

import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Gets the top-N candidates from retrieval-pre:
 * {@code GET {retrieval-pre-url}/search?q=..&k=N&minScore=0&filter=..&match=..}.
 * <p>
 * {@code minScore=0} turns retrieval-pre's relevance threshold off, so the reranker always gets
 * the full top-N. The query and the filters are not validated here: retrieval-pre does it, and its
 * {@code 400} problem is passed on unchanged ({@link RetrievalPreRejectedException}). Every value
 * is sent as an encoded URI variable, so characters such as {@code & + :} stay inside their parameter.
 */
@Component
public class RetrievalPreClient {

    private static final ParameterizedTypeReference<Map<String, Object>> JSON_OBJECT = new ParameterizedTypeReference<>() {
    };

    private final RestClient restClient;
    private final String baseUrl;

    public RetrievalPreClient(RestClient.Builder builder, RerankProperties properties) {
        this.restClient = HttpClients.restClient(builder, properties.retrievalPreUrl(), properties.connectTimeout(),
                properties.retrievalTimeout());
        this.baseUrl = properties.retrievalPreUrl();
    }

    /**
     * @param query   the {@code q} parameter as received ({@code null} when missing; retrieval-pre answers 400)
     * @param n       number of candidates
     * @param filters {@code filter} parameters, passed on as they are
     * @param match   {@code match} parameter, or {@code null}
     * @return candidates, most similar first
     * @throws RetrievalPreRejectedException    retrieval-pre answered 4xx
     * @throws RetrievalPreUnavailableException retrieval-pre is down, timed out, failed or answered nonsense
     */
    public CandidateList search(String query, int n, List<String> filters, String match) {
        try {
            CandidateList result = restClient.get()
                    .uri(builder -> searchUri(builder, query, n, filters, match))
                    .accept(MediaType.APPLICATION_JSON)
                    .exchange((request, response) -> {
                        HttpStatusCode status = response.getStatusCode();
                        if (status.is2xxSuccessful()) {
                            return response.bodyTo(CandidateList.class);
                        }
                        Map<String, Object> body = readQuietly(response);
                        if (status.is4xxClientError()) {
                            throw new RetrievalPreRejectedException(problem(status, body));
                        }
                        Object detail = body == null ? null : body.get("detail");
                        throw new RetrievalPreUnavailableException("retrieval-pre answered HTTP " + status.value()
                                + (detail == null ? "" : ": " + LogText.of(detail)));
                    });
            if (result == null) {
                throw new RetrievalPreUnavailableException("retrieval-pre returned an empty response");
            }
            return result;
        } catch (ResourceAccessException e) {
            throw new RetrievalPreUnavailableException(
                    "retrieval-pre is not reachable at " + baseUrl + " (" + LogText.reason(e) + ")", e);
        } catch (RestClientException e) {
            throw new RetrievalPreUnavailableException(
                    "retrieval-pre returned an invalid response (" + LogText.reason(e) + ")", e);
        }
    }

    private static URI searchUri(UriBuilder builder, String query, int n, List<String> filters, String match) {
        Map<String, Object> values = new HashMap<>();
        builder.path("/search");
        if (query != null) {
            builder.queryParam("q", "{q}");
            values.put("q", query);
        }
        builder.queryParam("k", n).queryParam("minScore", 0);
        for (int i = 0; i < filters.size(); i++) {
            builder.queryParam("filter", "{filter" + i + "}");
            values.put("filter" + i, filters.get(i));
        }
        if (match != null) {
            builder.queryParam("match", "{match}");
            values.put("match", match);
        }
        return builder.build(values);
    }

    private static Map<String, Object> readQuietly(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) {
        try {
            return response.bodyTo(JSON_OBJECT);
        } catch (RestClientException e) {
            return null;
        }
    }

    /** Rebuilds retrieval-pre's problem (title, detail and extra fields such as {@code allowedFields}). */
    static ProblemDetail problem(HttpStatusCode status, Map<String, Object> body) {
        ProblemDetail problem = ProblemDetail.forStatus(status);
        if (body != null) {
            body.forEach((key, value) -> {
                switch (key) {
                    case "title" -> problem.setTitle(value == null ? null : value.toString());
                    case "detail" -> problem.setDetail(value == null ? null : value.toString());
                    case "type", "status", "instance" -> {
                        // status is taken from the response; type and instance are set for this service
                    }
                    default -> problem.setProperty(key, value);
                }
            });
        }
        if (problem.getDetail() == null) {
            problem.setDetail("retrieval-pre rejected the request (HTTP " + status.value() + ")");
        }
        return problem;
    }
}
