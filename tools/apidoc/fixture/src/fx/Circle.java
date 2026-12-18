package fx;

import fxsupport.Nullable;

/**
 * A circle.
 *
 * @param radius the radius
 * @param label an optional name
 */
public record Circle(double radius, @Nullable String label) implements Shape {
    @Override
    public double area() {
        return Math.PI * radius * radius;
    }
}
