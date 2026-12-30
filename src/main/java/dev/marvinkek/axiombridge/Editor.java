package dev.marvinkek.axiombridge;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.structure.Structure;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Vector;

/**
 * Axiom-like editing that works from any client, so Bedrock players have it too: a selection stick, a menu, a ball
 * brush, clipboard, undo and redo. Kept in memory until the server stops.
 */
final class Editor implements Listener {

    private static final int MAX_BLOCKS = 100_000;
    private static final int HISTORY = 20;

    /** Every button of the menu, with its slot. */
    enum Tool {
        POINT1(1, Material.LIME_DYE, "Point 1 here", "Where you stand"),
        POINT2(2, Material.RED_DYE, "Point 2 here", "Where you stand"),
        EXPAND(3, Material.SLIME_BALL, "Expand", "Grows the selection [distance] the way you look"),
        CONTRACT(4, Material.CLAY_BALL, "Contract", "Shrinks the selection from the side you look at"),
        CLEAR(5, Material.MILK_BUCKET, "Deselect", "Forgets both points"),
        UNDO(7, Material.ARROW, "Undo", "Takes the last edit back"),
        REDO(8, Material.SPECTRAL_ARROW, "Redo", "Does it again"),
        MOVE(10, Material.PISTON, "Move", "[distance] blocks the way you look"),
        STACK(11, Material.SCAFFOLDING, "Stack", "Repeats the selection [distance] times"),
        COPY(12, Material.PAPER, "Copy", "Remembers the blocks"),
        PASTE(13, Material.WRITABLE_BOOK, "Paste", "Puts the copy where you stand"),
        DELETE(14, Material.BARRIER, "Delete", "Removes blocks and displays"),
        CUT(17, Material.SHEARS, "Cut", "Copies, then deletes"),
        DRAIN(24, Material.SPONGE, "Drain", "Removes water and lava"),
        DISPLAY_STICK(52, Material.ECHO_SHARD, "Display stick", "Change single displays"),
        ROTATE(15, Material.COMPASS, "Rotate", "A quarter clockwise"),
        MIRROR(16, Material.IRON_BARS, "Mirror", "Flips across the way you look"),
        FILL(19, Material.BUCKET, "Fill", "Fills with the chosen block"),
        REPLACE(20, Material.HOPPER, "Replace", "Point 1's block type becomes the chosen block"),
        WALLS(21, Material.BRICK_WALL, "Walls", "Four walls"),
        HOLLOW(22, Material.GLASS, "Hollow", "Empties the inside"),
        OVERLAY(23, Material.MOSS_CARPET, "Overlay", "One layer on top of the ground"),
        SPHERE(28, Material.SNOWBALL, "Sphere", "A ball filling the selection"),
        CYLINDER(29, Material.OAK_LOG, "Cylinder", "Standing, filling the selection"),
        PYRAMID(30, Material.SANDSTONE_STAIRS, "Pyramid", "Filling the selection"),
        LINE(31, Material.STRING, "Line", "From point 1 to point 2"),
        BALL_BRUSH(37, Material.BRUSH, "Ball brush", "Paints balls"),
        CUBE_BRUSH(38, Material.BRUSH, "Cube brush", "Paints cubes"),
        DISC_BRUSH(39, Material.BRUSH, "Disc brush", "Paints flat circles"),
        ERASE_BRUSH(40, Material.BRUSH, "Eraser", "Removes a ball"),
        PAINT_BRUSH(41, Material.BRUSH, "Recolour brush", "Changes blocks that are there"),
        SMOOTH_BRUSH(42, Material.BRUSH, "Smooth brush", "Rounds off bumps and fills holes");

        private final int slot;
        private final Material icon;
        private final String title;
        private final String hint;

        Tool(int slot, Material icon, String title, String hint) {
            this.slot = slot;
            this.icon = icon;
            this.title = title;
            this.hint = hint;
        }

        /** The brush this button hands out, or null. */
        Edits.Brush brush() {
            return name().endsWith("_BRUSH")
                    ? Edits.Brush.valueOf(name().substring(0, name().length() - "_BRUSH".length())) : null;
        }

        static Tool at(int slot) {
            for (Tool tool : values()) {
                if (tool.slot == slot) {
                    return tool;
                }
            }
            return null;
        }
    }

