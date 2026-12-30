package dev.marvinkek.axiombridge;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class ShapeTest {

    @Test
    void aPlainBlockStandsNorthEastUpOfItsDisplay() {
        Shape shape = Shape.of(new Vector3f(), new Vector3f(1), new Vector3f(), new Quaternionf(), new Vector3f(1),
                new Quaternionf());
        assertArrayEquals(new float[] {0, 8, -16}, shape.origin(), 1e-4f);
        assertArrayEquals(new float[] {16, 16, 16}, shape.size(), 1e-4f);
    }

    @Test
    void stretchComesBeforeTilt() {
        // A pole twice as tall, laid down around z: it must stay thin and long, not be sheared.
        Shape shape = Shape.of(new Vector3f(), new Vector3f(0.25f, 1, 0.25f), new Vector3f(),
                new Quaternionf().rotationZ((float) Math.PI / 2), new Vector3f(1, 2, 1), new Quaternionf());
        assertArrayEquals(new float[] {4, 32, 4}, shape.size(), 1e-4f);
        assertArrayEquals(new float[] {0, 0, -90}, shape.rotation(), 1e-3f);
        assertArrayEquals(new float[] {-16, 10, -2}, shape.pivot(), 1e-3f);
    }
}
