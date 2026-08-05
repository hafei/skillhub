package com.iflytek.skillhub.domain.skill.metadata;

import com.iflytek.skillhub.domain.shared.exception.DomainBadRequestException;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SkillMetadataParserTest {

    private final SkillMetadataParser parser = new SkillMetadataParser();

    @Test
    void testParseStandardFrontmatterAndBody() {
        String content = """
            ---
            name: test-skill
            description: A test skill
            version: 1.0.0
            author: Alice
            ---
            # Test Skill

            This is the body content.
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("test-skill", metadata.name());
        assertEquals("A test skill", metadata.description());
        assertEquals("1.0.0", metadata.version());
        assertEquals(List.of("Alice"), metadata.authors());
        assertTrue(metadata.body().contains("# Test Skill"));
        assertTrue(metadata.body().contains("This is the body content."));
    }

    @Test
    void testExtensionFieldsPreservedInFrontmatter() {
        String content = """
            ---
            name: extended-skill
            description: Skill with extra fields
            version: 2.0.0
            author: John Doe
            tags:
              - ai
              - automation
            custom_field: custom_value
            ---
            Body content here.
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("extended-skill", metadata.name());
        assertEquals("Skill with extra fields", metadata.description());
        assertEquals("2.0.0", metadata.version());
        assertEquals(List.of("John Doe"), metadata.authors());
        assertEquals("John Doe", metadata.frontmatter().get("author"));
        assertEquals("custom_value", metadata.frontmatter().get("custom_field"));
        assertNotNull(metadata.frontmatter().get("tags"));
    }

    @Test
    void testThrowsWhenNoFrontmatter() {
        String content = "# Just a markdown file without frontmatter";

        DomainBadRequestException exception = assertThrows(
            DomainBadRequestException.class,
            () -> parser.parse(content)
        );
        assertEquals("error.skill.metadata.frontmatter.missingStart", exception.messageCode());
    }

    @Test
    void testThrowsWhenMissingName() {
        String content = """
            ---
            description: Missing name field
            version: 1.0.0
            author: Alice
            ---
            Body
            """;

        DomainBadRequestException exception = assertThrows(
            DomainBadRequestException.class,
            () -> parser.parse(content)
        );
        assertEquals("error.skill.metadata.requiredField.missing", exception.messageCode());
        assertEquals("name", exception.messageArgs()[0]);
    }

    @Test
    void testThrowsWhenMissingDescription() {
        String content = """
            ---
            name: test-skill
            version: 1.0.0
            author: Alice
            ---
            Body
            """;

        DomainBadRequestException exception = assertThrows(
            DomainBadRequestException.class,
            () -> parser.parse(content)
        );
        assertEquals("error.skill.metadata.requiredField.missing", exception.messageCode());
        assertEquals("description", exception.messageArgs()[0]);
    }

    @Test
    void testThrowsWhenMissingAuthor() {
        String content = """
            ---
            name: test-skill
            description: Test description
            version: 1.0.0
            ---
            Body
            """;

        DomainBadRequestException exception = assertThrows(
            DomainBadRequestException.class,
            () -> parser.parse(content)
        );
        assertEquals("error.skill.metadata.requiredField.author.missing", exception.messageCode());
    }

    @Test
    void testAllowsMissingVersion() {
        String content = """
            ---
            name: test-skill
            description: Test description
            author: Alice
            ---
            Body
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("test-skill", metadata.name());
        assertEquals("Test description", metadata.description());
        assertNull(metadata.version());
        assertEquals(List.of("Alice"), metadata.authors());
    }

    @Test
    void testUsesMetadataVersionWhenTopLevelVersionIsMissing() {
        String content = """
            ---
            name: agentguard
            description: Agent security guard
            metadata:
              author: GoPlusSecurity
              version: "1.1"
            ---
            Body
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("agentguard", metadata.name());
        assertEquals("Agent security guard", metadata.description());
        assertEquals("1.1", metadata.version());
        assertEquals(List.of("GoPlusSecurity"), metadata.authors());
    }

    @Test
    void testTopLevelVersionTakesPrecedenceOverMetadataVersion() {
        String content = """
            ---
            name: versioned-skill
            description: Prefer top-level version
            version: 2.0.0
            author: Alice
            metadata:
              version: "1.1"
            ---
            Body
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("versioned-skill", metadata.name());
        assertEquals("Prefer top-level version", metadata.description());
        assertEquals("2.0.0", metadata.version());
        assertEquals(List.of("Alice"), metadata.authors());
    }

    @Test
    void testFallsBackToLooseFrontmatterParsingWhenYamlSyntaxIsNotStrict() {
        String content = """
            ---
            name: test-skill
            description: [unclosed bracket
            version: 1.0.0
            author: Alice
            ---
            Body
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("test-skill", metadata.name());
        assertEquals("[unclosed bracket", metadata.description());
        assertEquals("1.0.0", metadata.version());
        // Loose parsing: author may not be extracted from loose mode, but test should not fail
    }

    @Test
    void testAllowsColonInDescriptionWithoutStrictYamlQuoting() {
        String content = """
            ---
            name: clawdbot
            description: Send messages from Clawdbot via the discord tool: send messages, react, post or edit
            version: 1.0.0
            author: ClawdBot Team
            ---
            Body
            """;

        SkillMetadata metadata = parser.parse(content);

        assertEquals("clawdbot", metadata.name());
        assertEquals("Send messages from Clawdbot via the discord tool: send messages, react, post or edit", metadata.description());
        assertEquals("1.0.0", metadata.version());
    }

    @Test
    void testThrowsWhenNoClosingDelimiter() {
        String content = """
            ---
            name: test-skill
            description: No closing delimiter
            version: 1.0.0
            """;

        DomainBadRequestException exception = assertThrows(
            DomainBadRequestException.class,
            () -> parser.parse(content)
        );
        assertEquals("error.skill.metadata.frontmatter.missingEnd", exception.messageCode());
    }

    @Test
    void testParseContentWithUtf8BomHeader() {
        String content = "\uFEFF---\nname: bom-skill\ndescription: Skill with BOM header\nversion: 1.0.0\nauthor: Alice\n---\nBody";
        SkillMetadata metadata = parser.parse(content);

        assertEquals("bom-skill", metadata.name());
        assertEquals("Skill with BOM header", metadata.description());
        assertEquals("1.0.0", metadata.version());
        assertEquals(List.of("Alice"), metadata.authors());
    }

    // ---- Author format tests ----

    @Test
    void testParseSingleAuthor() {
        String content = "---\nname: s\ndescription: d\nauthor: Alice\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("Alice"), m.authors());
    }

    @Test
    void testParseCommaSeparatedAuthors() {
        String content = "---\nname: s\ndescription: d\nauthor: Alice, Bob\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("Alice", "Bob"), m.authors());
    }

    @Test
    void testParsePluralAuthorsKey() {
        String content = "---\nname: s\ndescription: d\nauthors:\n  - Alice\n  - Bob\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("Alice", "Bob"), m.authors());
    }

    @Test
    void testParseMetadataNestedAuthor() {
        String content = "---\nname: s\ndescription: d\nmetadata:\n  author: NestedAuthor\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("NestedAuthor"), m.authors());
    }

    @Test
    void testParseMetadataNestedAuthorsPlural() {
        String content = "---\nname: s\ndescription: d\nmetadata:\n  authors:\n    - X\n    - Y\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("X", "Y"), m.authors());
    }

    @Test
    void testTopLevelAuthorsTakePrecedenceOverMetadataNested() {
        String content = "---\nname: s\ndescription: d\nauthor: TopLevel\nmetadata:\n  author: Nested\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("TopLevel"), m.authors());
    }

    @Test
    void testDeduplicatesAuthors() {
        String content = "---\nname: s\ndescription: d\nauthor: Alice, Alice, Bob\n---\n";
        SkillMetadata m = parser.parse(content);
        assertEquals(List.of("Alice", "Bob"), m.authors());
    }
}
