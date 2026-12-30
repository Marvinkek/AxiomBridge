package dev.marvinkek.axiombridge;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class EditorTest {

    @Test
    void movesAlongTheAxisThePlayerLooksAt() {
        assertEquals(new Vector(-1, 0, 0), Editor.step(new Vector(-0.8, 0.3, 0.5)));
        assertEquals(new Vector(0, -1, 0), Editor.step(new Vector(0.1, -0.9, 0.2)));
        assertEquals(new Vector(0, 0, 1), Editor.step(new Vector(0.2, 0.1, 0.9)));
    }
}
