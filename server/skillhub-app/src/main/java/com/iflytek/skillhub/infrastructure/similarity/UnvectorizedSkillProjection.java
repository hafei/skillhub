package com.iflytek.skillhub.infrastructure.similarity;

public interface UnvectorizedSkillProjection {
    Long getVersionId();
    Long getSkillId();
    String getNamespaceSlug();
    String getSkillSlug();
}
