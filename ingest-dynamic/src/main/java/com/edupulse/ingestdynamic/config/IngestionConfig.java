package com.edupulse.ingestdynamic.config;

import com.edupulse.ingestcommon.chunk.StructureAwareChunker;
import com.edupulse.ingestcommon.document.ChunkRepository;
import com.edupulse.ingestcommon.pdf.PdfParser;
import com.edupulse.ingestdynamic.extract.ContentExtractor;
import com.edupulse.ingestdynamic.extract.HtmlTextExtractor;
import com.edupulse.ingestdynamic.extract.MarkdownTextCleaner;
import com.edupulse.ingestdynamic.fetch.RepositoryDocsResolver;
import com.edupulse.ingestdynamic.fetch.WebFetcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;

/**
 * Beans for fetching and extracting internet sources, and for the shared code from ingest-common.
 */
@Configuration
public class IngestionConfig {

    @Bean
    public StructureAwareChunker structureAwareChunker(DynamicIngestionProperties properties) {
        return new StructureAwareChunker(properties.chunkSize(), properties.chunkOverlap());
    }

    @Bean
    public ChunkRepository chunkRepository(JdbcTemplate jdbc,
                                           @Value("${spring.ai.vectorstore.pgvector.table-name:vector_store}")
                                           String table) {
        return new ChunkRepository(jdbc, table);
    }

    @Bean
    public WebFetcher webFetcher(DynamicIngestionProperties properties) {
        return new WebFetcher(properties, Clock.systemUTC());
    }

    @Bean
    public RepositoryDocsResolver repositoryDocsResolver(DynamicIngestionProperties properties) {
        return new RepositoryDocsResolver(properties.githubApiUrl());
    }

    @Bean
    public ContentExtractor contentExtractor() {
        return new ContentExtractor(new PdfParser(), new HtmlTextExtractor(), new MarkdownTextCleaner());
    }
}
