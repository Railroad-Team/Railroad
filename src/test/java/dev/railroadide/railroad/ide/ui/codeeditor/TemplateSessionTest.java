package dev.railroadide.railroad.ide.ui.codeeditor;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TemplateSessionTest {
    // for (int i = 0; i < ; i++) {} with INDEX at 9, 16 and 22, LIMIT at 20 and the end at 29
    private static TemplateSession fori() {
        return new TemplateSession(List.of(
            List.of(range(9, 10), range(16, 17), range(22, 23)),
            List.of(range(20, 20))), 29);
    }

    @Test
    public void editsInTheCurrentStopGrowItAndMoveEverythingAfterIt() {
        TemplateSession session = fori();

        assertTrue(session.edit(9, 1, 5));
        assertEquals(range(9, 14), session.currentRange());
        assertEquals(List.of(range(20, 21), range(26, 27)), session.linkedRanges());
        assertEquals(33, session.endOffset());

        session.replaceLinked(0, 5);
        session.replaceLinked(1, 5);
        assertEquals(List.of(range(20, 25), range(30, 35)), session.linkedRanges());
        assertEquals(41, session.endOffset());

        assertTrue(session.next());
        assertEquals(range(28, 28), session.currentRange());
    }

    @Test
    public void typingIntoAnEmptyStopAtItsBoundaryExtendsThatStop() {
        TemplateSession session = fori();
        assertTrue(session.next());

        assertTrue(session.edit(20, 0, 1));
        assertTrue(session.edit(21, 0, 1));
        assertEquals(range(20, 22), session.currentRange());
        assertEquals(31, session.endOffset());

        session.previous();
        assertEquals(List.of(range(16, 17), range(24, 25)), session.linkedRanges());
    }

    @Test
    public void editsOutsideTheCurrentStopAreRejected() {
        TemplateSession session = fori();

        assertFalse(session.edit(0, 0, 1));
        assertFalse(session.edit(16, 1, 1));
        assertFalse(session.edit(9, 2, 0));
    }

    @Test
    public void staysOnTheFirstStopAndReportsCompletionAfterTheLast() {
        TemplateSession session = fori();

        session.previous();
        assertEquals(range(9, 10), session.currentRange());
        assertTrue(session.next());
        assertFalse(session.next());
        assertEquals(range(20, 20), session.currentRange());
        assertTrue(session.containsInCurrent(20));
        assertFalse(session.containsInCurrent(21));
    }

    @Test
    public void adjacentEmptyStopsAndTheEndKeepTheirOrder() {
        var session = new TemplateSession(List.of(List.of(range(4, 4)), List.of(range(4, 4))), 4);

        assertTrue(session.edit(4, 0, 2));
        assertEquals(range(4, 6), session.currentRange());
        assertEquals(6, session.endOffset());
        assertTrue(session.next());
        assertEquals(range(6, 6), session.currentRange());
    }

    @Test
    public void rejectsOverlappingOrMissingStops() {
        assertThrows(IllegalArgumentException.class, () -> new TemplateSession(List.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> new TemplateSession(List.of(List.of()), 0));
        assertThrows(IllegalArgumentException.class,
            () -> new TemplateSession(List.of(List.of(range(0, 3)), List.of(range(2, 4))), 5));
    }

    private static TemplateSession.Range range(int start, int end) {
        return new TemplateSession.Range(start, end);
    }
}
