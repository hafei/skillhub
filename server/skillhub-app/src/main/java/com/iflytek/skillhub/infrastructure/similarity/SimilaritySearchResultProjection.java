package com.iflytek.skillhub.infrastructure.similarity;

public interface SimilaritySearchResultProjection {
    Long getSkillId();
    Long getSkillVersionId();
    String getNamespaceSlug();
    String getSkillSlug();
    Double getSimilarityScore();
}
