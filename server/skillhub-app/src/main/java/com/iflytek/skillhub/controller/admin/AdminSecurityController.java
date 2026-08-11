package com.iflytek.skillhub.controller.admin;

import com.iflytek.skillhub.controller.BaseApiController;
import com.iflytek.skillhub.domain.security.ScannerType;
import com.iflytek.skillhub.domain.security.SecurityAudit;
import com.iflytek.skillhub.domain.security.SecurityAuditRepository;
import com.iflytek.skillhub.domain.security.SecurityScanRequest;
import com.iflytek.skillhub.domain.security.SecurityScanResponse;
import com.iflytek.skillhub.domain.security.SecurityScanService;
import com.iflytek.skillhub.domain.security.SecurityScanner;
import com.iflytek.skillhub.domain.skill.Skill;
import com.iflytek.skillhub.domain.skill.SkillRepository;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionRepository;
import com.iflytek.skillhub.dto.ApiResponse;
import com.iflytek.skillhub.dto.ApiResponseFactory;
import com.iflytek.skillhub.storage.ObjectStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Administrative security controller for triggering async backfill security scans on skills.
 */
@RestController
@RequestMapping("/api/v1/admin/security")
public class AdminSecurityController extends BaseApiController {

    private static final Logger log = LoggerFactory.getLogger(AdminSecurityController.class);
    private static final Path TEMP_DIR = Paths.get("/tmp/skillhub-scans").toAbsolutePath().normalize();

    private final SecurityAuditRepository securityAuditRepository;
    private final SkillVersionRepository skillVersionRepository;
    private final SkillRepository skillRepository;
    private final SecurityScanner securityScanner;
    private final SecurityScanService securityScanService;
    private final ObjectStorageService objectStorageService;

    // In-memory background task status tracker
    private final BackfillTaskState taskState = new BackfillTaskState();

    public AdminSecurityController(ApiResponseFactory responseFactory,
                                   SecurityAuditRepository securityAuditRepository,
                                   SkillVersionRepository skillVersionRepository,
                                   SkillRepository skillRepository,
                                   @Autowired(required = false) SecurityScanner securityScanner,
                                   SecurityScanService securityScanService,
                                   @Autowired(required = false) ObjectStorageService objectStorageService) {
        super(responseFactory);
        this.securityAuditRepository = securityAuditRepository;
        this.skillVersionRepository = skillVersionRepository;
        this.skillRepository = skillRepository;
        this.securityScanner = securityScanner;
        this.securityScanService = securityScanService;
        this.objectStorageService = objectStorageService;
    }

    /**
     * Start an asynchronous backfill security scan. Returns immediately to prevent gateway timeouts.
     */
    @RequestMapping(value = "/backfill-scan", method = {RequestMethod.GET, RequestMethod.POST})
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ApiResponse<Map<String, Object>> startBackfillScan(
            @RequestParam(required = false, defaultValue = "false") boolean force,
            @RequestParam(required = false) Long versionId) {

        if (taskState.isRunning()) {
            Map<String, Object> currentStatus = taskState.toMap();
            currentStatus.put("message", "扫描任务正在后台运行中，请勿重复触发。可访问 /backfill-status 查看实时进度。");
            return ok("response.success.read", currentStatus);
        }

        List<SkillVersion> targetVersions;
        if (versionId != null) {
            targetVersions = skillVersionRepository.findById(versionId).map(List::of).orElse(List.of());
        } else {
            targetVersions = skillVersionRepository.findAll();
        }

        taskState.start(targetVersions.size(), force, versionId);

        // Run in background asynchronously
        CompletableFuture.runAsync(() -> executeBackfillTask(targetVersions, force, versionId));

        Map<String, Object> response = taskState.toMap();
        response.put("message", "存量技能扫描任务已在后台异步启动！可随时访问 /api/v1/admin/security/backfill-status 查看实时进度。");
        return ok("response.success.read", response);
    }

    /**
     * Query the real-time progress and statistics of the backfill security scan task.
     */
    @GetMapping("/backfill-status")
    @PreAuthorize("hasRole('SUPER_ADMIN')")
    public ApiResponse<Map<String, Object>> getBackfillStatus() {
        return ok("response.success.read", taskState.toMap());
    }

