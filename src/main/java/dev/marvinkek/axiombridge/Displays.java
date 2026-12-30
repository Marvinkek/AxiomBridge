package dev.marvinkek.axiombridge;

import java.util.Comparator;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Picking and changing single displays. */
final class Displays {

    private static final double REACH = 16;

    private Displays() {
    }

    /** Where the middle of a display is seen: a block display is drawn from its corner. */
    static Vector middle(Display display) {
        Transformation t = display.getTransformation();
        Vector3f offset = new Vector3f(t.getTranslation());
        if (display instanceof BlockDisplay) {
            offset.add(t.getLeftRotation().transform(new Vector3f(t.getScale()).mul(0.5f)));
        }
        return display.getLocation().toVector().add(new Vector(offset.x, offset.y, offset.z));
    }

    /** The saved display closest to the line of sight, or null. */
    static Display lookedAt(Player player) {
        Vector eye = player.getEyeLocation().toVector();
        Vector look = player.getEyeLocation().getDirection();
        return player.getWorld().getEntitiesByClass(Display.class).stream()
                .filter(display -> display.isPersistent())
                .filter(display -> {
                    Vector to = middle(display).subtract(eye);
                    double along = to.dot(look);
                    return along > 0 && along < REACH && to.subtract(look.clone().multiply(along)).length() < 1.2;
                })
                .min(Comparator.comparingDouble(display -> {
                    Vector to = middle(display).subtract(eye);
                    return to.clone().subtract(look.clone().multiply(to.dot(look))).length();
                }))
                .orElse(null);
    }

    /** Turns around the vertical and resizes, keeping the middle where it is. */
    static Transformation changed(Transformation t, float degrees, float factor, boolean fromCorner) {
        Quaternionf left = new Quaternionf().rotationY((float) Math.toRadians(degrees)).mul(t.getLeftRotation());
        Vector3f scale = new Vector3f(t.getScale()).mul(factor);
        Vector3f translation = new Vector3f(t.getTranslation());
        if (fromCorner) {
            translation.add(t.getLeftRotation().transform(new Vector3f(t.getScale()).mul(0.5f)))
                    .sub(left.transform(new Vector3f(scale).mul(0.5f)));
        }
        return new Transformation(translation, left, scale, t.getRightRotation());
    }

    static BoundingBox block(Display display) {
        return BoundingBox.of(display.getLocation().getBlock());
    }
}