    private static final int SIZE = 54, LESS = 48, DISTANCE = 49, MORE = 50, CHOSEN = 45, INFO = 53;

    private static final class State {
        final Location[] corners = new Location[2];
        final Deque<Edits.Snapshot> undo = new ArrayDeque<>();
        final Deque<Edits.Snapshot> redo = new ArrayDeque<>();
        Structure clipboard;
        BlockData chosen = Material.STONE.createBlockData();
        int distance = 1;
        int radius = 3;
        UUID display;
        int edits;
    }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    /** The buttons of the display stick's own menu. */
    enum Change {
        FORWARD(10, Material.PISTON, "Move", "[distance] quarter blocks the way you look"),
        LEFT(11, Material.CLOCK, "Turn left", "15 degrees"),
        RIGHT(12, Material.COMPASS, "Turn right", "15 degrees"),
        BIGGER(13, Material.SLIME_BALL, "Bigger", "By a tenth"),
        SMALLER(14, Material.CLAY_BALL, "Smaller", "By a tenth"),
        DUPLICATE(15, Material.PAPER, "Duplicate", "One step the way you look"),
        REMOVE(16, Material.BARRIER, "Delete", "Removes the display"),
        UNDO(22, Material.ARROW, "Undo", "Takes the last edit back");

        private final int slot;
        private final Material icon;
        private final String title;
        private final String hint;

        Change(int slot, Material icon, String title, String hint) {
            this.slot = slot;
            this.icon = icon;
            this.title = title;
            this.hint = hint;
        }
    }

    private static final class DisplayMenu implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    final Highlight highlight;
    private final NamespacedKey picker;
    private final NamespacedKey wand;
    private final NamespacedKey brush;
    private final Map<UUID, State> states = new HashMap<>();

    Editor(Plugin plugin, java.util.function.BooleanSupplier bedrockReady) {
        highlight = new Highlight(plugin, bedrockReady);
        picker = new NamespacedKey(plugin, "picker");
        wand = new NamespacedKey(plugin, "wand");
        brush = new NamespacedKey(plugin, "brush");
    }

    private State state(Player player) {
        return states.computeIfAbsent(player.getUniqueId(), id -> new State());
    }

    ItemStack wand() {
        return tool(Material.BLAZE_ROD, wand, "Selection stick (sneak + use: menu)");
    }

    private static ItemStack tool(Material material, NamespacedKey key, String name) {
        ItemStack item = ItemStack.of(material);
        item.editMeta(meta -> {
            meta.getPersistentDataContainer().set(key, PersistentDataType.BOOLEAN, true);
            meta.displayName(Component.text(name, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        });
        return item;
    }

    @EventHandler
    public void onClick(PlayerInteractEvent event) {
        ItemStack item = event.getItem();
        Player player = event.getPlayer();
        if (event.getHand() != EquipmentSlot.HAND || item == null || event.getAction() == Action.PHYSICAL
                || !player.hasPermission("axiombridge.admin")) {
            return;
        }
        boolean left = event.getAction().isLeftClick();
        if (item.getPersistentDataContainer().has(wand)) {
            event.setCancelled(true);
            if (player.isSneaking() && !left) {
                open(player);
            } else if (event.getClickedBlock() != null) {
                set(player, left ? 0 : 1, event.getClickedBlock().getLocation());
            }
        } else if (item.getPersistentDataContainer().has(picker)) {
            event.setCancelled(true);
            if (player.isSneaking()) {
                openDisplayMenu(player);
            } else {
                pick(player);
            }
        } else if (item.getPersistentDataContainer().has(brush)) {
            event.setCancelled(true);
            Block target = player.getTargetBlockExact(64);
            if (target != null) {
                paint(player, target, Edits.Brush.valueOf(
                        item.getPersistentDataContainer().get(brush, PersistentDataType.STRING)));
            }
        }
    }

    private void pick(Player player) {
        Display display = Displays.lookedAt(player);
        State state = state(player);
        state.display = display == null ? null : display.getUniqueId();
        player.sendMessage(display == null ? "No display there." : "Display picked. Sneak and use: change it.");
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, display == null ? 0.6f : 1.5f);
    }

    private static Display picked(State state) {
        return state.display != null && Bukkit.getEntity(state.display) instanceof Display display ? display : null;
    }

    private void openDisplayMenu(Player player) {
        DisplayMenu menu = new DisplayMenu();
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("Display", NamedTextColor.DARK_AQUA,
                TextDecoration.BOLD));
        for (int slot = 0; slot < 27; slot++) {
            menu.inventory.setItem(slot, icon(Material.LIGHT_BLUE_STAINED_GLASS_PANE, " ", null));
        }
        for (Change change : Change.values()) {
            menu.inventory.setItem(change.slot, icon(change.icon, change.title, change.hint));
        }
        player.openInventory(menu.inventory);
    }

