package dev.marvinkek.axiombridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    static void drain(World world, BoundingBox box) {
        forEach(world, box, block -> {
            if (block.isLiquid()) {
                block.setType(Material.AIR, false);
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

    enum Shape3d { SPHERE, CYLINDER, PYRAMID }

    /** Whether a point of a shape that fills a box counts, each coordinate from -1 to 1. */
    static boolean inside(Shape3d shape, double x, double y, double z) {
        return switch (shape) {
            case SPHERE -> x * x + y * y + z * z <= 1;
            case CYLINDER -> x * x + z * z <= 1;
            case PYRAMID -> Math.max(Math.abs(x), Math.abs(z)) <= (1 - y) / 2 + 1e-9;
        };
    }

    static void shape(World world, BoundingBox box, Shape3d shape, BlockData with) {
        forEach(world, box, block -> {
            if (inside(shape, (block.getX() + 0.5 - box.getCenterX()) / box.getWidthX() * 2,
                    (block.getY() + 0.5 - box.getCenterY()) / box.getHeight() * 2,
                    (block.getZ() + 0.5 - box.getCenterZ()) / box.getWidthZ() * 2)) {
                block.setBlockData(with, false);
            }
        });
    }

    static void line(Block from, Block to, BlockData with) {
        Vector step = new Vector(to.getX() - from.getX(), to.getY() - from.getY(), to.getZ() - from.getZ());
        int steps = Math.max(1, (int) Math.max(Math.abs(step.getX()),
                Math.max(Math.abs(step.getY()), Math.abs(step.getZ()))));
        for (int i = 0; i <= steps; i++) {
            from.getRelative((int) Math.round(step.getX() * i / steps), (int) Math.round(step.getY() * i / steps),
                    (int) Math.round(step.getZ() * i / steps)).setBlockData(with, false);
        }
    }

    /** Lays the block on top of every solid block that has air above. */
    static void overlay(World world, BoundingBox box, BlockData with) {
        List<Block> tops = new ArrayList<>();
        forEach(world, box, block -> {
            if (block.getType().isAir() && block.getRelative(0, -1, 0).getType().isSolid()) {
                tops.add(block);
            }
        });
        tops.forEach(block -> block.setBlockData(with, false));
    }

    enum Brush { BALL, CUBE, DISC, ERASE, PAINT, SMOOTH }

    /** One dab of a brush. */
    static void brush(Block centre, int radius, Brush brush, BlockData with) {
        if (brush == Brush.SMOOTH) {
            smooth(centre, radius);
            return;
        }
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    boolean round = x * x + y * y + z * z <= radius * radius + radius;
                    Block block = centre.getRelative(x, y, z);
                    switch (brush) {
                        case CUBE -> block.setBlockData(with, false);
                        case DISC -> {
                            if (y == 0 && round) {
                                block.setBlockData(with, false);
                            }
                        }
                        case ERASE -> {
                            if (round) {
                                block.setType(Material.AIR, false);
                            }
                        }
                        case PAINT -> {
                            if (round && !block.getType().isAir()) {
                                block.setBlockData(with, false);
                            }
                        }
                        default -> {
                            if (round) {
                                block.setBlockData(with, false);
                            }
                        }
                    }
                }
            }
        }
    }

    /** Rounds off bumps and fills holes: a block stays if most of its 27 neighbours, itself included, are solid. */
    private static void smooth(Block centre, int radius) {
        Map<Block, BlockData> changes = new LinkedHashMap<>();
        for (int x = -radius; x <= radius; x++) {
            for (int y = -radius; y <= radius; y++) {
                for (int z = -radius; z <= radius; z++) {
                    if (x * x + y * y + z * z > radius * radius + radius) {
                        continue;
                    }
                    Block block = centre.getRelative(x, y, z);
                    Map<BlockData, Integer> around = new LinkedHashMap<>();
                    int solid = 0;
                    for (int i = 0; i < 27; i++) {
                        Block near = block.getRelative(i % 3 - 1, i / 3 % 3 - 1, i / 9 - 1);
                        if (near.getType().isSolid()) {
                            solid++;
                            around.merge(near.getBlockData(), 1, Integer::sum);
                        }
                    }
                    if (solid >= 14 && block.getType().isAir()) {
                        changes.put(block, Collections.max(around.entrySet(), Map.Entry.comparingByValue()).getKey());
                    } else if (solid < 14 && block.getType().isSolid()) {
                        changes.put(block, Material.AIR.createBlockData());
                    }
                }
            }
        }
        // Applied afterwards, so that one change does not influence the next.
        changes.forEach((block, data) -> block.setBlockData(data, false));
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
