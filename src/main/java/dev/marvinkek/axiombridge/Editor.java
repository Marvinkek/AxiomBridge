package dev.marvinkek.axiombridge;

import java.util.ArrayDeque;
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
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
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

    enum Tool {
        MOVE(Material.PISTON, "Move", "The selection goes [distance] blocks the way you look"),
        STACK(Material.SCAFFOLDING, "Stack", "Repeats the selection [distance] times the way you look"),
        COPY(Material.PAPER, "Copy", "Remembers the blocks of the selection"),
        PASTE(Material.WRITABLE_BOOK, "Paste", "Puts the copy where you stand"),
        DELETE(Material.BARRIER, "Delete", "Removes blocks and displays"),
        FILL(Material.BUCKET, "Fill", "Fills with the chosen block"),
        REPLACE(Material.HOPPER, "Replace", "Point 1's block type becomes the chosen block"),
        WALLS(Material.BRICK_WALL, "Walls", "Four walls of the chosen block"),
        HOLLOW(Material.GLASS, "Hollow", "Empties the inside"),
        ROTATE(Material.COMPASS, "Rotate", "Turns the blocks a quarter clockwise"),
        MIRROR(Material.IRON_BARS, "Mirror", "Flips the blocks across the way you look"),
        UNDO(Material.ARROW, "Undo", "Takes the last edit back"),
        REDO(Material.SPECTRAL_ARROW, "Redo", "Does it again"),
        BRUSH(Material.BRUSH, "Ball brush", "Gives a brush that paints balls of the chosen block"),
        POINT1(Material.LIME_DYE, "Point 1 here", "Where you stand"),
        POINT2(Material.RED_DYE, "Point 2 here", "Where you stand");

        private final Material icon;
        private final String title;
        private final String hint;

        Tool(Material icon, String title, String hint) {
            this.icon = icon;
            this.title = title;
            this.hint = hint;
        }
    }

    private static final int LESS = 20, DISTANCE = 22, MORE = 24, CHOSEN = 26;

    private static final class State {
        final Location[] corners = new Location[2];
        final Deque<Edits.Snapshot> undo = new ArrayDeque<>();
        final Deque<Edits.Snapshot> redo = new ArrayDeque<>();
        Structure clipboard;
        BlockData chosen = Material.STONE.createBlockData();
        int distance = 1;
    }

    private static final class Menu implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    private final NamespacedKey wand;
    private final NamespacedKey brush;
    private final Map<UUID, State> states = new HashMap<>();

    Editor(Plugin plugin) {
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
        } else if (item.getPersistentDataContainer().has(brush)) {
            event.setCancelled(true);
            Block target = player.getTargetBlockExact(64);
            if (target != null) {
                paint(player, target);
            }
        }
    }

    private void paint(Player player, Block target) {
        State state = state(player);
        // distance doubles as the brush radius.
        int radius = Math.min(state.distance, 8);
        BoundingBox area = BoundingBox.of(target.getRelative(-radius, -radius, -radius),
                target.getRelative(radius, radius, radius));
        remember(state, Edits.snapshot(target.getWorld(), area));
        Edits.sphere(target, radius, state.chosen);
    }

    void set(Player player, int corner, Location at) {
        state(player).corners[corner] = at.toBlockLocation();
        player.sendMessage("Point " + (corner + 1) + ": " + at.getBlockX() + " " + at.getBlockY() + " "
                + at.getBlockZ());
    }

    void open(Player player) {
        Menu menu = new Menu();
        menu.inventory = Bukkit.createInventory(menu, 27, Component.text("AxiomBridge"));
        draw(menu.inventory, state(player));
        player.openInventory(menu.inventory);
    }

    private static void draw(Inventory menu, State state) {
        for (Tool tool : Tool.values()) {
            menu.setItem(tool.ordinal(), icon(tool.icon, tool.title, tool.hint));
        }
        menu.setItem(LESS, icon(Material.STONE_BUTTON, "Distance -1", "Sneak: -10"));
        menu.setItem(DISTANCE, icon(Material.REPEATER, "Distance: " + state.distance, "Also the brush radius (max 8)"));
        menu.setItem(MORE, icon(Material.OAK_BUTTON, "Distance +1", "Sneak: +10"));
        menu.setItem(CHOSEN, icon(state.chosen.getPlacementMaterial(), "Chosen block",
                "Tap a block in your own inventory to change it"));
    }

    private static ItemStack icon(Material material, String title, String hint) {
        ItemStack item = ItemStack.of(material.isItem() && !material.isAir() ? material : Material.STRUCTURE_VOID);
        item.editMeta(meta -> {
            meta.displayName(Component.text(title, NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            meta.lore(List.of(Component.text(hint, NamedTextColor.GRAY)));
        });
        return item;
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof Menu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onMenu(InventoryClickEvent event) {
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
            int step = (player.isSneaking() || event.isShiftClick() ? 10 : 1) * (slot == LESS ? -1 : 1);
            state.distance = Math.clamp(state.distance + step, 1, 100);
            draw(event.getInventory(), state);
        } else if (slot >= 0 && slot < Tool.values().length) {
            player.closeInventory();
            run(player, Tool.values()[slot]);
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
        switch (tool) {
            case POINT1 -> set(player, 0, player.getLocation());
            case POINT2 -> set(player, 1, player.getLocation());
            case UNDO -> history(player, state.undo, state.redo);
            case REDO -> history(player, state.redo, state.undo);
            case BRUSH -> player.getInventory().addItem(tool(Material.BRUSH, brush, "Ball brush"));
            case PASTE -> paste(player, state);
            default -> edit(player, state, tool);
        }
    }

    private void history(Player player, Deque<Edits.Snapshot> from, Deque<Edits.Snapshot> to) {
        Edits.Snapshot last = from.poll();
        if (last == null) {
            player.sendMessage("Nothing left.");
            return;
        }
        to.push(last.again());
        last.restore();
        player.sendMessage("Done.");
    }

    private static void remember(State state, Edits.Snapshot before) {
        state.undo.push(before);
        if (state.undo.size() > HISTORY) {
            state.undo.removeLast();
        }
        state.redo.clear();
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
            case ROTATE -> Edits.rotate(world, box);
            case MIRROR -> Edits.mirror(world, box, direction.getX() != 0);
            default -> throw new IllegalStateException(tool.name());
        }
        player.sendMessage("Done. Undo takes it back.");
    }
}
