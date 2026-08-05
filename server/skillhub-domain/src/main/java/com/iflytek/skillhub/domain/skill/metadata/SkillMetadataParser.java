package com.iflytek.skillhub.domain.skill.metadata;

import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import org.yaml.snakeyaml.Yaml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses {@code SKILL.md} frontmatter and body content into the normalized
 * metadata model used by the publish pipeline.
 *
 * <p>Supported {@code author} frontmatter formats:
 * <ul>
 *   <li>{@code author: Alice} — single string</li>
 *   <li>{@code author: Alice,Bob} — comma-separated string</li>
 *   <li>{@code author:} with {@code - Alice} / {@code - Bob} list items — YAML list</li>
 *   <li>{@code authors: ...} — plural key, same three formats above</li>
 *   <li>{@code metadata.author: ...} — nested under a {@code metadata} object</li>
 *   <li>{@code metadata.authors: ...} — nested plural, same three formats</li>
 * </ul>
 */
public class SkillMetadataParser {

    private static final String FRONTMATTER_DELIMITER = "---";
    /** Maximum character length for a single author entry. */
    private static final int MAX_AUTHOR_LENGTH = 128;

    public SkillMetadata parse(String content) {
        if (content == null || content.isBlank()) {
            throw new DomainBadRequestException("error.skill.metadata.content.empty");
        }

        String cleaned = stripLeadingNonPrintable(content);
        if (cleaned.isBlank()) {
            throw new DomainBadRequestException("error.skill.metadata.content.empty");
        }

        int firstNewline = cleaned.indexOf('\n');
        String firstLine = firstNewline >= 0 ? cleaned.substring(0, firstNewline).trim() : cleaned.trim();

        if (firstLine.startsWith("---")) {
            int firstDelimiterEnd = firstNewline >= 0 ? firstNewline : cleaned.length();
            int secondDelimiterStart = cleaned.indexOf("---", firstDelimiterEnd + 1);

            if (secondDelimiterStart == -1) {
                throw new DomainBadRequestException("error.skill.metadata.frontmatter.missingEnd");
            }

            String yamlContent = cleaned.substring(firstDelimiterEnd + 1, secondDelimiterStart).trim();
            String body = cleaned.substring(secondDelimiterStart + FRONTMATTER_DELIMITER.length()).trim();

            Map<String, Object> frontmatter;
            try {
                frontmatter = parseFrontmatter(yamlContent);
            } catch (DomainBadRequestException e) {
                throw e;
            } catch (Exception e) {
                throw new DomainBadRequestException("error.skill.metadata.yaml.invalid", e.getMessage());
            }

            String name = extractRequiredField(frontmatter, "name");
            String description = extractRequiredField(frontmatter, "description");
            String version = extractOptionalField(frontmatter, "version");
            if (version == null) {
                version = extractNestedOptionalField(frontmatter, "metadata", "version");
            }
            List<String> authors = extractAuthors(frontmatter);

            return new SkillMetadata(name, description, version, authors, body, frontmatter);
        }

        // Direct YAML fallback without leading ---
        try {
            Map<String, Object> frontmatter = parseFrontmatter(cleaned);
            if (frontmatter.containsKey("name") && frontmatter.containsKey("description")) {
                String name = extractRequiredField(frontmatter, "name");
                String description = extractRequiredField(frontmatter, "description");
                String version = extractOptionalField(frontmatter, "version");
                if (version == null) {
                    version = extractNestedOptionalField(frontmatter, "metadata", "version");
                }
                List<String> authors = extractAuthors(frontmatter);
                return new SkillMetadata(name, description, version, authors, cleaned, frontmatter);
            }
        } catch (Exception ignored) {
            // Ignore fallback failure
        }

        throw new DomainBadRequestException("error.skill.metadata.frontmatter.missingStart");
    }

    /**
     * Extracts and normalizes the {@code author} / {@code authors} frontmatter field.
     *
     * <p>Look-up priority:
     * <ol>
     *   <li>Top-level {@code authors} key</li>
     *   <li>Top-level {@code author} key</li>
     *   <li>Nested {@code metadata.authors} key</li>
     *   <li>Nested {@code metadata.author} key</li>
     * </ol>
     *
     * <p>Each candidate value is normalized via {@link #normalizeAuthorValue(Object)}.
     * Throws {@link DomainBadRequestException} if the resulting list is empty.
     */
    List<String> extractAuthors(Map<String, Object> frontmatter) {
        // Priority: top-level authors > top-level author > metadata.authors > metadata.author
        Object raw = frontmatter.get("authors");
        if (raw == null) {
            raw = frontmatter.get("author");
        }
        if (raw == null) {
            raw = extractNestedRaw(frontmatter, "metadata", "authors");
        }
        if (raw == null) {
            raw = extractNestedRaw(frontmatter, "metadata", "author");
        }

        if (raw == null) {
            throw new DomainBadRequestException("error.skill.metadata.requiredField.author.missing");
        }

        List<String> authors = normalizeAuthorValue(raw);
        if (authors.isEmpty()) {
            throw new DomainBadRequestException("error.skill.metadata.requiredField.author.missing");
        }
        return authors;
    }