    private void executeBackfillTask(List<SkillVersion> targetVersions, boolean force, Long singleVersionId) {
        log.info("Async security scan task started: targetCount={}, force={}, singleVersionId={}",
                targetVersions.size(), force, singleVersionId);

        int scanned = 0;
        int skipped = 0;
        int failed = 0;

        try {
            for (SkillVersion version : targetVersions) {
                taskState.updateCurrentVersion(version.getId(), scanned, skipped, failed);

                SecurityAudit latestAudit = securityAuditRepository
                        .findLatestActiveByVersionIdAndScannerType(version.getId(), ScannerType.SKILL_SCANNER)
                        .orElse(null);

                // Skip already scanned versions unless force=true or targeting single version
                if (!force && singleVersionId == null && latestAudit != null && latestAudit.getScannedAt() != null) {
                    skipped++;
                    taskState.updateProgress(scanned, skipped, failed);
                    continue;
                }

                try {
                    Skill skill = skillRepository.findById(version.getSkillId()).orElse(null);
                    String skillSlug = skill != null ? skill.getSlug() : "unnamed-skill";
                    String summary = skill != null && skill.getSummary() != null ? skill.getSummary() : "Skill summary";

                    Path tempZip = prepareTempZip(version.getSkillId(), version.getId(), version.getVersion(), skillSlug, summary);

                    log.info("Scanning version [{}/{}] versionId={}, slug={}",
                            (scanned + skipped + failed + 1), targetVersions.size(), version.getId(), skillSlug);

                    SecurityScanResponse response = securityScanner.scan(new SecurityScanRequest(
                            UUID.randomUUID().toString(),
                            version.getId(),
                            tempZip.toString(),
                            Map.of()
                    ));

                    if (latestAudit == null) {
                        securityAuditRepository.save(new SecurityAudit(version.getId(), ScannerType.SKILL_SCANNER));
                    }

                    securityScanService.processScanResult(version.getId(), ScannerType.SKILL_SCANNER, response);
                    scanned++;
                    Files.deleteIfExists(tempZip);
                } catch (Exception e) {
                    log.error("Failed to scan versionId={}", version.getId(), e);
                    failed++;
                }

                taskState.updateProgress(scanned, skipped, failed);
            }

            taskState.complete(scanned, skipped, failed);
            log.info("Async security scan task completed successfully: total={}, scanned={}, skipped={}, failed={}",
                    targetVersions.size(), scanned, skipped, failed);
        } catch (Exception e) {
            log.error("Async security scan task encountered unexpected fatal error", e);
            taskState.fail(e.getMessage(), scanned, skipped, failed);
        }
    }

    private Path prepareTempZip(Long skillId, Long versionId, String versionStr, String slug, String summary) throws Exception {
        Files.createDirectories(TEMP_DIR);
        Path tempZip = TEMP_DIR.resolve("backfill-" + versionId + "-" + UUID.randomUUID() + ".zip");
        String bundleKey = String.format("packages/%d/%d/bundle.zip", skillId, versionId);

        if (objectStorageService != null && objectStorageService.exists(bundleKey)) {
            try (InputStream is = objectStorageService.getObject(bundleKey)) {
                Files.copy(is, tempZip, StandardCopyOption.REPLACE_EXISTING);
                return tempZip;
            } catch (Exception e) {
                log.warn("Failed to fetch existing bundle from storage, fallback to synth zip for versionId={}", versionId, e);
            }
        }

        // Build synth zip package
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(baos)) {
            ZipEntry entry = new ZipEntry("SKILL.md");
            zos.putNextEntry(entry);

            String content = String.format("""
                    ---
                    name: "%s"
                    description: "%s"
                    ---
                    # %s
                    Version: %s
                    Summary: %s
                    """, slug, summary.replace("\"", "'"), slug, versionStr, summary);

            zos.write(content.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        Files.write(tempZip, baos.toByteArray());
        return tempZip;
    }

    private static class BackfillTaskState {
        private final AtomicBoolean running = new AtomicBoolean(false);
        private volatile String status = "IDLE"; // IDLE, RUNNING, COMPLETED, FAILED
        private volatile int totalVersions = 0;
        private volatile int scannedCount = 0;
        private volatile int skippedCount = 0;
        private volatile int failedCount = 0;
        private volatile Long currentVersionId = null;
        private volatile boolean force = false;
        private volatile Long targetVersionId = null;
        private volatile Instant startTime = null;
        private volatile Instant endTime = null;
        private volatile String error = null;

        public boolean isRunning() {
            return running.get();
        }

        public synchronized void start(int total, boolean forceMode, Long singleId) {
            running.set(true);
            status = "RUNNING";
            totalVersions = total;
            scannedCount = 0;
            skippedCount = 0;
            failedCount = 0;
            currentVersionId = null;
            force = forceMode;
            targetVersionId = singleId;
            startTime = Instant.now();
            endTime = null;
            error = null;
        }

        public synchronized void updateCurrentVersion(Long versionId, int scanned, int skipped, int failed) {
            currentVersionId = versionId;
            scannedCount = scanned;
            skippedCount = skipped;
            failedCount = failed;
        }

        public synchronized void updateProgress(int scanned, int skipped, int failed) {
            scannedCount = scanned;
            skippedCount = skipped;
            failedCount = failed;
        }

        public synchronized void complete(int scanned, int skipped, int failed) {
            scannedCount = scanned;
            skippedCount = skipped;
            failedCount = failed;
            currentVersionId = null;
            status = "COMPLETED";
            endTime = Instant.now();
            running.set(false);
        }

        public synchronized void fail(String errorMsg, int scanned, int skipped, int failed) {
            scannedCount = scanned;
            skippedCount = skipped;
            failedCount = failed;
            currentVersionId = null;
            status = "FAILED";
            error = errorMsg;
            endTime = Instant.now();
            running.set(false);
        }

        public synchronized Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("status", status);
            map.put("totalVersions", totalVersions);
            map.put("scannedCount", scannedCount);
            map.put("skippedCount", skippedCount);
            map.put("failedCount", failedCount);
            map.put("currentVersionId", currentVersionId);
            map.put("force", force);
            if (targetVersionId != null) {
                map.put("targetVersionId", targetVersionId);
            }
            if (totalVersions > 0) {
                int finished = scannedCount + skippedCount + failedCount;
                double percentage = Math.min(100.0, (finished * 100.0) / totalVersions);
                map.put("progress", String.format("%.1f%%", percentage));
            } else {
                map.put("progress", "0.0%");
            }
            map.put("startTime", startTime != null ? startTime.toString() : null);
            map.put("endTime", endTime != null ? endTime.toString() : null);
            if (error != null) {
                map.put("error", error);
            }
            return map;
        }
    }
}
