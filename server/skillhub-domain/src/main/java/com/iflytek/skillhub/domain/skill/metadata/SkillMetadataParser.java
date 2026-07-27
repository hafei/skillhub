package com.iflytek.skillhub.domain.skill.metadata;

import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import org.yaml.snakeyaml.Yaml;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Parses `SKILL.md` frontmatter and body content into the normalized metadata model used by the
 * publish pipeline.
 */
public class SkillMetadataParser {

    private static final String FRONTMATTER_DELIMITER = "---";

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

            return new SkillMetadata(name, description, version, body, frontmatter);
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
                return new SkillMetadata(name, description, version, cleaned, frontmatter);
            }
        } catch (Exception ignored) {
            // Ignore fallback failure
        }

        throw new DomainBadRequestException("error.skill.metadata.frontmatter.missingStart");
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
