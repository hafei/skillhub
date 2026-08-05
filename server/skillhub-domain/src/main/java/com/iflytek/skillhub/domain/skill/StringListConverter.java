package com.iflytek.skillhub.domain.skill;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

import java.util.ArrayList;
import java.util.List;

/**
 * JPA {@link AttributeConverter} that maps a {@code List<String>} to a JSON array
 * string stored in a {@code TEXT} column.
 *
 * <h3>Storage Format</h3>
 * The column is declared as {@code TEXT} and stores a JSON array, e.g.:
 * <pre>["Alice","Bob"]</pre>
 * An empty list is stored as {@code []}.
 *
 * <h3>Rationale</h3>
 * PostgreSQL {@code TEXT[]} requires JDBC array support which conflicts with
 * Hibernate 6's {@code AttributeConverter} type system (ClassCastException between
 * {@code CustomMutabilityConvertedBasicTypeImpl} and {@code BasicPluralType}).
 * Using a plain {@code TEXT} column with JSON encoding avoids this limitation
 * and works identically in both PostgreSQL and H2 (test) environments.
 *
 * <p>Migration V48 converts the existing {@code TEXT[]} column to {@code TEXT}.
 */
@Converter
public class StringListConverter implements AttributeConverter<List<String>, String> {

    @Override
    public String convertToDatabaseColumn(List<String> attribute) {
        if (attribute == null || attribute.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < attribute.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("\"").append(escapeJson(attribute.get(i))).append("\"");
        }
        sb.append("]");
        return sb.toString();
    }

    @Override
    public List<String> convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank() || dbData.equals("[]")) {
            return new ArrayList<>();
        }
        // Handle legacy PostgreSQL TEXT[] format like: {Alice,Bob} or {"Alice","Bob"}
        if (dbData.startsWith("{")) {
            return parsePgArray(dbData);
        }
        // Parse JSON array format: ["Alice","Bob"]
        return parseJsonArray(dbData);
    }

    private List<String> parseJsonArray(String json) {
        List<String> result = new ArrayList<>();
        // Strip leading/trailing brackets
        String inner = json.trim();
        if (!inner.startsWith("[") || !inner.endsWith("]")) {
            return result;
        }
        inner = inner.substring(1, inner.length() - 1).trim();
        if (inner.isEmpty()) {
            return result;
        }
        // Simple JSON string array parser (no nested objects/arrays)
        int i = 0;
        while (i < inner.length()) {
            if (inner.charAt(i) == '"') {
                int start = i + 1;
                int end = inner.indexOf('"', start);
                while (end > 0 && inner.charAt(end - 1) == '\\') {
                    end = inner.indexOf('"', end + 1);
                }
                if (end < 0) break;
                result.add(unescapeJson(inner.substring(start, end)));
                i = end + 1;
                // Skip comma
                while (i < inner.length() && (inner.charAt(i) == ',' || inner.charAt(i) == ' ')) {
                    i++;
                }
            } else {
                i++;
            }
        }
        return result;
    }

    /**
     * Parse PostgreSQL TEXT[] literal format, e.g. {@code {Alice,Bob}} or {@code {"Alice","Bob"}}.
     * This handles legacy data migrated from V46 before V48 runs.
     */
    private List<String> parsePgArray(String pgArray) {
        List<String> result = new ArrayList<>();
        String inner = pgArray.trim();
        if (!inner.startsWith("{") || !inner.endsWith("}")) {
            return result;
        }
        inner = inner.substring(1, inner.length() - 1).trim();
        if (inner.isEmpty()) {
            return result;
        }
        for (String part : inner.split(",")) {
            String value = part.trim().replaceAll("^\"|\"$", "");
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return result;
    }

    private String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String unescapeJson(String s) {
        return s.replace("\\\"", "\"").replace("\\\\", "\\");
    }
}
