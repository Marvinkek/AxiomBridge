package dev.marvinkek.axiombridge;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Bedrock cannot see block displays. For each one this plugin keeps a model: /axiombridge build writes it into a
 * Bedrock pack, and Bedrock players see an item display wearing it (rendered by GeyserDisplayEntity). The world
 * itself is never changed, the copies are not saved.
 */
public final class AxiomBridge extends JavaPlugin {

    /** Every display seen so far: id to block state and transformation. */
    private final YamlConfiguration seen = new YamlConfiguration();
    /** Ids that are in the pack Geyser loaded at this server start. */
    private Set<String> built = new HashSet<>();
    private final Map<UUID, ItemDisplay> copies = new HashMap<>();

    private Editor editor;

    @Override
    public void onEnable() {
        editor = new Editor(this, () -> built.contains(PackBuilder.HIGHLIGHT));
        getServer().getPluginManager().registerEvents(editor, this);
        saveDefaultConfig();
        try {
            File file = new File(getDataFolder(), "seen.yml");
            if (file.exists()) {
                seen.load(file);
            }
        } catch (IOException | org.bukkit.configuration.InvalidConfigurationException e) {
            getLogger().warning("seen.yml is unreadable, starting over: " + e.getMessage());
        }
        File list = new File(getDataFolder(), "built.yml");
        built = new HashSet<>(YamlConfiguration.loadConfiguration(list).getStringList("ids"));
        getServer().getScheduler().runTaskTimer(this, this::tick, 40, 100);
        getServer().getScheduler().runTaskTimer(this, editor::show, 20, 5);
    }

    @Override
    public void onDisable() {
        removeCopies();
        editor.highlight.hideAll();
    }

    private void removeCopies() {
        copies.values().forEach(ItemDisplay::remove);
        copies.clear();
    }

    /** Floodgate gives Bedrock players a UUID whose first half is 0. */
    private static boolean isBedrock(Player player) {
        return player.getUniqueId().getMostSignificantBits() == 0;
    }

    private void tick() {
        copies.entrySet().removeIf(entry -> {
            boolean gone = getServer().getEntity(entry.getKey()) == null || !entry.getValue().isValid();
            if (gone) {
                entry.getValue().remove();
            }
            return gone;
        });
        boolean found = false;
        for (World world : getServer().getWorlds()) {
            for (BlockDisplay original : world.getEntitiesByClass(BlockDisplay.class)) {
                // Unsaved ones are selection marks.
                if (!original.isPersistent()) {
                    continue;
                }
                String id = id(original);
                if (!seen.contains(id)) {
                    remember(id, original);
                    found = true;
                }
                if (!built.contains(id)) {
                    continue;
                }
                for (Player player : world.getPlayers()) {
                    if (isBedrock(player)) {
                        ItemDisplay copy = copies.computeIfAbsent(original.getUniqueId(), key -> copy(original, id));
                        Location wanted = place(original);
                        if (!copy.getLocation().equals(wanted)) {
                            copy.teleport(wanted);
                        }
                        player.showEntity(this, copy);
                    }
                }
            }
        }
        if (found) {
            save();
        }
    }

    private void save() {
        try {
            seen.save(new File(getDataFolder(), "seen.yml"));
        } catch (IOException e) {
            getLogger().warning("Cannot save seen.yml: " + e.getMessage());
        }
    }

    private void remember(String id, BlockDisplay display) {
        Transformation t = display.getTransformation();
        seen.set(id + ".block", display.getBlock().getAsString());
        seen.set(id + ".transform", java.util.List.of(t.getTranslation().x, t.getTranslation().y, t.getTranslation().z,
                t.getLeftRotation().x, t.getLeftRotation().y, t.getLeftRotation().z, t.getLeftRotation().w,
                t.getScale().x, t.getScale().y, t.getScale().z,
                t.getRightRotation().x, t.getRightRotation().y, t.getRightRotation().z, t.getRightRotation().w));
    }

