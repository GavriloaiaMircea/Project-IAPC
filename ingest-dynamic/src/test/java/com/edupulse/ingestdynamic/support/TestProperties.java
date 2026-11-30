package com.edupulse.ingestdynamic.support;

import com.edupulse.ingestdynamic.config.DynamicIngestionProperties;
import org.springframework.util.unit.DataSize;

import java.time.Duration;

/**
 * Ingestion settings for tests: small chunks, short timeouts and a small size limit.
 */
public final class TestProperties {

    private TestProperties() {
    }

    public static DynamicIngestionProperties properties(String githubApiUrl) {
        return new DynamicIngestionProperties(500, 50, Duration.ofSeconds(2), Duration.ofSeconds(2),
                DataSize.ofKilobytes(64), "EduPulseIngest/test", githubApiUrl);
    }

    public static DynamicIngestionProperties properties() {
        return properties("http://127.0.0.1:1");
    }
}
