package com.edupulse.retrievalpre.filter;

import com.edupulse.ingestcommon.document.ChunkMetadata;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The whitelist: the only metadata fields that can be filtered on, each with its type and the
 * exact form its values must have.
 * <p>
 * String values are limited to a small character set per field. None of the sets contains a
 * quote ({@code "} or {@code '}), a backslash, whitespace other than a plain space in
 * {@code source}, or a control character, so a value can neither leave the JSON path string
 * literal nor the SQL string literal it ends up in. Only {@code source_url} accepts a comma; in an
 * {@code in} list the comma separates the values, so a URL containing one is filtered with
 * {@code eq} (several {@code eq} with {@code match=any} replace {@code in}).
 */
public enum FilterField {

    DOC_ID(ChunkMetadata.DOC_ID, FieldType.STRING, "doc-[0-9a-f]{16}", 20,
            "'doc-' followed by 16 lower-case hex digits"),
    VERSION(ChunkMetadata.VERSION, FieldType.NUMBER),
    SOURCE(ChunkMetadata.SOURCE, FieldType.STRING, "[\\p{L}\\p{N} ._~()+%/:-]+", 200,
            "up to 200 letters, digits, spaces and . _ ~ ( ) + % / : -"),
    PAGE(ChunkMetadata.PAGE, FieldType.NUMBER),
    CHUNK_INDEX(ChunkMetadata.CHUNK_INDEX, FieldType.NUMBER),
    CHECKSUM(ChunkMetadata.CHECKSUM, FieldType.STRING, "[0-9a-f]{64}", 64,
            "64 lower-case hex digits (SHA-256)"),
    SOURCE_URL(ChunkMetadata.SOURCE_URL, FieldType.STRING, "https?://[A-Za-z0-9._~:/?=&%+()!*;@#,-]+", 500,
            "an http(s) URL of up to 500 characters: letters, digits and . _ ~ : / ? = & % + ( ) ! * ; @ # , -"
                    + " (with 'in' a comma separates values)");

    /** Numbers are whole and non-negative (page, chunk_index, version); 9 digits fit in an int. */
    private static final Pattern NUMBER_PATTERN = Pattern.compile("\\d{1,9}");
    private static final String NUMBER_FORMAT = "a whole number from 0 to 999999999";

    private final String key;
    private final FieldType type;
    private final Pattern pattern;
    private final int maxLength;
    private final String format;

    FilterField(String key, FieldType type) {
        this(key, type, null, 0, NUMBER_FORMAT);
    }

    FilterField(String key, FieldType type, String regex, int maxLength, String format) {
        this.key = key;
        this.type = type;
        this.pattern = regex == null ? null : Pattern.compile(regex);
        this.maxLength = maxLength;
        this.format = format;
    }

    /** Metadata key in the vector store, also used as the field name in the URL. */
    public String key() {
        return key;
    }

    public FieldType type() {
        return type;
    }

    /** Human-readable description of the accepted values. */
    public String format() {
        return format;
    }

    /** Exact, case-sensitive lookup of a URL field name. */
    public static Optional<FilterField> fromKey(String key) {
        return Arrays.stream(values()).filter(field -> field.key.equals(key)).findFirst();
    }

    /**
     * Checks one raw value and converts it to its typed form ({@link String} or {@link Integer}).
     *
     * @throws IllegalArgumentException with a message for the user when the value is not accepted
     */
    public Object parseValue(String raw) {
        if (raw == null || raw.isEmpty()) {
            throw new IllegalArgumentException("empty value for '" + key + "'");
        }
        if (type == FieldType.NUMBER) {
            if (!NUMBER_PATTERN.matcher(raw).matches()) {
                throw new IllegalArgumentException("value for '" + key + "' must be " + format);
            }
            return Integer.parseInt(raw);
        }
        if (raw.length() > maxLength || !pattern.matcher(raw).matches()) {
            throw new IllegalArgumentException("value for '" + key + "' must be " + format);
        }
        return raw;
    }

    /** Whitelist entry as shown in a 400 response. */
    public FieldInfo info() {
        return new FieldInfo(key, type.label(), type.operators().stream().map(FilterOperator::token).toList(),
                format);
    }

    /** The whole whitelist, in a stable order. */
    public static List<FieldInfo> whitelist() {
        return Arrays.stream(values()).map(FilterField::info).toList();
    }

    /** A whitelisted field: name, type, allowed operators and value format. */
    public record FieldInfo(String field, String type, List<String> operators, String format) {
    }
}
