package com.iflytek.skillhub.controller.portal;

import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.iflytek.skillhub.domain.skill.validation.PackageEntry;
import org.mockito.ArgumentMatchers;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.iflytek.skillhub.TestRedisConfig;
import com.iflytek.skillhub.auth.device.DeviceAuthService;
import com.iflytek.skillhub.auth.rbac.PlatformPrincipal;
import com.iflytek.skillhub.domain.namespace.NamespaceMemberRepository;
import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import com.iflytek.skillhub.domain.skill.SkillVersion;
import com.iflytek.skillhub.domain.skill.SkillVersionStatus;
import com.iflytek.skillhub.domain.skill.SkillVisibility;
import com.iflytek.skillhub.domain.skill.service.SkillPublishService;
import com.iflytek.skillhub.metrics.SkillHubMetrics;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestRedisConfig.class)
class SkillPublishControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private SkillPublishService skillPublishService;

    @MockBean
    private NamespaceMemberRepository namespaceMemberRepository;

    @MockBean
    private DeviceAuthService deviceAuthService;

    @MockBean
    private SkillHubMetrics skillHubMetrics;

    @Test
    void publish_recordsMetricsAfterSuccess() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"),
            ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"),
            eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")),
            eq(false)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1",
            "publisher",
            "publisher@example.com",
            "",
            "local",
            Set.of("SUPER_ADMIN")
        );
        var auth = new UsernamePasswordAuthenticationToken(
            principal,
            null,
            List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))
        );

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "skill.zip",
            "application/zip",
            buildZipBytes()
        );

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.skillId").value(12))
            .andExpect(jsonPath("$.data.slug").value("demo-skill"));

        verify(skillHubMetrics).incrementSkillPublish("global", "PENDING_REVIEW");
    }

    @Test
    void publish_passesWarningConfirmationFlag() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"),
            ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"),
            eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")),
            eq(true)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1",
            "publisher",
            "publisher@example.com",
            "",
            "local",
            Set.of("SUPER_ADMIN")
        );
        var auth = new UsernamePasswordAuthenticationToken(
            principal,
            null,
            List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN"))
        );

        MockMultipartFile file = new MockMultipartFile(
            "file",
            "skill.zip",
            "application/zip",
            buildZipBytes()
        );

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .param("confirmWarnings", "true")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void publish_nestedSkillMdReturnsWarningForIgnoredFiles() throws Exception {
        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "skill.zip", "application/zip",
            buildZipWithNestedSkillMd());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.msg").value(
                org.hamcrest.Matchers.containsString("stray.txt")));

        verify(skillPublishService, never()).publishFromEntries(
            eq("global"), anyList(), eq("usr_1"),
            eq(SkillVisibility.PUBLIC), eq(Set.of("SUPER_ADMIN")), eq(false));
    }

    @Test
    void publish_nestedSkillMdSucceedsWithConfirmWarnings() throws Exception {
        SkillVersion version = new SkillVersion(12L, "1.0.0", "usr_1");
        version.setStatus(SkillVersionStatus.PENDING_REVIEW);
        version.setFileCount(1);
        version.setTotalSize(128L);
        ReflectionTestUtils.setField(version, "id", 34L);

        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(true)))
            .willReturn(new SkillPublishService.PublishResult(12L, "demo-skill", version));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "skill.zip", "application/zip",
            buildZipWithNestedSkillMd());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .param("confirmWarnings", "true")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0));
    }

    private byte[] buildZipBytes() throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("SKILL.md"));
            zip.write("""
                ---
                name: Demo Skill
                version: 1.0.0
                ---
                """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    private byte[] buildZipWithNestedSkillMd() throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("my-skill/SKILL.md"));
            zip.write("""
                ---
                name: Demo Skill
                version: 1.0.0
                ---
                """.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("stray.txt"));
            zip.write("ignored file".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    @Test
    void publish_batchFormat1SubdirectoriesSucceeds() throws Exception {
        SkillVersion v1 = new SkillVersion(101L, "1.0.0", "usr_1");
        v1.setStatus(SkillVersionStatus.PUBLISHED);
        v1.setFileCount(1);
        v1.setTotalSize(100L);

        SkillVersion v2 = new SkillVersion(102L, "1.0.0", "usr_1");
        v2.setStatus(SkillVersionStatus.PUBLISHED);
        v2.setFileCount(1);
        v2.setTotalSize(200L);

        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(false)))
            .willReturn(new SkillPublishService.PublishResult(101L, "skill1", v1))
            .willReturn(new SkillPublishService.PublishResult(102L, "skill2", v2));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "batch.zip", "application/zip", buildFormat1BatchZip());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.slug").value("batch-upload (2 skills)"))
            .andExpect(jsonPath("$.data.items.length()").value(2));
    }

    private byte[] buildFormat1BatchZip() throws Exception {
        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("skill1/SKILL.md"));
            zip.write("---\nname: Skill 1\n---\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("skill2/SKILL.md"));
            zip.write("---\nname: Skill 2\n---\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    @Test
    void publish_batchFormat2NestedZipsSucceeds() throws Exception {
        SkillVersion v1 = new SkillVersion(201L, "1.0.0", "usr_1");
        v1.setStatus(SkillVersionStatus.PUBLISHED);
        v1.setFileCount(1);
        v1.setTotalSize(150L);

        SkillVersion v2 = new SkillVersion(202L, "1.0.0", "usr_1");
        v2.setStatus(SkillVersionStatus.PUBLISHED);
        v2.setFileCount(1);
        v2.setTotalSize(250L);

        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(false)))
            .willReturn(new SkillPublishService.PublishResult(201L, "sub1", v1))
            .willReturn(new SkillPublishService.PublishResult(202L, "sub2", v2));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "nested_batch.zip", "application/zip", buildFormat2BatchZip());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.slug").value("batch-upload (2 skills)"))
            .andExpect(jsonPath("$.data.items.length()").value(2))
            .andExpect(jsonPath("$.data.items[0].slug").value("sub1"))
            .andExpect(jsonPath("$.data.items[1].slug").value("sub2"));
    }

    private byte[] buildFormat2BatchZip() throws Exception {
        byte[] subZip1 = buildZipBytes();
        byte[] subZip2 = buildZipBytes();

        try (ByteArrayOutputStream output = new ByteArrayOutputStream();
             ZipOutputStream zip = new ZipOutputStream(output, StandardCharsets.UTF_8)) {
            zip.putNextEntry(new ZipEntry("skill1.zip"));
            zip.write(subZip1);
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("skill2.zip"));
            zip.write(subZip2);
            zip.closeEntry();
            zip.finish();
            return output.toByteArray();
        }
    }

    @Test
    void publish_batchMultipleSkills_skipsDuplicateSkillsAndPublishesNonDuplicates() throws Exception {
        SkillVersion v2 = new SkillVersion(202L, "1.0.0", "usr_1");
        v2.setStatus(SkillVersionStatus.PUBLISHED);
        v2.setFileCount(1);
        v2.setTotalSize(250L);

        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(false)))
            .willThrow(new DomainBadRequestException("error.skill.version.exists", "1.0.0"))
            .willReturn(new SkillPublishService.PublishResult(202L, "sub2", v2));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "nested_batch.zip", "application/zip", buildFormat2BatchZip());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andExpect(jsonPath("$.data.slug").value("batch-upload (1 skills)"))
            .andExpect(jsonPath("$.data.items.length()").value(1))
            .andExpect(jsonPath("$.data.items[0].slug").value("sub2"));
    }

    @Test
    void publish_batchMultipleSkills_allDuplicatesThrowsException() throws Exception {
        given(skillPublishService.publishFromEntries(
            eq("global"), ArgumentMatchers.<List<PackageEntry>>any(),
            eq("usr_1"), eq(SkillVisibility.PUBLIC),
            eq(Set.of("SUPER_ADMIN")), eq(false)))
            .willThrow(new DomainBadRequestException("error.skill.version.exists", "1.0.0"));

        PlatformPrincipal principal = new PlatformPrincipal(
            "usr_1", "publisher", "publisher@example.com", "", "local", Set.of("SUPER_ADMIN"));
        var auth = new UsernamePasswordAuthenticationToken(
            principal, null, List.of(new SimpleGrantedAuthority("ROLE_SUPER_ADMIN")));

        MockMultipartFile file = new MockMultipartFile(
            "file", "nested_batch.zip", "application/zip", buildFormat2BatchZip());

        mockMvc.perform(multipart("/api/v1/skills/global/publish")
                .file(file)
                .param("visibility", "PUBLIC")
                .with(authentication(auth))
                .with(csrf()))
            .andExpect(status().isBadRequest());
    }
}
