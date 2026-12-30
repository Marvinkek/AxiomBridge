package dev.marvinkek.axiombridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

class VisualTest {

    @Test
    void outlinesStayOnTheEdgesAndCheap() {
        BoundingBox huge = new BoundingBox(0, 0, 0, 100, 50, 80);
        var points = Outline.edges(huge);
        assertTrue(points.size() < 450, "" + points.size());
        assertTrue(points.contains(new Vector(0, 0, 0)) && points.contains(new Vector(100, 50, 80)));
    }

    @Test
    void resizingMovesOnlyTheFaceLookedAt() {
        BoundingBox box = new BoundingBox(0, 0, 0, 4, 4, 4);
        assertEquals(new BoundingBox(-2, 0, 0, 4, 4, 4), Editor.resized(box, new Vector(-1, 0, 0), 2));
        assertEquals(new BoundingBox(0, 0, 0, 4, 1, 4), Editor.resized(box, new Vector(0, 1, 0), -9));
    }

    @Test
    void shapesFillTheirBox() {
        assertTrue(Edits.inside(Edits.Shape3d.SPHERE, 0, 0, 0));
        assertFalse(Edits.inside(Edits.Shape3d.SPHERE, 0.9, 0.9, 0));
        assertTrue(Edits.inside(Edits.Shape3d.CYLINDER, 0.5, 0.99, 0.5));
        assertTrue(Edits.inside(Edits.Shape3d.PYRAMID, 0.9, -1, 0.9));
        assertFalse(Edits.inside(Edits.Shape3d.PYRAMID, 0.9, 0.5, 0));
    }
}
