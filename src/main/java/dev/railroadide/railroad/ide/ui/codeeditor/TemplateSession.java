package dev.railroadide.railroad.ide.ui.codeeditor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Document ranges of an expanded template's tab stops, kept up to date while the template is being filled in.
 * <p>
 * The session is positioned on one stop at a time. Only the first occurrence of that stop is edited directly; its
 * other occurrences are linked and are replaced with the first occurrence's text by the editor, which reports each
 * replacement with {@link #replaceLinked(int, int)}. Any other edit ends the session.
 */
public final class TemplateSession {
    private final List<List<Occurrence>> stops;
    private final List<Occurrence> all;
    private final Occurrence end;
    private int current;

    /**
     * Starts a session positioned on the first stop.
     *
     * @param stops document ranges of each stop's occurrences in visiting order, each list in document order
     * @param endOffset document offset at which the caret is placed after the last stop
     * @throws IllegalArgumentException if there is no stop, a stop has no occurrence or ranges overlap
     */
    public TemplateSession(List<List<Range>> stops, int endOffset) {
        if (stops.isEmpty() || stops.stream().anyMatch(List::isEmpty))
            throw new IllegalArgumentException("Template session needs at least one occurrence of every stop");

        this.stops = new ArrayList<>();
        this.all = new ArrayList<>();
        for (List<Range> ranges : stops) {
            List<Occurrence> occurrences = new ArrayList<>();
            for (Range range : ranges) {
                var occurrence = new Occurrence(range.start(), range.end());
                occurrences.add(occurrence);
                all.add(occurrence);
            }

            this.stops.add(occurrences);
        }

        end = new Occurrence(endOffset, endOffset);
        all.add(end);
        all.sort(Comparator.<Occurrence>comparingInt(occurrence -> occurrence.start)
            .thenComparingInt(occurrence -> occurrence.end)
            .thenComparingInt(occurrence -> occurrence == end ? 1 : 0));
        for (int index = 1; index < all.size(); index++) {
            if (all.get(index).start < all.get(index - 1).end)
                throw new IllegalArgumentException("Template stop ranges must not overlap");
        }
    }

    /**
     * Returns the first occurrence of the current stop, which is the one being edited.
     *
     * @return the current stop's editable range
     */
    public Range currentRange() {
        return stops.get(current).getFirst().range();
    }

    /**
     * Returns the occurrences of the current stop that mirror its first occurrence.
     *
     * @return linked ranges in document order
     */
    public List<Range> linkedRanges() {
        List<Occurrence> occurrences = stops.get(current);
        return occurrences.subList(1, occurrences.size()).stream().map(Occurrence::range).toList();
    }

    /**
     * Returns the document offset at which the caret is placed after the last stop.
     *
     * @return the final caret offset
     */
    public int endOffset() {
        return end.start;
    }

    /**
     * Returns whether an offset lies within the current stop's editable range, including its boundaries.
     *
     * @param offset document offset
     * @return whether the offset belongs to the current stop
     */
    public boolean containsInCurrent(int offset) {
        Range range = currentRange();
        return offset >= range.start() && offset <= range.end();
    }

    /**
     * Records an edit typed by the user.
     *
     * @param position document offset at which the edit starts
     * @param removedLength length of the removed text
     * @param insertedLength length of the inserted text
     * @return whether the edit lies within the current stop's editable range; otherwise the session must end
     */
    public boolean edit(int position, int removedLength, int insertedLength) {
        Occurrence target = stops.get(current).getFirst();
        if (position < target.start || position + removedLength > target.end)
            return false;

        apply(target, insertedLength - removedLength);
        return true;
    }

    /**
     * Records that a linked occurrence of the current stop was replaced with new text.
     *
     * @param index index of the occurrence within {@link #linkedRanges()}
     * @param length length of the text that now occupies the occurrence
     */
    public void replaceLinked(int index, int length) {
        Occurrence target = stops.get(current).get(index + 1);
        apply(target, length - (target.end - target.start));
    }

    /**
     * Moves to the next stop.
     *
     * @return whether there was a next stop; otherwise the session is complete
     */
    public boolean next() {
        if (current + 1 >= stops.size())
            return false;

        current++;
        return true;
    }

    /**
     * Moves to the previous stop, staying on the first stop.
     */
    public void previous() {
        current = Math.max(0, current - 1);
    }

    private void apply(Occurrence target, int delta) {
        int order = all.indexOf(target);
        target.end += delta;
        for (int index = order + 1; index < all.size(); index++) {
            Occurrence occurrence = all.get(index);
            occurrence.start += delta;
            occurrence.end += delta;
        }
    }

    /**
     * A range of document offsets.
     *
     * @param start inclusive start offset
     * @param end exclusive end offset
     */
    public record Range(int start, int end) {
        /**
         * Validates the bounds.
         *
         * @param start inclusive start offset
         * @param end exclusive end offset
         * @throws IllegalArgumentException if the range is negative or reversed
         */
        public Range {
            if (start < 0 || end < start)
                throw new IllegalArgumentException("Range bounds are invalid");
        }
    }

    private static final class Occurrence {
        private int start;
        private int end;

        private Occurrence(int start, int end) {
            this.start = start;
            this.end = end;
        }

        private Range range() {
            return new Range(start, end);
        }
    }
}
