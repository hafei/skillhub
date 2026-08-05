package com.iflytek.skillhub.domain.skill.validation;

import com.iflytek.skillhub.domain.skill.metadata.SkillMetadata;
import java.util.List;

public interface SkillSimilarityValidatorPort {

    /**
     * Check skill similarity against existing skills and throw exception if conflict detected.
     */
    void validateSimilarity(List<PackageEntry> entries, SkillMetadata metadata, Long currentSkillId);

    /**
     * Store embedding vector for a newly published skill version.
     */
    boolean saveSkillEmbedding(Long skillId, Long skillVersionId, String namespaceSlug, String skillSlug, List<PackageEntry> entries, SkillMetadata metadata);

    /**
     * Store embedding vector for a published skill version.
     */
    boolean saveSkillEmbeddingFromVersion(Long skillId, Long skillVersionId, String namespaceSlug, String skillSlug);
}
