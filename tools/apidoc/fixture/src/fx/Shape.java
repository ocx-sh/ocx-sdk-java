package fx;

/** A closed figure with an area. */
public interface Shape {
    /**
     * Measures the figure.
     *
     * @return the area in square units
     */
    double area();

    /**
     * Describes the figure in one line.
     *
     * @return the description, never {@code null}
     */
    default String describe() {
        return "shape";
    }
}
