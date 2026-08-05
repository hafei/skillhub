package com.iflytek.skillhub.domain.skill.metadata;

import java.util.List;
import java.util.Map;

/**
 * Normalized representation of a parsed {@code SKILL.md} frontmatter block.
 *
 * <p>{@code authors} is the canonical author list extracted from the
 * {@code author} or {@code authors} frontmatter key. It is always non-null
 * but may be empty for legacy skills that were published before author
 * validation was enforced.
 */
public record SkillMetadata(
    String name,
    String description,
    String version,
    List<String> authors,
    String body,
    Map<String, Object> frontmatter
) {}
