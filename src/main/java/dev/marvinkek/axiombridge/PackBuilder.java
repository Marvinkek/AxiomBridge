package dev.marvinkek.axiombridge;

import com.google.gson.Gson;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Builds the Bedrock pack and the Geyser item mappings for a set of displays. */
final class PackBuilder {

    /** Java's default foliage green for leaves and grass, which are grey in the jar. */
    private static final int TINT = 0x59AE30;
    /** Minecraft has a world, Bedrock a mirrored z and a turned block: world side to geometry face. */
    private static final Map<String, String> FACES = Map.of("down", "down", "up", "up", "north", "south",
            "south", "north", "west", "east", "east", "west");

    static final String HIGHLIGHT = "highlight";

    private final BlockModels models;
    private final Map<String, byte[]> files = new LinkedHashMap<>();
    private final List<Object> mappings = new ArrayList<>();

    PackBuilder(BlockModels models) {
        this.models = models;
    }

    /** Adds one display. Returns false if the block has no model and cannot be shown. */
    boolean add(String id, String state, Vector3f translation, Quaternionf left, Vector3f scale, Quaternionf right)
            throws IOException {
        List<BlockModels.Box> boxes = models.boxes(state);
        if (boxes.isEmpty()) {
            return false;
        }
        List<String> textures = boxes.stream().flatMap(box -> box.faces().values().stream())
                .map(face -> face.texture() + (face.tinted() ? "!" : "")).distinct().toList();
        BufferedImage atlas = new BufferedImage(16 * textures.size(), 16, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < textures.size(); i++) {
            String name = textures.get(i);
            BufferedImage image = models.texture(name.replace("!", ""));
            if (image == null) {
                continue;
            }
            // Animated textures are a strip, the first frame is enough.
            for (int x = 0; x < 16; x++) {
                for (int y = 0; y < 16; y++) {
                    int argb = image.getRGB(x * image.getWidth() / 16, y * image.getWidth() / 16);
                    atlas.setRGB(i * 16 + x, y, name.endsWith("!") ? tint(argb) : argb);
                }
            }
        }
        List<Object> cubes = new ArrayList<>();
        for (BlockModels.Box box : boxes) {
            cubes.add(cube(box, textures, translation, left, scale, right));
        }
        register(id, atlas, cubes, "entity_alphatest");
        return true;
    }

