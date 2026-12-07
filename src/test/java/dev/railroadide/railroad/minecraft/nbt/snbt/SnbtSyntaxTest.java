package dev.railroadide.railroad.minecraft.nbt.snbt;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtSyntaxTest {
    @Test
    public void comparesReleasesAndTheirPreviews() {
        for (String version : List.of("1.7.10", "1.20.1", "1.21", "1.21.4", "1.21.4-rc3", "1.14_combat-212796")) {
            assertFalse(SnbtSyntax.HEXADECIMAL_NUMBER.isReadableBy(version), version);
            assertTrue(SnbtSyntax.NUMBER_LIKE_TEXT.isReadableBy(version), version);
        }

        for (String version : List.of("1.21.5", "1.21.5-pre1", "1.21.10", "26.1", "26.1.2", "26.1-snapshot-3")) {
            assertTrue(SnbtSyntax.HEXADECIMAL_NUMBER.isReadableBy(version), version);
            assertFalse(SnbtSyntax.NUMBER_LIKE_TEXT.isReadableBy(version), version);
        }
    }

    @Test
    public void comparesSnapshotsWithTheOneThatChangedTheSyntax() {
        assertFalse(SnbtSyntax.MIXED_LIST.isReadableBy("25w03a"));
        assertTrue(SnbtSyntax.MIXED_LIST.isReadableBy("25w04a"));
        assertFalse(SnbtSyntax.HEXADECIMAL_NUMBER.isReadableBy("25w08a"));
        assertTrue(SnbtSyntax.HEXADECIMAL_NUMBER.isReadableBy("25w09b"));
        assertFalse(SnbtSyntax.OPERATION.isReadableBy("25w09b"));
        assertTrue(SnbtSyntax.OPERATION.isReadableBy("25w14craftmine"));
        assertTrue(SnbtSyntax.BOOLEAN_ARRAY_ELEMENT.isReadableBy("24w14potato"));
    }

    @Test
    public void acceptsEverythingForUnknownVersions() {
        for (String version : List.of("", "b1.7.3", "latest", "${minecraft_version}")) {
            for (SnbtSyntax syntax : SnbtSyntax.values()) {
                assertTrue(syntax.isReadableBy(version), version);
            }
        }
    }
}
