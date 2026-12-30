package dev.marvinkek.axiombridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Reads block states, models and textures from a Minecraft client jar. */
final class BlockModels implements AutoCloseable {

    private static final String[] SIDES = {"down", "up", "north", "south", "west", "east"};
    private static final Vector3f[] NORMALS = {new Vector3f(0, -1, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, -1),
            new Vector3f(0, 0, 1), new Vector3f(-1, 0, 0), new Vector3f(1, 0, 0)};

    /** @param uv in texture pixels of a 16x16 texture: u0, v0, u1, v1 */
    record Face(String texture, float[] uv, boolean tinted) {
    }

    /** A box in block units with its own rotation and one face per side name. */
    record Box(Vector3f from, Vector3f to, Quaternionf rotation, Vector3f pivot, Map<String, Face> faces) {
    }

    private final ZipFile jar;

    BlockModels(File clientJar) throws IOException {
        jar = new ZipFile(clientJar);
    }

    @Override
    public void close() throws IOException {
        jar.close();
    }

    /** @param state for example minecraft:oak_fence[east=true,north=false] */
    List<Box> boxes(String state) throws IOException {
        int bracket = state.indexOf('[');
        String id = bracket < 0 ? state : state.substring(0, bracket);
        Map<String, String> properties = new HashMap<>();
        if (bracket >= 0) {
            for (String pair : state.substring(bracket + 1, state.length() - 1).split(",")) {
                properties.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
            }
        }
        JsonObject blockstate = json("blockstates/" + path(id));
        List<Box> boxes = new ArrayList<>();
        if (blockstate == null) {
            return boxes;
        }
        if (blockstate.has("variants")) {
            for (Map.Entry<String, JsonElement> variant : blockstate.getAsJsonObject("variants").entrySet()) {
                if (matchesKey(variant.getKey(), properties)) {
                    add(boxes, first(variant.getValue()));
                    break;
                }
            }
        } else {
            for (JsonElement part : blockstate.getAsJsonArray("multipart")) {
                JsonObject object = part.getAsJsonObject();
                if (!object.has("when") || matches(object.getAsJsonObject("when"), properties)) {
                    add(boxes, first(object.get("apply")));
                }
            }
        }
        return boxes;
    }