    /** The see-through blue cube with a white rim that marks what is selected. */
    private void addHighlight() throws IOException {
        BufferedImage skin = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                skin.setRGB(x, y, x == 0 || y == 0 || x == 15 || y == 15 ? 0xD0FFFFFF : 0x60409CFF);
            }
        }
        Map<String, Object> face = Map.of("uv", new int[] {0, 0}, "uv_size", new int[] {16, 16});
        register(HIGHLIGHT, skin, List.of(Map.of("origin", new int[] {0, 8, -16}, "size", new int[] {16, 16, 16},
                "uv", Map.of("north", face, "south", face, "east", face, "west", face, "up", face, "down", face))),
                "entity_alphablend");
    }

    private void register(String id, BufferedImage atlas, List<?> cubes, String material) throws IOException {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(atlas, "png", png);
        files.put("textures/axiombridge/" + id + ".png", png.toByteArray());
        put("models/entity/" + id + ".geo.json", Map.of("format_version", "1.12.0", "minecraft:geometry", List.of(Map.of(
                "description", Map.of("identifier", "geometry.axiombridge." + id, "texture_width", atlas.getWidth(),
                        "texture_height", 16, "visible_bounds_width", 16, "visible_bounds_height", 16,
                        "visible_bounds_offset", List.of(0, 0, 0)),
                // Same name as a bone of the extension's entity, so the box is worn there.
                "bones", List.of(Map.of("name", "geyser_z", "pivot", List.of(0, 8, 0), "cubes", cubes))))));
        put("attachables/" + id + ".json", Map.of("format_version", "1.10.0", "minecraft:attachable", Map.of(
                "description", Map.of("identifier", "axiombridge:" + id,
                        "materials", Map.of("default", material, "enchanted", "entity_alphatest_glint"),
                        "textures", Map.of("default", "textures/axiombridge/" + id,
                                "enchanted", "textures/misc/enchanted_item_glint"),
                        "geometry", Map.of("default", "geometry.axiombridge." + id),
                        "render_controllers", List.of("controller.render.item_default")))));
        mappings.add(Map.of("type", "definition", "model", "axiombridge:" + id,
                "bedrock_identifier", "axiombridge:" + id, "bedrock_options", Map.of("icon", "axiombridge")));
    }

    /** Grows with every build, so clients reload the pack. Bedrock refuses to join if a part is very large. */
    static List<Integer> version(long millis) {
        long minutes = millis / 60_000 - 29_453_760; // since 2026-01-01
        return List.of(1, (int) (minutes / 1440), (int) (minutes % 1440));
    }

    private static int tint(int argb) {
        int r = (argb >> 16 & 255) * (TINT >> 16 & 255) / 255;
        int g = (argb >> 8 & 255) * (TINT >> 8 & 255) / 255;
        int b = (argb & 255) * (TINT & 255) / 255;
        return argb & 0xFF000000 | r << 16 | g << 8 | b;
    }

    private static Map<String, Object> cube(BlockModels.Box box, List<String> textures, Vector3f translation,
            Quaternionf left, Vector3f scale, Quaternionf right) {
        // The model's own rotation turns the box around its pivot before the display moves it.
        Vector3f middle = new Vector3f(box.from()).add(box.to()).mul(0.5f);
        Vector3f turned = box.rotation().transform(new Vector3f(middle).sub(box.pivot())).add(box.pivot());
        Vector3f half = new Vector3f(box.to()).sub(box.from()).mul(0.5f);
        Quaternionf own = new Quaternionf(right).mul(box.rotation());
        Vector3f unturned = right.transform(new Vector3f(turned));
        own.conjugate(new Quaternionf()).transform(unturned);
        Shape shape = Shape.of(new Vector3f(unturned).sub(half), new Vector3f(unturned).add(half), translation, left,
                scale, own);
        Map<String, Object> uv = new LinkedHashMap<>();
        box.faces().forEach((side, face) -> {
            int column = textures.indexOf(face.texture() + (face.tinted() ? "!" : "")) * 16;
            float[] at = face.uv();
            uv.put(FACES.get(side), Map.of("uv", new float[] {column + at[0], at[1]},
                    "uv_size", new float[] {at[2] - at[0], at[3] - at[1]}));
        });
        return Map.of("origin", shape.origin(), "size", shape.size(), "pivot", shape.pivot(),
                "rotation", shape.rotation(), "uv", uv);
    }

    private void put(String name, Object content) {
        files.put(name, new Gson().toJson(content).getBytes(StandardCharsets.UTF_8));
    }

    /** Writes the pack into Geyser's packs folder and the mappings next to it. */
    void write(Path geyser) throws IOException {
        addHighlight();
        List<Integer> version = version(System.currentTimeMillis());
        put("manifest.json", Map.of("format_version", 2,
                "header", Map.of("name", "Axiom Bridge", "description", "Block displays for Bedrock players",
                        "uuid", UUID.nameUUIDFromBytes("axiombridge".getBytes(StandardCharsets.UTF_8)).toString(),
                        "version", version, "min_engine_version", List.of(1, 21, 0)),
                "modules", List.of(Map.of("type", "resources",
                        "uuid", UUID.nameUUIDFromBytes("axiombridge-module".getBytes(StandardCharsets.UTF_8)).toString(),
                        "version", version))));
        put("textures/item_texture.json", Map.of("resource_pack_name", "axiombridge", "texture_name", "atlas.items",
                "texture_data", Map.of("axiombridge", Map.of("textures", "textures/items/barrier"))));
        Files.createDirectories(geyser.resolve("packs"));
        Files.createDirectories(geyser.resolve("custom_mappings"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(
                geyser.resolve("packs/AxiomBridge.mcpack")))) {
            for (var file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue());
            }
        }
        Files.writeString(geyser.resolve("custom_mappings/axiombridge.json"),
                new Gson().toJson(Map.of("format_version", 2, "items", Map.of("minecraft:paper", mappings))));
    }
}