    private void change(Player player, Change change) {
        State state = state(player);
        if (change == Change.UNDO) {
            history(player, state.undo, state.redo);
            return;
        }
        Display display = picked(state);
        if (display == null) {
            player.sendMessage("Pick a display first: look at it and use the stick.");
            return;
        }
        Vector offset = step(player.getLocation().getDirection()).multiply(0.25 * state.distance);
        Location to = display.getLocation().add(offset);
        BoundingBox area = Displays.block(display);
        if (change == Change.FORWARD || change == Change.DUPLICATE) {
            area.union(BoundingBox.of(to.getBlock()));
        }
        remember(state, Edits.snapshot(display.getWorld(), area));
        boolean corner = display instanceof BlockDisplay;
        switch (change) {
            case FORWARD -> display.teleport(to);
            case LEFT -> display.setTransformation(Displays.changed(display.getTransformation(), 15, 1, corner));
            case RIGHT -> display.setTransformation(Displays.changed(display.getTransformation(), -15, 1, corner));
            case BIGGER -> display.setTransformation(Displays.changed(display.getTransformation(), 0, 1.1f, corner));
            case SMALLER -> display.setTransformation(Displays.changed(display.getTransformation(), 0, 1 / 1.1f,
                    corner));
            case DUPLICATE -> state.display = display.copy(to).getUniqueId();
            case REMOVE -> display.remove();
            default -> throw new IllegalStateException(change.name());
        }
        state.edits++;
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.4f);
    }

    private void paint(Player player, Block target, Edits.Brush kind) {
        State state = state(player);
        int radius = state.radius;
        BoundingBox area = BoundingBox.of(target.getRelative(-radius, -radius, -radius),
                target.getRelative(radius, radius, radius));
        remember(state, Edits.snapshot(target.getWorld(), area));
        Edits.brush(target, radius, kind, state.chosen);
    }

    void set(Player player, int corner, Location at) {
        state(player).corners[corner] = at.toBlockLocation();
        player.sendMessage(Component.text("Point " + (corner + 1) + ": " + at.getBlockX() + " " + at.getBlockY()
                + " " + at.getBlockZ(), corner == 0 ? NamedTextColor.GREEN : NamedTextColor.RED));
        player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.6f, corner == 0 ? 1.2f : 1.8f);
    }

    void open(Player player) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, SIZE, Component.text("AxiomBridge", NamedTextColor.DARK_PURPLE,
                TextDecoration.BOLD));
        draw(menu.inventory, state(player));
        player.openInventory(menu.inventory);
        player.playSound(player.getLocation(), Sound.BLOCK_ENDER_CHEST_OPEN, 0.4f, 1.6f);
    }

    private static void draw(Inventory menu, State state) {
        // One colour per row: selection, move, build, shapes, brushes, settings.
        Material[] rows = {Material.LIME_STAINED_GLASS_PANE, Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                Material.ORANGE_STAINED_GLASS_PANE, Material.YELLOW_STAINED_GLASS_PANE,
                Material.PURPLE_STAINED_GLASS_PANE, Material.GRAY_STAINED_GLASS_PANE};
        for (int slot = 0; slot < SIZE; slot++) {
            menu.setItem(slot, icon(rows[slot / 9], " ", null));
        }
        for (Tool tool : Tool.values()) {
            menu.setItem(tool.slot, icon(tool.icon, tool.title, tool.hint));
        }
        menu.setItem(LESS, icon(Material.STONE_BUTTON, "Less", "Distance; right click: brush size. Shift: 10"));
        menu.setItem(DISTANCE, icon(Material.REPEATER, "Distance " + state.distance + ", brush " + state.radius,
                "Used by move, stack, expand and brushes"));
        menu.setItem(MORE, icon(Material.OAK_BUTTON, "More", "Distance; right click: brush size. Shift: 10"));
        ItemStack chosen = icon(state.chosen.getPlacementMaterial(), "Chosen block",
                "Tap a block in your own inventory to change it");
        chosen.editMeta(meta -> meta.setEnchantmentGlintOverride(true));
        menu.setItem(CHOSEN, chosen);
        BoundingBox box = selection(state);
        menu.setItem(INFO, icon(Material.MAP, box == null ? "Nothing selected" : describe(box),
                box == null ? "Set point 1 and point 2" : "Current selection"));
    }

    private static BoundingBox selection(State state) {
        Location one = state.corners[0];
        Location two = state.corners[1];
        return one == null || two == null || one.getWorld() != two.getWorld() ? null
                : BoundingBox.of(one.getBlock(), two.getBlock());
    }

    private static String describe(BoundingBox box) {
        return (int) box.getWidthX() + " x " + (int) box.getHeight() + " x " + (int) box.getWidthZ() + " = "
                + (long) box.getVolume() + " blocks";
    }

    /** Called a few times a second: outlines, previews and the status line for whoever holds a tool. */
    void show() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            State state = states.get(player.getUniqueId());
            ItemStack item = player.getInventory().getItemInMainHand();
            boolean holdsWand = !item.isEmpty() && item.getPersistentDataContainer().has(wand);
            boolean holdsBrush = !item.isEmpty() && item.getPersistentDataContainer().has(brush);
            boolean holdsPicker = !item.isEmpty() && item.getPersistentDataContainer().has(picker);
            if (!holdsWand && !holdsBrush && !holdsPicker || !player.hasPermission("axiombridge.admin")) {
                highlight.hide(player.getUniqueId());
                continue;
            }
            if (state == null) {
                state = state(player);
            }
            if (holdsPicker) {
                Display picked = picked(state);
                if (picked == null) {
                    highlight.hide(player.getUniqueId());
                } else {
                    Vector middle = Displays.middle(picked);
                    var t = picked.getTransformation().getScale();
                    BoundingBox around = BoundingBox.of(middle, Math.abs(t.x) / 2 + 0.05, Math.abs(t.y) / 2 + 0.05,
                            Math.abs(t.z) / 2 + 0.05);
                    highlight.show(player, around, () -> List.of(around));
                }
                player.sendActionBar(Component.text(picked == null ? "Look at a display and use the stick"
                        : "Sneak + use: change the display", NamedTextColor.AQUA));
                continue;
            }
            if (holdsBrush) {
                highlight.hide(player.getUniqueId());
                Block target = player.getTargetBlockExact(64);
                if (target != null) {
                    int radius = state.radius;
                    Outline.draw(player, BoundingBox.of(target.getRelative(-radius, -radius, -radius),
                            target.getRelative(radius, radius, radius)), Outline.BRUSH, 0.8f);
                }
                player.sendActionBar(Component.text("Brush " + state.radius + "  |  "
                        + state.chosen.getMaterial().getKey().getKey(), NamedTextColor.LIGHT_PURPLE));
                continue;
            }
            for (int i = 0; i < 2; i++) {
                Location corner = state.corners[i];
                if (corner != null && corner.getWorld() == player.getWorld()) {
                    Outline.draw(player, BoundingBox.of(corner.getBlock()).expand(0.03),
                            i == 0 ? Outline.FIRST : Outline.SECOND, 1.2f);
                }
            }
            BoundingBox box = selection(state);
            if (box == null || state.corners[0].getWorld() != player.getWorld()) {
                highlight.hide(player.getUniqueId());
                continue;
            }
            World world = player.getWorld();
            highlight.show(player, box.toString() + state.edits, () -> Highlight.parts(world, box));
            Outline.draw(player, box, Outline.SELECTION, 1f);
            // Where "move" would put it right now.
            Vector offset = step(player.getLocation().getDirection()).multiply(state.distance);
            if (player.isSneaking()) {
                Outline.draw(player, box.clone().shift(offset), Outline.PREVIEW, 0.8f);
            }
            player.sendActionBar(Component.text(describe(box), NamedTextColor.GOLD)
                    .append(Component.text(player.isSneaking() ? "  |  blue: after move " + state.distance
                            : "  |  sneak: preview", NamedTextColor.AQUA)));
        }
    }

    private static ItemStack icon(Material material, String title, String hint) {
        ItemStack item = ItemStack.of(material.isItem() && !material.isAir() ? material : Material.STRUCTURE_VOID);
        item.editMeta(meta -> {
            meta.displayName(Component.text(title, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            if (hint != null) {
                meta.lore(List.of(Component.text(hint, NamedTextColor.GRAY)));
            }
        });
        return item;
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu
                || event.getInventory().getHolder() instanceof DisplayMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMenu(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player
                && event.getInventory().getHolder() instanceof DisplayMenu) {
            event.setCancelled(true);
            for (Change change : Change.values()) {
                if (change.slot == event.getRawSlot()) {
                    player.closeInventory();
                    change(player, change);
                }
            }
            return;
        }
        if (!(event.getInventory().getHolder() instanceof Menu) || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        State state = state(player);
        int slot = event.getRawSlot();
        if (slot >= event.getInventory().getSize()) {
            ItemStack item = event.getCurrentItem();
            if (item != null && item.getType().isBlock() && !item.getType().isAir()) {
                state.chosen = item.getType().createBlockData();
                draw(event.getInventory(), state);
            }
        } else if (slot == LESS || slot == MORE) {
            int step = (event.isShiftClick() ? 10 : 1) * (slot == LESS ? -1 : 1);
            if (event.isRightClick()) {
                state.radius = Math.clamp(state.radius + step, 1, 8);
            } else {
                state.distance = Math.clamp(state.distance + step, 1, 100);
            }
            draw(event.getInventory(), state);
        } else if (Tool.at(slot) != null) {
            player.closeInventory();
            run(player, Tool.at(slot));
        }
    }

    /** The axis the player looks along the most, as a step of one block. */
    static Vector step(Vector look) {
        double x = Math.abs(look.getX()), y = Math.abs(look.getY()), z = Math.abs(look.getZ());
        if (x >= y && x >= z) {
            return new Vector(Math.signum(look.getX()), 0, 0);
        }
        return y >= z ? new Vector(0, Math.signum(look.getY()), 0) : new Vector(0, 0, Math.signum(look.getZ()));
    }

    void distance(Player player, int distance) {
        state(player).distance = Math.clamp(distance, 1, 100);
    }

    void run(Player player, Tool tool) {
        State state = state(player);
        if (tool.brush() != null) {
            ItemStack item = tool(Material.BRUSH, brush, tool.title);
            item.editMeta(meta -> meta.getPersistentDataContainer().set(brush, PersistentDataType.STRING,
                    tool.brush().name()));
            player.getInventory().addItem(item);
            return;
        }
        switch (tool) {
            case POINT1 -> set(player, 0, player.getLocation());
            case POINT2 -> set(player, 1, player.getLocation());
            case CLEAR -> Arrays.fill(state.corners, null);
            case EXPAND, CONTRACT -> resize(player, state, tool == Tool.EXPAND);
            case UNDO -> history(player, state.undo, state.redo);
            case REDO -> history(player, state.redo, state.undo);
            case PASTE -> paste(player, state);
            case CUT -> {
                edit(player, state, Tool.COPY);
                edit(player, state, Tool.DELETE);
            }
            case DISPLAY_STICK -> player.getInventory().addItem(tool(Material.ECHO_SHARD, picker,
                    "Display stick (use: pick, sneak + use: change)"));
            default -> edit(player, state, tool);
        }
    }

    private void resize(Player player, State state, boolean grow) {
        BoundingBox box = selection(state);
        if (box == null) {
            player.sendMessage("Set point 1 and point 2 first.");
            return;
        }
        BoundingBox result = resized(box, step(player.getLocation().getDirection()), grow ? state.distance
                : -state.distance);
        World world = state.corners[0].getWorld();
        state.corners[0] = result.getMin().toLocation(world);
        state.corners[1] = result.getMax().subtract(new Vector(1, 1, 1)).toLocation(world);
        player.sendMessage(describe(result));
    }

    /** Moves the face that points that way by {@code by} blocks, never below one block. */
    static BoundingBox resized(BoundingBox box, Vector direction, int by) {
        double[] min = {box.getMinX(), box.getMinY(), box.getMinZ()};
        double[] max = {box.getMaxX(), box.getMaxY(), box.getMaxZ()};
        double[] way = {direction.getX(), direction.getY(), direction.getZ()};
        for (int axis = 0; axis < 3; axis++) {
            if (way[axis] > 0) {
                max[axis] = Math.max(min[axis] + 1, max[axis] + by);
            } else if (way[axis] < 0) {
                min[axis] = Math.min(max[axis] - 1, min[axis] - by);
            }
        }
        return new BoundingBox(min[0], min[1], min[2], max[0], max[1], max[2]);
    }

    private void history(Player player, Deque<Edits.Snapshot> from, Deque<Edits.Snapshot> to) {
        Edits.Snapshot last = from.poll();
        if (last == null) {
            player.sendMessage("Nothing left.");
            return;
        }
        to.push(last.again());
        last.restore();
        states.values().forEach(state -> state.edits++);
        player.sendMessage("Done.");
    }

    private static void remember(State state, Edits.Snapshot before) {
        state.undo.push(before);
        if (state.undo.size() > HISTORY) {
            state.undo.removeLast();
        }
        state.redo.clear();
        state.edits++;
    }

    private void paste(Player player, State state) {
        if (state.clipboard == null) {
            player.sendMessage("Copy something first.");
            return;
        }
        Vector at = player.getLocation().toBlockLocation().toVector();
        BoundingBox area = BoundingBox.of(at, at.clone().add(state.clipboard.getSize()));
        remember(state, Edits.snapshot(player.getWorld(), area));
        Edits.place(state.clipboard, player.getWorld(), at);
        player.sendMessage("Pasted.");
    }

    private void edit(Player player, State state, Tool tool) {
        Location one = state.corners[0];
        Location two = state.corners[1];
        if (one == null || two == null || one.getWorld() != two.getWorld()) {
            player.sendMessage("Set point 1 and point 2 first.");
            return;
        }
        World world = one.getWorld();
        BoundingBox box = BoundingBox.of(one.getBlock(), two.getBlock());
        if (tool == Tool.COPY) {
            if (box.getVolume() <= MAX_BLOCKS) {
                state.clipboard = Edits.copy(world, box);
                player.sendMessage("Copied.");
            } else {
                player.sendMessage("Too big: at most " + MAX_BLOCKS + " blocks.");
            }
            return;
        }
        Vector direction = step(player.getLocation().getDirection());
        // For stacking, one step is the size of the selection along that direction.
        double length = Math.abs(direction.dot(new Vector(box.getWidthX(), box.getHeight(), box.getWidthZ())));
        Vector offset = direction.clone().multiply(tool == Tool.STACK ? length : state.distance);
        BoundingBox area = box.clone();
        if (tool == Tool.MOVE || tool == Tool.STACK) {
            area.union(box.clone().shift(offset.clone().multiply(tool == Tool.STACK ? state.distance : 1)));
        } else if (tool == Tool.ROTATE) {
            area.union(box.getMin().add(new Vector(box.getWidthZ(), box.getHeight(), box.getWidthX())));
        }
        if (area.getVolume() > MAX_BLOCKS) {
            player.sendMessage("Too big: at most " + MAX_BLOCKS + " blocks.");
            return;
        }
        Material target = one.getBlock().getType();
        remember(state, Edits.snapshot(world, area));
        switch (tool) {
            case MOVE -> {
                Edits.move(world, box, offset);
                // The selection goes along, so that moving twice works.
                one.add(offset);
                two.add(offset);
            }
            case STACK -> Edits.stack(world, box, offset, state.distance);
            case DELETE -> Edits.delete(world, box);
            case FILL -> Edits.fill(world, box, state.chosen);
            case REPLACE -> Edits.replace(world, box, target, state.chosen);
            case WALLS -> Edits.walls(world, box, state.chosen);
            case HOLLOW -> Edits.hollow(world, box);
            case DRAIN -> Edits.drain(world, box);
            case OVERLAY -> Edits.overlay(world, box, state.chosen);
            case SPHERE, CYLINDER, PYRAMID -> Edits.shape(world, box, Edits.Shape3d.valueOf(tool.name()),
                    state.chosen);
            case LINE -> Edits.line(one.getBlock(), two.getBlock(), state.chosen);
            case ROTATE -> Edits.rotate(world, box);
            case MIRROR -> Edits.mirror(world, box, direction.getX() != 0);
            default -> throw new IllegalStateException(tool.name());
        }
        player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.5f, 1.4f);
        player.sendActionBar(Component.text(tool.title + " done. Undo takes it back.", NamedTextColor.GREEN));
    }
}
