package com.edupulse.ingestdynamic.extract;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MarkdownTextCleanerTest {

    private final MarkdownTextCleaner cleaner = new MarkdownTextCleaner();

    @Test
    void removesBadgesImagesHtmlAndLinkTargets() {
        String markdown = """
                <p align="center"><img src="logo.png" alt="logo"></p>

                # Widgets

                [![Build](https://ci.example/badge.svg)](https://ci.example) [![License](https://x/l.svg)](LICENSE)

                <!-- generated, do not edit -->
                Widgets is a **fast** library. See the [installation guide](docs/install.md) and [docs][ref].

                ![diagram](docs/diagram.png)

                [ref]: https://example.org/docs
                """;

        assertThat(cleaner.clean(markdown)).isEqualTo(
                "Widgets\n\nWidgets is a fast library. See the installation guide and docs.");
    }

    @Test
    void keepsCodeBlocksUnchanged() {
        String markdown = """
                ## Usage

                ```java
                List<String> names = widgets.names();
                ```
                Done &amp; dusted.
                """;

        assertThat(cleaner.clean(markdown))
                .isEqualTo("Usage\n\nList<String> names = widgets.names();\n\nDone & dusted.");
    }

    @Test
    void keepsTableContentButDropsTheRuleLine() {
        String markdown = """
                | Option | Default |
                |--------|:-------:|
                | size   | 10      |
                """;

        assertThat(cleaner.clean(markdown)).isEqualTo("| Option | Default |\n| size   | 10      |");
    }

    @Test
    void returnsEmptyTextForBadgesOnly() {
        assertThat(cleaner.clean("[![CI](https://ci/badge.svg)](https://ci)\n")).isEmpty();
    }
}
