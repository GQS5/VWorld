package studio.vack.vworld.portal;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigEditorTest {

    @Test
    void replacesValueAndKeepsSurroundingDocumentation() {
        String raw = """
                # VWorld configuration
                settings:
                  # Close the End to players.
                  # Toggle at runtime with: /vworld portal end <open|close>
                  block-end-portals: false

                  # Close the Nether.
                  block-nether-portals: false
                """;
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);

        assertTrue(updated.contains("  # Close the End to players."));
        assertTrue(updated.contains("  # Toggle at runtime with: /vworld portal end <open|close>"));
        assertTrue(updated.contains("  block-end-portals: true"));
        assertTrue(updated.contains("  block-nether-portals: false"), "unrelated key must be untouched");
        assertTrue(updated.startsWith("# VWorld configuration"));
    }

    @Test
    void keepsInlineCommentAndIndentation() {
        String raw = "settings:\n    block-end-portals: false    # keep me\n";
        assertEquals("settings:\n    block-end-portals: true # keep me\n",
                ConfigEditor.setBoolean(raw, "block-end-portals", true));
    }

    @Test
    void preservesCrlfLineEndings() {
        String raw = "settings:\r\n  block-end-portals: false\r\n  block-nether-portals: true\r\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);
        assertEquals("settings:\r\n  block-end-portals: true\r\n  block-nether-portals: true\r\n", updated);
        assertTrue(!updated.replace("\r\n", "").contains("\n"), "no bare LF may remain");
    }

    @Test
    void preservesMissingTrailingNewline() {
        String raw = "settings:\n  block-end-portals: false";
        assertEquals("settings:\n  block-end-portals: true",
                ConfigEditor.setBoolean(raw, "block-end-portals", true));
    }

    @Test
    void insertsMissingKeyUnderSettings() {
        String raw = "# config\nsettings:\n  void-spawn-y: 80\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);
        assertEquals("# config\nsettings:\n  block-end-portals: true\n  void-spawn-y: 80\n", updated);
    }

    @Test
    void createsSettingsSectionWhenAbsent() {
        String raw = "# config\nauto-update: false\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);
        assertEquals("# config\nauto-update: false\nsettings:\n  block-end-portals: true\n", updated);
    }

    @Test
    void doesNotTouchLookalikeKeys() {
        String raw = "settings:\n  my-block-end-portals: true\n  block-end-portals-old: true\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);
        assertTrue(updated.contains("  my-block-end-portals: true"));
        assertTrue(updated.contains("  block-end-portals-old: true"));
        assertTrue(updated.contains("  block-end-portals: true"));
    }

    @Test
    void replacesQuotedScalarWithoutLeavingQuotes() {
        String raw = "settings:\n  block-end-portals: \"false\"\n";
        assertEquals("settings:\n  block-end-portals: true\n",
                ConfigEditor.setBoolean(raw, "block-end-portals", true));
    }

    @Test
    void doesNotReplaceTheSameKeyOutsideSettings() {
        String raw = "other:\n  block-end-portals: false\nsettings:\n  block-end-portals: false\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);

        assertTrue(updated.contains("other:\n  block-end-portals: false"),
                "a key outside settings must never be edited");
        assertTrue(updated.contains("settings:\n  block-end-portals: true"));
    }

    @Test
    void insertsUnderSettingsWhenTheKeyOnlyExistsElsewhere() {
        String raw = "other:\n  block-end-portals: false\nsettings:\n  void-spawn-y: 80\n";
        String updated = ConfigEditor.setBoolean(raw, "block-end-portals", true);

        assertTrue(updated.contains("other:\n  block-end-portals: false"));
        assertTrue(updated.contains("settings:\n  block-end-portals: true\n  void-spawn-y: 80"));
    }
}
