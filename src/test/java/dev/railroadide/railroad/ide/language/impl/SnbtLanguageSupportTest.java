package dev.railroadide.railroad.ide.language.impl;

import dev.railroadide.railroad.ide.language.LanguageCapabilities;
import dev.railroadide.railroad.ide.language.LanguageSupportRegistry;
import dev.railroadide.railroad.ide.language.LanguageSupports;
import dev.railroadide.railroad.ide.sst.provider.api.CapabilityRegistry;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSession;
import dev.railroadide.railroad.ide.sst.provider.api.LanguageSessionContext;
import dev.railroadide.railroad.ide.sst.provider.api.SstCapabilities;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

public class SnbtLanguageSupportTest {
    @Test
    public void matchesSnbtFilesOnly() {
        var support = new SnbtLanguageSupport();
        assertTrue(support.supports(Path.of("structure.snbt")));
        assertFalse(support.supports(Path.of("level.nbt")));
        assertFalse(support.supports(Path.of("data.json")));
    }

    @Test
    public void providesHighlightingAndDiagnostics() {
        LanguageSession session = new SnbtLanguageSupport().openSession(
            new LanguageSessionContext(Path.of("."), "", CapabilityRegistry.empty()));
        assertTrue(session.capability(LanguageCapabilities.HIGHLIGHTING).isPresent());
        assertTrue(session.capability(SstCapabilities.DIAGNOSTICS).isPresent());
    }

    @Test
    public void isRegisteredAsABuiltInLanguage() {
        LanguageSupports.initialize();
        assertEquals("snbt", LanguageSupportRegistry.resolveLanguageId(Path.of("structure.snbt")));
        assertInstanceOf(SnbtLanguageSupport.class, LanguageSupportRegistry.get("snbt").orElseThrow());
    }
}
