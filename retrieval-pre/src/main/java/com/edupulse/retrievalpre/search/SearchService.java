package com.edupulse.retrievalpre.search;

import com.edupulse.retrievalpre.filter.FilterExpressions;
import com.edupulse.retrievalpre.filter.SearchFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

/**
 * S3T1: semantic search over the chunks in the vector store, optionally restricted by a
 * validated metadata filter. Without a filter it is the standard similarity search. Chunks below
 * the minimum similarity are cut by the store, so an unrelated question returns no chunks.
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final VectorStore vectorStore;

    public SearchService(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /**
     * @param query    validated query; its normalized text is embedded
     * @param topK     maximum number of chunks
     * @param minScore minimum similarity, 0 to 1; 0 keeps every chunk
     * @param filter   validated filter, or {@code null} for no filter
     */
    public SearchResult search(SearchQuery query, int topK, double minScore, SearchFilter filter) {
        Filter.Expression expression = FilterExpressions.toExpression(filter);
        SearchRequest request = SearchRequest.builder()
                .query(query.text())
                .topK(topK)
                .similarityThreshold(minScore)
                .filterExpression(expression)
                .build();

        List<Document> documents = vectorStore.similaritySearch(request);
        List<SearchHit> hits = documents == null ? List.of() : documents.stream().map(SearchHit::from).toList();

        String applied = filter == null ? null : filter.toString();
        log.info("Search q=\"{}\" k={} minScore={} filter={} -> {} result(s){}", LogText.of(query.text()), topK,
                minScore, applied == null ? "none" : applied, hits.size(),
                hits.isEmpty() ? "" : String.format(Locale.ROOT, ", top score %.3f", hits.getFirst().score()));
        return new SearchResult(query.text(), query.originalIfChanged(), topK, minScore, applied, hits.size(), hits);
    }
}
