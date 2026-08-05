package com.iflytek.skillhub.task;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import com.iflytek.skillhub.service.similarity.SkillSimilarityChecker;
import org.junit.jupiter.api.Test;

import static org.mockito.Mockito.*;

class SkillEmbeddingBatchTaskTest {

    @Test
    void testExecuteBatchVectorizationWhenDisabled() {
        SkillSimilarityProperties properties = new SkillSimilarityProperties();
        properties.setEnabled(false);

        SkillSimilarityChecker checker = mock(SkillSimilarityChecker.class);
        SkillEmbeddingBatchTask task = new SkillEmbeddingBatchTask(properties, checker, null);

        task.executeBatchVectorization();

        verifyNoInteractions(checker);
    }

    @Test
    void testExecuteBatchVectorizationWhenEnabled() {
        SkillSimilarityProperties properties = new SkillSimilarityProperties();
        properties.setEnabled(true);

        SkillSimilarityChecker checker = mock(SkillSimilarityChecker.class);
        when(checker.refreshUnvectorizedSkills(50)).thenReturn(3);

        SkillEmbeddingBatchTask task = new SkillEmbeddingBatchTask(properties, checker, null);
        task.executeBatchVectorization();

        verify(checker, times(1)).refreshUnvectorizedSkills(50);
    }
}
