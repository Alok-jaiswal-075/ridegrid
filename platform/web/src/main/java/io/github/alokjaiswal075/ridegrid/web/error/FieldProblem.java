package io.github.alokjaiswal075.ridegrid.web.error;

/**
 * One entry of the {@code errors} list in a 400 validation problem.
 *
 * @param field the JSON property path, for example {@code pickup.lat}; the parameter name for query parameters
 */
public record FieldProblem(String field, String message) {
}
