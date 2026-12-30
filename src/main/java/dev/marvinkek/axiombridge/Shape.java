package dev.marvinkek.axiombridge;

import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * One box of a block display, converted to Bedrock geometry. The transformation is baked into the box because the
 * Geyser extension scales after rotating, Java scales first, and tilted, stretched parts would be sheared.
 *
 * <p>Geometry space: pixels relative to the display entity, which GeyserDisplayEntity places half a block lower.
 * Z and the X and Y rotations are mirrored compared to the world.
 */
record Shape(float[] origin, float[] size, float[] pivot, float[] rotation) {

    /**
     * @param from box corner in block units, 0 to 1
     * @param to opposite corner
     * @param translation, left, scale, right the display's transformation
     * shortcut: a right rotation combined with uneven scale would need shear, Bedrock cubes cannot do that.
     */
    static Shape of(Vector3f from, Vector3f to, Vector3f translation, Quaternionf left, Vector3f scale,
            Quaternionf right) {
        Vector3f middle = new Vector3f(from).add(to).mul(0.5f);
        right.transform(middle).mul(scale);
        left.transform(middle).add(translation);
        Vector3f size = new Vector3f(to).sub(from).mul(scale).mul(16);
        float[] centre = {middle.x * 16, (middle.y + 0.5f) * 16, -middle.z * 16};
        Vector3f euler = new Quaternionf(left).mul(right).normalize().getEulerAnglesZYX(new Vector3f());
        return new Shape(
                new float[] {centre[0] - size.x / 2, centre[1] - size.y / 2, centre[2] - size.z / 2},
                new float[] {size.x, size.y, size.z},
                centre,
                new float[] {degrees(euler.x), degrees(-euler.y), degrees(-euler.z)});
    }

    private static float degrees(float radians) {
        return Math.round(Math.toDegrees(radians) * 1000) / 1000f + 0f;
    }
}
