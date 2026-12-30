package dev.marvinkek.axiombridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The blue skin over what is selected, seen only by the player who selected it. Java gets glowing glass block
 * displays, Bedrock the same shape as an item wearing the pack's see-through cube. Nothing of it is saved.
 */
final class Highlight {

    /** More solid blocks than this get one box around all of them. */
    private static final int EACH = 250;
    private static final int LOOK_THROUGH = 20_000;

    private record Shown(Object what, List<Entity> entities) {
    }

    private final Plugin plugin;
    private final Map<UUID, Shown> shown = new HashMap<>();
    /** Whether the loaded Bedrock pack has the cube. */
    private final java.util.function.BooleanSupplier bedrockReady;

    Highlight(Plugin plugin, java.util.function.BooleanSupplier bedrockReady) {
        this.plugin = plugin;
        this.bedrockReady = bedrockReady;
    }

    /** The boxes to colour: each solid block of the selection, or the whole selection if there are too many. */
    static List<BoundingBox> parts(World world, BoundingBox box) {
        List<BoundingBox> parts = new ArrayList<>();
        if (box.getVolume() <= LOOK_THROUGH) {
            for (int x = (int) box.getMinX(); x < box.getMaxX() && parts.size() <= EACH; x++) {
                for (int y = (int) box.getMinY(); y < box.getMaxY() && parts.size() <= EACH; y++) {
                    for (int z = (int) box.getMinZ(); z < box.getMaxZ() && parts.size() <= EACH; z++) {
                        Block block = world.getBlockAt(x, y, z);
                        if (!block.getType().isAir()) {
                            parts.add(BoundingBox.of(block));
                        }
                    }
                }
            }
        }
        return parts.isEmpty() || parts.size() > EACH ? List.of(box) : parts;
    }

    /** @param what changes whenever the picture has to be redrawn */
    void show(Player player, Object what, java.util.function.Supplier<List<BoundingBox>> parts) {
        Shown old = shown.get(player.getUniqueId());
        if (old != null && old.what.equals(what) && old.entities.stream().allMatch(Entity::isValid)) {
            return;
        }
        hide(player.getUniqueId());
        List<Entity> entities = new ArrayList<>();
        boolean bedrock = player.getUniqueId().getMostSignificantBits() == 0;
        if (!bedrock || bedrockReady.getAsBoolean()) {
            for (BoundingBox part : parts.get()) {
                Display display = bedrock ? item(player.getWorld(), part) : glass(player.getWorld(), part);
                player.showEntity(plugin, display);
                entities.add(display);
            }
        }
        shown.put(player.getUniqueId(), new Shown(what, entities));
    }

    private static Transformation sized(BoundingBox box) {
        // A hair bigger than the block, or the two surfaces flicker.
        return new Transformation(new Vector3f(-0.004f), new Quaternionf(), new Vector3f(
                (float) box.getWidthX() + 0.008f, (float) box.getHeight() + 0.008f, (float) box.getWidthZ() + 0.008f),
                new Quaternionf());
    }

    private static void common(Display display) {
        display.setPersistent(false);
        display.setVisibleByDefault(false);
        display.setBrightness(new Display.Brightness(15, 15));
    }

    private Display glass(World world, BoundingBox box) {
        return world.spawn(new Location(world, box.getMinX(), box.getMinY(), box.getMinZ()), BlockDisplay.class,
                display -> {
                    common(display);
                    display.setBlock(Material.LIGHT_BLUE_STAINED_GLASS.createBlockData());
                    display.setTransformation(sized(box));
                    display.setGlowing(true);
                    display.setGlowColorOverride(Color.WHITE);
                });
    }

    private Display item(World world, BoundingBox box) {
        ItemStack stack = ItemStack.of(Material.PAPER);
        stack.editMeta(meta -> meta.setItemModel(new NamespacedKey("axiombridge", PackBuilder.HIGHLIGHT)));
        return world.spawn(new Location(world, box.getMinX(), box.getMinY(), box.getMinZ()), ItemDisplay.class,
                display -> {
                    common(display);
                    display.setItemStack(stack);
                    display.setTransformation(sized(box));
                });
    }

    void hide(UUID player) {
        Shown old = shown.remove(player);
        if (old != null) {
            old.entities.forEach(Entity::remove);
        }
    }

    void hideAll() {
        List.copyOf(shown.keySet()).forEach(this::hide);
    }
}
