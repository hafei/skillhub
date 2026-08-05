package com.iflytek.skillhub.task;

import com.iflytek.skillhub.config.SkillSimilarityProperties;
import com.iflytek.skillhub.service.similarity.SkillSimilarityChecker;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class SkillEmbeddingBatchTask {

    private static final Logger log = LoggerFactory.getLogger(SkillEmbeddingBatchTask.class);
    private static final String LOCK_KEY = "lock:similarity:reindex";

    private final SkillSimilarityProperties properties;
    private final SkillSimilarityChecker similarityChecker;
    private final RedissonClient redissonClient;

    public SkillEmbeddingBatchTask(
            SkillSimilarityProperties properties,
            SkillSimilarityChecker similarityChecker,
            @Autowired(required = false) RedissonClient redissonClient) {
        this.properties = properties;
        this.similarityChecker = similarityChecker;
        this.redissonClient = redissonClient;
    }

    @Scheduled(fixedDelay = 600000) // Run every 10 minutes
    public void executeBatchVectorization() {
        if (!properties.isEnabled()) {
            return;
        }

        RLock lock = null;
        if (redissonClient != null) {
            lock = redissonClient.getLock(LOCK_KEY);
            if (!lock.tryLock()) {
                log.debug("[EmbeddingBatchTask] Task lock acquired by another node, skipping batch");
                return;
            }
        }

        try {
            log.info("[EmbeddingBatchTask] Checking and backfilling unvectorized stock skills...");
            int processed = similarityChecker.refreshUnvectorizedSkills(50);
            if (processed > 0) {
                log.info("[EmbeddingBatchTask] Successfully vectorized {} stock skills", processed);
            }
        } catch (Exception e) {
            log.error("[EmbeddingBatchTask] Error during batch vectorization execution", e);
        } finally {
            if (lock != null && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
