package com.edupulse.ingeststatic.config;

import com.edupulse.ingestcommon.chunk.StructureAwareChunker;
import com.edupulse.ingestcommon.document.ChunkRepository;
import com.edupulse.ingestcommon.pdf.PdfParser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Beans for the shared ingestion code from ingest-common.
 */
@Configuration
public class IngestionConfig {

    @Bean
    public StructureAwareChunker structureAwareChunker(IngestionProperties properties) {
        return new StructureAwareChunker(properties.chunkSize(), properties.chunkOverlap());
    }

    @Bean
    public PdfParser pdfParser() {
        return new PdfParser();
    }

    @Bean
    public ChunkRepository chunkRepository(JdbcTemplate jdbc,
                                           @Value("${spring.ai.vectorstore.pgvector.table-name:vector_store}")
                                           String table) {
        return new ChunkRepository(jdbc, table);
    }
}
