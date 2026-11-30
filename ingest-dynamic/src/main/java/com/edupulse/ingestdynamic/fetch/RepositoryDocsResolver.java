package com.edupulse.ingestdynamic.fetch;

import com.edupulse.ingestdynamic.extract.ContentFormat;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Maps a third-party repository URL to its documentation.
 * <p>
 * A GitHub repository page such as {@code https://github.com/pgvector/pgvector} is a heavy,
 * script-driven page, so instead its README is read as Markdown from the GitHub REST API
 * ({@code GET /repos/{owner}/{repo}/readme} with the raw media type). No token is needed for
 * public repositories. Every other URL is fetched as it is; a raw Markdown file (for example
 * on raw.githubusercontent.com) is recognized by its {@code .md} extension.
 */
public class RepositoryDocsResolver {

    private static final Set<String> GITHUB_HOSTS = Set.of("github.com", "www.github.com");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]+");
    private static final Map<String, String> RAW_README_HEADERS = Map.of(
            "Accept", "application/vnd.github.raw",
            "X-GitHub-Api-Version", "2022-11-28");

    private final String githubApiUrl;

    public RepositoryDocsResolver(String githubApiUrl) {
        this.githubApiUrl = githubApiUrl.endsWith("/")
                ? githubApiUrl.substring(0, githubApiUrl.length() - 1)
                : githubApiUrl;
    }

    public FetchTarget resolve(SourceUrl url) {
        URI uri = url.uri();
        if (!GITHUB_HOSTS.contains(uri.getHost())) {
            return FetchTarget.direct(url);
        }
        List<String> segments = Arrays.stream(uri.getPath().split("/")).filter(s -> !s.isEmpty()).toList();
        if (segments.size() != 2) {
            return FetchTarget.direct(url);
        }
        String owner = segments.get(0);
        String repo = segments.get(1).endsWith(".git")
                ? segments.get(1).substring(0, segments.get(1).length() - 4)
                : segments.get(1);
        if (!NAME.matcher(owner).matches() || !NAME.matcher(repo).matches()) {
            return FetchTarget.direct(url);
        }
        URI readme = URI.create(githubApiUrl + "/repos/" + owner + "/" + repo + "/readme");
        return new FetchTarget(readme, RAW_README_HEADERS, ContentFormat.MARKDOWN);
    }
}
