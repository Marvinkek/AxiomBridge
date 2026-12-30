package dev.marvinkek.axiombridge;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** Draws boxes as dust that only the editing player sees. Dust reaches Bedrock too, display entities would not. */
final class Outline {

    static final Color FIRST = Color.fromRGB(0x40FF60), SECOND = Color.fromRGB(0xFF4050),
            SELECTION = Color.fromRGB(0xFFC020), PREVIEW = Color.fromRGB(0x30D0FF), BRUSH = Color.fromRGB(0xD060FF);
    /** More points than this and the dots spread out, so big selections stay cheap. */
    private static final int MOST = 360;

    private Outline() {
    }

    /** Points along the twelve edges of the box. */
    static List<Vector> edges(BoundingBox box) {
        double[] size = {box.getWidthX(), box.getHeight(), box.getWidthZ()};
        double spacing = Math.max(0.5, 4 * (size[0] + size[1] + size[2]) / MOST);
        Vector min = box.getMin();
        List<Vector> points = new ArrayList<>();
        for (int axis = 0; axis < 3; axis++) {
            int a = (axis + 1) % 3;
            int b = (axis + 2) % 3;
            int steps = (int) Math.ceil(size[axis] / spacing);
            for (int corner = 0; corner < 4; corner++) {
                for (int i = 0; i <= steps; i++) {
                    double[] at = new double[3];
                    at[axis] = size[axis] * i / steps;
                    at[a] = (corner & 1) * size[a];
                    at[b] = (corner >> 1) * size[b];
                    points.add(new Vector(min.getX() + at[0], min.getY() + at[1], min.getZ() + at[2]));
                }
            }
        }
        return points;
    }

    static void draw(Player player, BoundingBox box, Color color, float size) {
        Particle.DustOptions dust = new Particle.DustOptions(color, size);
        Vector eye = player.getEyeLocation().toVector();
        for (Vector point : edges(box)) {
            if (point.distanceSquared(eye) < 96 * 96) {
                player.spawnParticle(Particle.DUST, point.getX(), point.getY(), point.getZ(), 1, 0, 0, 0, 0, dust, true);
            }
        }
    }
}