    BufferedImage texture(String name) throws IOException {
        var entry = jar.getEntry("assets/minecraft/textures/" + path(name).replace(".json", ".png"));
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return ImageIO.read(in);
        }
    }

    private static String path(String id) {
        return id.substring(id.indexOf(':') + 1) + ".json";
    }

    private static JsonObject first(JsonElement model) {
        return model.isJsonArray() ? model.getAsJsonArray().get(0).getAsJsonObject() : model.getAsJsonObject();
    }

    private JsonObject json(String name) throws IOException {
        var entry = jar.getEntry("assets/minecraft/" + name);
        if (entry == null) {
            return null;
        }
        try (var reader = new InputStreamReader(jar.getInputStream(entry), StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    static boolean matchesKey(String key, Map<String, String> properties) {
        if (key.isEmpty() || key.equals("normal")) {
            return true;
        }
        for (String pair : key.split(",")) {
            String[] parts = pair.split("=");
            if (!parts[1].equals(properties.get(parts[0]))) {
                return false;
            }
        }
        return true;
    }

    static boolean matches(JsonObject when, Map<String, String> properties) {
        if (when.has("OR")) {
            return when.getAsJsonArray("OR").asList().stream()
                    .anyMatch(one -> matches(one.getAsJsonObject(), properties));
        }
        if (when.has("AND")) {
            return when.getAsJsonArray("AND").asList().stream()
                    .allMatch(one -> matches(one.getAsJsonObject(), properties));
        }
        return when.entrySet().stream().allMatch(entry -> List.of(entry.getValue().getAsString().split("\\|"))
                .contains(properties.get(entry.getKey())));
    }

    private void add(List<Box> boxes, JsonObject variant) throws IOException {
        Map<String, String> textures = new HashMap<>();
        JsonArray elements = null;
        String model = variant.get("model").getAsString();
        while (model != null) {
            JsonObject json = json("models/" + path(model));
            if (json == null) {
                break;
            }
            if (json.has("textures")) {
                for (var texture : json.getAsJsonObject("textures").entrySet()) {
                    JsonElement value = texture.getValue();
                    textures.putIfAbsent(texture.getKey(), value.isJsonObject()
                            ? value.getAsJsonObject().get("sprite").getAsString() : value.getAsString());
                }
            }
            if (elements == null && json.has("elements")) {
                elements = json.getAsJsonArray("elements");
            }
            model = json.has("parent") ? json.get("parent").getAsString() : null;
        }
        if (elements == null) {
            // Chests, signs, heads: drawn by code, not by a model.
            return;
        }
        // Minecraft turns around x first, then y, both clockwise, around the middle of the block.
        Quaternionf turn = new Quaternionf()
                .rotateY((float) -Math.toRadians(number(variant, "y")))
                .rotateX((float) -Math.toRadians(number(variant, "x")));
        for (JsonElement element : elements) {
            boxes.add(box(element.getAsJsonObject(), textures, turn));
        }
    }

    private static float number(JsonObject object, String key) {
        return object.has(key) ? object.get(key).getAsFloat() : 0;
    }

    private static Vector3f vector(JsonArray array) {
        return new Vector3f(array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat())
                .div(16);
    }

    private static Box box(JsonObject element, Map<String, String> textures, Quaternionf turn) {
        Vector3f from = vector(element.getAsJsonArray("from"));
        Vector3f to = vector(element.getAsJsonArray("to"));
        Map<String, Face> faces = new HashMap<>();
        for (var entry : element.getAsJsonObject("faces").entrySet()) {
            JsonObject face = entry.getValue().getAsJsonObject();
            String texture = face.get("texture").getAsString();
            for (int i = 0; i < 8 && texture.startsWith("#"); i++) {
                texture = textures.getOrDefault(texture.substring(1), "missing");
            }
            float[] uv = face.has("uv") ? floats(face.getAsJsonArray("uv")) : autoUv(entry.getKey(), from, to);
            // The side of the block this face ends up on.
            faces.put(side(turn, entry.getKey()), new Face(texture, uv, face.has("tintindex")));
        }
        // Corners of the turned box. Block turns are multiples of 90 degrees, so it stays axis aligned.
        Vector3f middle = new Vector3f(0.5f);
        Vector3f a = turn.transform(new Vector3f(from).sub(middle)).add(middle);
        Vector3f b = turn.transform(new Vector3f(to).sub(middle)).add(middle);
        Quaternionf rotation = new Quaternionf();
        Vector3f pivot = new Vector3f(middle);
        if (element.has("rotation")) {
            JsonObject own = element.getAsJsonObject("rotation");
            if (own.has("axis")) {
                float angle = (float) Math.toRadians(own.get("angle").getAsFloat());
                Vector3f axis = new Vector3f(own.get("axis").getAsString().equals("x") ? 1 : 0,
                        own.get("axis").getAsString().equals("y") ? 1 : 0,
                        own.get("axis").getAsString().equals("z") ? 1 : 0);
                turn.transform(axis);
                rotation.rotationAxis(angle, axis);
                pivot = turn.transform(vector(own.getAsJsonArray("origin")).sub(middle)).add(middle);
            }
        }
        return new Box(a.min(b, new Vector3f()), a.max(b, new Vector3f()), rotation, pivot, faces);
    }

    private static String side(Quaternionf turn, String name) {
        int from = List.of(SIDES).indexOf(name);
        Vector3f normal = turn.transform(new Vector3f(NORMALS[from]));
        int best = 0;
        for (int i = 1; i < SIDES.length; i++) {
            if (NORMALS[i].dot(normal) > NORMALS[best].dot(normal)) {
                best = i;
            }
        }
        return SIDES[best];
    }

    private static float[] floats(JsonArray array) {
        return new float[] {array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat(),
                array.get(3).getAsFloat()};
    }

    /** What Minecraft uses when a face has no uv. */
    private static float[] autoUv(String side, Vector3f from, Vector3f to) {
        float x0 = from.x * 16, y0 = from.y * 16, z0 = from.z * 16, x1 = to.x * 16, y1 = to.y * 16, z1 = to.z * 16;
        return switch (side) {
            case "down" -> new float[] {x0, 16 - z1, x1, 16 - z0};
            case "up" -> new float[] {x0, z0, x1, z1};
            case "north" -> new float[] {16 - x1, 16 - y1, 16 - x0, 16 - y0};
            case "south" -> new float[] {x0, 16 - y1, x1, 16 - y0};
            case "west" -> new float[] {z0, 16 - y1, z1, 16 - y0};
            default -> new float[] {16 - z1, 16 - y1, 16 - z0, 16 - y0};
        };
    }
}
