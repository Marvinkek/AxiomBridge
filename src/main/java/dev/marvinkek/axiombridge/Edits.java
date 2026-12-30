package dev.marvinkek.axiombridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Display;
import org.bukkit.entity.EntitySnapshot;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/** The edits themselves, on a box of blocks and the displays in it. */
final class Edits {

    private Edits() {
    }

    /** Everything in a box at one moment, to put it back later. */
    record Snapshot(World world, BoundingBox box, Structure blocks, List<Placed> displays) {

        void restore() {
            Edits.displays(world, box).forEach(Display::remove);
            place(blocks, world, box.getMin());
            displays.forEach(placed -> placed.display.createEntity(placed.at));
        }

        Snapshot again() {
            return snapshot(world, box);
        }
    }

    record Placed(EntitySnapshot display, Location at) {
    }

    static Snapshot snapshot(World world, BoundingBox box) {
        return new Snapshot(world, box, copy(world, box), displays(world, box).stream()
                .map(display -> new Placed(display.createSnapshot(), display.getLocation())).toList());
    }

    private static List<Display> displays(World world, BoundingBox box) {
        return new ArrayList<>(world.getEntitiesByClass(Display.class).stream()
                .filter(display -> display.isPersistent() && box.contains(display.getLocation().toVector()))
                .toList());
    }

    static Structure copy(World world, BoundingBox box) {
        Structure structure = Bukkit.getStructureManager().createStructure();
        structure.fill(box.getMin().toLocation(world), new BlockVector((int) box.getWidthX(), (int) box.getHeight(),
                (int) box.getWidthZ()), false);
        return structure;
    }

    static void place(Structure structure, World world, Vector at) {
        structure.place(at.toLocation(world), false, StructureRotation.NONE, Mirror.NONE, 0, 1f, new Random());
    }

    static void delete(World world, BoundingBox box) {
        displays(world, box).forEach(Display::remove);
        forEach(world, box, block -> block.setType(Material.AIR, false));
    }

    static void move(World world, BoundingBox box, Vector offset) {
        Structure blocks = copy(world, box);
        List<Display> moved = displays(world, box);
        forEach(world, box, block -> block.setType(Material.AIR, false));
        place(blocks, world, box.getMin().add(offset));
        moved.forEach(display -> display.teleport(display.getLocation().add(offset)));
    }

    /** Copies the box n times, each one {@code step} further. */
    static void stack(World world, BoundingBox box, Vector step, int times) {
        Structure blocks = copy(world, box);
        List<Display> originals = displays(world, box);
        for (int i = 1; i <= times; i++) {
            Vector offset = step.clone().multiply(i);
            place(blocks, world, box.getMin().add(offset));
            originals.forEach(display -> display.copy(display.getLocation().add(offset)));
        }
    }

    /** Turns the blocks a quarter clockwise around the box's lower corner. Displays stay. */
    static void rotate(World world, BoundingBox box) {
        Structure blocks = copy(world, box);
        forEach(world, box, block -> block.setType(Material.AIR, false));
        Vector at = box.getMin().add(new Vector(box.getWidthZ() - 1, 0, 0));
        blocks.place(at.toLocation(world), false, StructureRotation.CLOCKWISE_90, Mirror.NONE, 0, 1f, new Random());
    }

    /** Mirrors the blocks along x or z. Displays stay. */
    static void mirror(World world, BoundingBox box, boolean alongX) {
        Structure blocks = copy(world, box);
        forEach(world, box, block -> block.setType(Material.AIR, false));
        Vector at = box.getMin().add(alongX ? new Vector(box.getWidthX() - 1, 0, 0)
                : new Vector(0, 0, box.getWidthZ() - 1));
        blocks.place(at.toLocation(world), false, StructureRotation.NONE,
                alongX ? Mirror.FRONT_BACK : Mirror.LEFT_RIGHT, 0, 1f, new Random());
    }

    static void fill(World world, BoundingBox box, BlockData with) {
        forEach(world, box, block -> block.setBlockData(with, false));
    }

    static void replace(World world, BoundingBox box, Material what, BlockData with) {
        forEach(world, box, block -> {
            if (block.getType() == what) {
                block.setBlockData(with, false);
            }
        });
    }

    static void walls(World world, BoundingBox box, BlockData with) {
        forEach(world, box, block -> {
            if (block.getX() == box.getMinX() || block.getX() == box.getMaxX() - 1
                    || block.getZ() == box.getMinZ() || block.getZ() == box.getMaxZ() - 1) {
                block.setBlockData(with, false);
            }
        });
    }

    /** Empties the inside, leaving a shell one block thick. */
    static void hollow(World world, BoundingBox box) {
        forEach(world, box, block -> {
            if (block.getX() > box.getMinX() && block.getX() < box.getMaxX() - 1
                    && block.getY() > box.getMinY() && block.getY() < box.getMaxY() - 1
                    && block.getZ() > box.getMinZ() && block.getZ() < box.getMaxZ() - 1) {
                block.setType(Material.AIR, false);
            }
        });
    }

    /** A filled ball, the brush. */
    static void sphere(Block centre, int radius, BlockData with) {
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z <= radius * radius + radius) {
                        centre.getRelative(x, y, z).setBlockData(with, false);
                    }
                }
            }
        }
    }

    private static void forEach(World world, BoundingBox box, java.util.function.Consumer<Block> action) {
        for (int x = (int) box.getMinX(); x < box.getMaxX(); x++) {
            for (int y = (int) box.getMinY(); y < box.getMaxY(); y++) {
                for (int z = (int) box.getMinZ(); z < box.getMaxZ(); z++) {
                    action.accept(world.getBlockAt(x, y, z));
                }
            }
        }
    }
}
