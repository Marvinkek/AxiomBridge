package dev.marvinkek.axiombridge;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class DisplaysTest {

    private static Vector3f middle(Transformation t) {
        return t.getLeftRotation().transform(new Vector3f(t.getScale()).mul(0.5f)).add(t.getTranslation());
    }

    @Test
    void turningAndResizingKeepTheMiddle() {
        Transformation block = new Transformation(new Vector3f(1, 2, 3), new Quaternionf().rotationZ(0.3f),
                new Vector3f(1, 3, 1), new Quaternionf());
        assertTrue(middle(block).equals(middle(Displays.changed(block, 90, 1.5f, true)), 1e-4f));
    }
}
