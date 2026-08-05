package com.iflytek.skillhub.controller.admin;

import com.iflytek.skillhub.controller.BaseApiController;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.service.similarity.SkillSimilarityChecker;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Admin controller for managing skill similarity vectorization and reindexing.
 */
@RestController
@RequestMapping("/api/v1/admin/similarity")
public class AdminSimilarityController extends BaseApiController {

    private final SkillSimilarityChecker similarityChecker;

    public AdminSimilarityController(SkillSimilarityChecker similarityChecker,
                                       ApiResponseFactory responseFactory) {
        super(responseFactory);
        this.similarityChecker = similarityChecker;
    }

    /**
     * Manually trigger batch vectorization and reindexing for unvectorized stock skills.
     */
    @PostMapping("/reindex")
    public ApiResponse<Map<String, Object>> triggerReindex(
            @RequestParam(name = "batchSize", defaultValue = "50") int batchSize) {
        int processedCount = similarityChecker.refreshUnvectorizedSkills(batchSize);
        return ok("Batch vectorization finished", Map.of("processedCount", processedCount));
    }
}
