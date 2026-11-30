package com.edupulse.retrievalpost.eval;

import com.edupulse.retrievalpost.config.EvalProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** Reads the golden set from {@code app.eval.golden-set} (a classpath or file resource). */
@Component
public class GoldenSetLoader {

    private final ResourceLoader resourceLoader;
    private final JsonMapper jsonMapper;
    private final EvalProperties properties;

    public GoldenSetLoader(ResourceLoader resourceLoader, JsonMapper jsonMapper, EvalProperties properties) {
        this.resourceLoader = resourceLoader;
        this.jsonMapper = jsonMapper;
        this.properties = properties;
    }

    public GoldenSet load() {
        Resource resource = resourceLoader.getResource(properties.goldenSet());
        try (InputStream in = resource.getInputStream()) {
            return jsonMapper.readValue(in, GoldenSet.class);
        } catch (IOException e) {
            throw new UncheckedIOException("golden set not readable: " + properties.goldenSet(), e);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("golden set " + properties.goldenSet() + " is invalid: "
                    + e.getOriginalMessage(), e);
        }
    }
}
