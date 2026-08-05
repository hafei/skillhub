package com.iflytek.skillhub.domain.skill.similarity;

import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;

public class SkillSimilarityConflictException extends DomainBadRequestException {

    private final String namespaceSlug;
    private final String skillSlug;
    private final double similarityScore;

    public SkillSimilarityConflictException(String namespaceSlug, String skillSlug, double similarityScore) {
        super("error.skill.similarity.conflict", namespaceSlug, skillSlug, Math.round(similarityScore * 1000.0) / 10.0);
        this.namespaceSlug = namespaceSlug;
        this.skillSlug = skillSlug;
        this.similarityScore = similarityScore;
    }

    public String getNamespaceSlug() {
        return namespaceSlug;
    }

    public String getSkillSlug() {
        return skillSlug;
    }

    public double getSimilarityScore() {
        return similarityScore;
    }
}
