package com.edupulse.ingestdynamic.fetch;

import com.edupulse.ingestdynamic.extract.ContentFormat;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class RepositoryDocsResolverTest {

    private final RepositoryDocsResolver resolver = new RepositoryDocsResolver("https://api.github.com/");

    @ParameterizedTest
    @ValueSource(strings = {"https://github.com/pgvector/pgvector", "https://www.github.com/pgvector/pgvector/",
            "https://github.com/pgvector/pgvector.git", "https://github.com/pgvector/pgvector?tab=readme-ov-file"})
    void mapsAGitHubRepositoryToItsReadmeInTheApi(String repository) {
        FetchTarget target = resolver.resolve(SourceUrl.parse(repository));

        assertThat(target.uri()).isEqualTo(URI.create("https://api.github.com/repos/pgvector/pgvector/readme"));
        assertThat(target.headers()).containsEntry("Accept", "application/vnd.github.raw");
        assertThat(target.expectedFormat()).isEqualTo(ContentFormat.MARKDOWN);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://github.com/pgvector", "https://github.com/pgvector/pgvector/issues",
            "https://raw.githubusercontent.com/pgvector/pgvector/master/README.md",
            "https://example.org/owner/repo"})
    void fetchesOtherUrlsDirectly(String other) {
        SourceUrl url = SourceUrl.parse(other);

        FetchTarget target = resolver.resolve(url);

        assertThat(target.uri()).isEqualTo(url.uri());
        assertThat(target.headers()).isEmpty();
        assertThat(target.expectedFormat()).isNull();
    }
}