    /**
     * Normalizes a raw YAML value into a deduplicated, trimmed list of author strings.
     *
     * <p>Handles:
     * <ul>
     *   <li>A {@link List} of objects — each element converted to string</li>
     *   <li>A plain {@link String} — optionally split by comma</li>
     * </ul>
     */
    private List<String> normalizeAuthorValue(Object raw) {
        List<String> result = new ArrayList<>();

        if (raw instanceof List<?> list) {
            for (Object item : list) {
                if (item == null) continue;
                String entry = item.toString().trim();
                if (!entry.isEmpty()) {
                    validateAuthorLength(entry);
                    result.add(entry);
                }
            }
        } else {
            String str = raw.toString().trim();
            if (!str.isEmpty()) {
                // Support comma-separated values: "Alice, Bob"
                String[] parts = str.split(",");
                for (String part : parts) {
                    String entry = part.trim();
                    if (!entry.isEmpty()) {
                        validateAuthorLength(entry);
                        result.add(entry);
                    }
                }
            }
        }

        // Deduplicate while preserving order
        List<String> deduped = new ArrayList<>();
        for (String a : result) {
            if (!deduped.contains(a)) {
                deduped.add(a);
            }
        }
        return deduped;
    }

    private void validateAuthorLength(String author) {
        if (author.length() > MAX_AUTHOR_LENGTH) {
            throw new DomainBadRequestException(
                    "error.skill.metadata.author.tooLong", MAX_AUTHOR_LENGTH);
        }
    }

    private Object extractNestedRaw(Map<String, Object> frontmatter, String objectKey, String fieldKey) {
        Object nested = frontmatter.get(objectKey);
        if (!(nested instanceof Map<?, ?> nestedMap)) {
            return null;
        }
        return nestedMap.get(fieldKey);
    }

    private static String stripLeadingNonPrintable(String str) {
        if (str == null) return "";
        int i = 0;
        while (i < str.length()) {
            char c = str.charAt(i);
            if (c == '\uFEFF' || c == '\u200B' || c == '\u200C' || c == '\u200D' || c == '\u00A0' || Character.isWhitespace(c)) {
                i++;
            } else {
                break;
            }
        }
        return str.substring(i);
    }

    private Map<String, Object> parseFrontmatter(String yamlContent) {
        try {
            Yaml yaml = new Yaml();
            Object parsed = yaml.load(yamlContent);
            if (!(parsed instanceof Map)) {
                throw new DomainBadRequestException("error.skill.metadata.yaml.notMap");
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) parsed;
            return map;
        } catch (DomainBadRequestException exception) {
            throw exception;
        } catch (Exception exception) {
            Map<String, Object> fallback = parseLooseFrontmatter(yamlContent);
            if (!fallback.isEmpty()) {
                return fallback;
            }
            throw exception;
        }
    }

    private Map<String, Object> parseLooseFrontmatter(String yamlContent) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (String rawLine : yamlContent.split("\\R")) {
            String line = rawLine.trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }

            int separatorIndex = line.indexOf(':');
            if (separatorIndex <= 0) {
                continue;
            }

            String key = line.substring(0, separatorIndex).trim();
            String value = line.substring(separatorIndex + 1).trim();
            if (key.isEmpty()) {
                continue;
            }

            values.put(key, stripWrappingQuotes(value));
        }
        return values;
    }

    private String stripWrappingQuotes(String value) {
        if (value.length() >= 2) {
            boolean wrappedInDoubleQuotes = value.startsWith("\"") && value.endsWith("\"");
            boolean wrappedInSingleQuotes = value.startsWith("'") && value.endsWith("'");
            if (wrappedInDoubleQuotes || wrappedInSingleQuotes) {
                return value.substring(1, value.length() - 1);
            }
        }
        return value;
    }

    private String extractRequiredField(Map<String, Object> frontmatter, String fieldName) {
        Object value = frontmatter.get(fieldName);
        if (value == null) {
            throw new DomainBadRequestException("error.skill.metadata.requiredField.missing", fieldName);
        }
        return value.toString();
    }

    private String extractOptionalField(Map<String, Object> frontmatter, String fieldName) {
        Object value = frontmatter.get(fieldName);
        return value == null ? null : value.toString();
    }

    private String extractNestedOptionalField(Map<String, Object> frontmatter, String objectFieldName, String fieldName) {
        Object nestedValue = frontmatter.get(objectFieldName);
        if (!(nestedValue instanceof Map<?, ?> nestedMap)) {
            return null;
        }
        Object value = nestedMap.get(fieldName);
        return value == null ? null : value.toString();
    }
}