    /** Displays that look the same share one model. */
    static String id(String block, Transformation t) {
        String text = block + t.getTranslation() + t.getLeftRotation() + t.getScale() + t.getRightRotation();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-1").digest(text.getBytes(StandardCharsets.UTF_8));
            return "m" + HexFormat.of().formatHex(hash, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String id(BlockDisplay display) {
        return id(display.getBlock().getAsString(), display.getTransformation());
    }

    private ItemDisplay copy(BlockDisplay original, String id) {
        Location at = place(original);
        ItemStack item = ItemStack.of(Material.PAPER);
        item.editMeta(meta -> meta.setItemModel(new NamespacedKey("axiombridge", id)));
        return at.getWorld().spawn(at, ItemDisplay.class, display -> {
            display.setPersistent(false);
            display.setVisibleByDefault(false);
            display.setItemStack(item);
        });
    }

    private Location place(BlockDisplay original) {
        Location at = original.getLocation().add(0, getConfig().getDouble("y-offset"), 0);
        at.setYaw(at.getYaw() + (float) getConfig().getDouble("yaw-offset"));
        return at;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        String action = args.length == 0 ? "" : args[0];
        if (sender instanceof Player player && edit(player, action, args)) {
            tick();
        } else if (action.equals("reload")) {
            reloadConfig();
            removeCopies();
            sender.sendMessage("AxiomBridge reloaded.");
        } else if (action.equals("build")) {
            sender.sendMessage("Scanning the world, this can take a while.");
            WorldScan.run(this, chunk -> {
                for (var entity : chunk.getEntities()) {
                    if (entity instanceof BlockDisplay display && display.isPersistent() && !seen.contains(id(display))) {
                        remember(id(display), display);
                    }
                }
            }, () -> {
                tick();
                save();
                build(sender);
            });
        } else {
            return false;
        }
        return true;
    }

    /** wand, menu, or the name of a tool, optionally followed by the distance. */
    private boolean edit(Player player, String action, String[] args) {
        if (action.equals("wand")) {
            player.getInventory().addItem(editor.wand());
            return true;
        }
        if (action.equals("menu") || action.isEmpty()) {
            editor.open(player);
            return true;
        }
        for (Editor.Tool tool : Editor.Tool.values()) {
            if (tool.name().equalsIgnoreCase(action.replace("pos", "point").replace("brush", action.equals("brush") ? "ball_brush" : "brush"))) {
                if (args.length > 1 && args[1].matches("\\d{1,3}")) {
                    editor.distance(player, Integer.parseInt(args[1]));
                }
                editor.run(player, tool);
                return true;
            }
        }
        return false;
    }

    private void build(CommandSender sender) {
        File jar = new File(getDataFolder(), "client.jar");
        File geyser = new File(getDataFolder().getParentFile(), "Geyser-Spigot");
        if (!jar.exists() || !geyser.isDirectory()) {
            sender.sendMessage("Needs plugins/AxiomBridge/client.jar (your Minecraft client jar) and Geyser-Spigot.");
            return;
        }
        Set<String> done = new HashSet<>();
        Set<String> skipped = new HashSet<>();
        try (BlockModels models = new BlockModels(jar)) {
            PackBuilder pack = new PackBuilder(models);
            for (String id : seen.getKeys(false)) {
                String block = seen.getString(id + ".block");
                var v = seen.getFloatList(id + ".transform");
                if (pack.add(id, block, new Vector3f(v.get(0), v.get(1), v.get(2)),
                        new Quaternionf(v.get(3), v.get(4), v.get(5), v.get(6)),
                        new Vector3f(v.get(7), v.get(8), v.get(9)),
                        new Quaternionf(v.get(10), v.get(11), v.get(12), v.get(13)))) {
                    done.add(id);
                } else {
                    skipped.add(block);
                }
            }
            pack.write(geyser.toPath());
            YamlConfiguration list = new YamlConfiguration();
            done.add(PackBuilder.HIGHLIGHT);
            list.set("ids", done.stream().sorted().toList());
            list.save(new File(getDataFolder(), "built.yml"));
        } catch (IOException | RuntimeException e) {
            getLogger().log(java.util.logging.Level.SEVERE, "Build failed", e);
            sender.sendMessage("Build failed, see the console.");
            return;
        }
        sender.sendMessage("Built " + (done.size() - 1) + " models. Restart the server so Geyser loads them.");
        if (!skipped.isEmpty()) {
            sender.sendMessage("No model, not shown: " + String.join(", ", skipped));
        }
    }
}
