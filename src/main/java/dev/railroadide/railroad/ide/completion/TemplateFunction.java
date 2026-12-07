package dev.railroadide.railroad.ide.completion;

import java.util.List;

/**
 * Function that a {@link TemplateExpression} can call to compute a live template variable's default value.
 */
@FunctionalInterface
public interface TemplateFunction {
    /**
     * Computes the function's value.
     *
     * @param arguments evaluated arguments, which may be fewer or more than the function uses
     * @return the computed text, or {@code null} or an empty string when there is nothing to insert
     */
    String apply(List<String> arguments);
}
