package dev.marvinkek.axiombridge;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Chunk;
import org.bukkit.World;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

/** Visits every chunk that has saved entities, a few at a time, so that no display is missed. */
final class WorldScan {

    private static final Pattern REGION = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private static final int AT_ONCE = 16;
    /** Ticks to wait for a chunk's entities before giving up on it. */
    private static final int PATIENCE = 200;

    private record Spot(World world, int x, int z) {
    }

    private WorldScan() {
    }

    static void run(Plugin plugin, java.util.function.Consumer<Chunk> visit, Runnable done) {
        Deque<Spot> todo = new ArrayDeque<>();
        for (World world : plugin.getServer().getWorlds()) {
            try {
                for (int[] chunk : chunks(new File(world.getWorldFolder(), "entities"))) {
                    todo.add(new Spot(world, chunk[0], chunk[1]));
                }
            } catch (IOException e) {
                plugin.getLogger().warning("Cannot read " + world.getName() + ": " + e.getMessage());
            }
        }
        plugin.getLogger().info("Scanning " + todo.size() + " chunks with entities.");
        new BukkitRunnable() {
            private final List<Spot> open = new ArrayList<>();
            private final List<Integer> waited = new ArrayList<>();

            @Override
            public void run() {
                while (open.size() < AT_ONCE && !todo.isEmpty()) {
                    Spot spot = todo.poll();
                    spot.world.addPluginChunkTicket(spot.x, spot.z, plugin);
                    open.add(spot);
                    waited.add(0);
                }
                for (int i = open.size() - 1; i >= 0; i--) {
                    Spot spot = open.get(i);
                    Chunk chunk = spot.world.getChunkAt(spot.x, spot.z);
                    int ticks = waited.get(i) + 1;
                    waited.set(i, ticks);
                    if (chunk.isEntitiesLoaded() || ticks > PATIENCE) {
                        visit.accept(chunk);
                        spot.world.removePluginChunkTicket(spot.x, spot.z, plugin);
                        open.remove(i);
                        waited.remove(i);
                    }
                }
                if (open.isEmpty() && todo.isEmpty()) {
                    cancel();
                    done.run();
                }
            }
        }.runTaskTimer(plugin, 1, 1);
    }

    /** Chunk coordinates that have data, from the headers of the region files. */
    static List<int[]> chunks(File folder) throws IOException {
        List<int[]> found = new ArrayList<>();
        File[] files = folder.listFiles();
        if (files == null) {
            return found;
        }
        for (File file : files) {
            Matcher name = REGION.matcher(file.getName());
            if (!name.matches() || file.length() < 4096) {
                continue;
            }
            try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
                for (int i = 0; i < 1024; i++) {
                    if (in.readInt() != 0) {
                        found.add(new int[] {Integer.parseInt(name.group(1)) * 32 + i % 32,
                                Integer.parseInt(name.group(2)) * 32 + i / 32});
                    }
                }
            }
        }
        return found;
    }
}
