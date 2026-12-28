package rateros.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.storage.LevelResource;
import rateros.entidad.Ratero;

import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * History of thefts, one entry per gang, kept in the world folder:
 * rateros_robos.json (data) and rateros_robos.txt (the same, to read in any text editor).
 * A bandit is written down when it ends: it escaped, you killed it, something else killed it, or it was sent away.
 * Only bandits that carried something are written down.
 */
public final class Historial {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static Path cargadoDe = null;
    private static JsonArray bandas = new JsonArray();

    private static Path carpeta(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
    }

    private static synchronized JsonArray datos(MinecraftServer server) {
        Path dir = carpeta(server);
        if (!dir.equals(cargadoDe)) {
            cargadoDe = dir;
            bandas = new JsonArray();
            Path f = dir.resolve("rateros_robos.json");
            if (Files.exists(f)) {
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    JsonObject j = GSON.fromJson(r, JsonObject.class);
                    if (j != null && j.has("bandas") && j.get("bandas").isJsonArray()) bandas = j.getAsJsonArray("bandas");
                } catch (Exception e) {
                    Rateros.LOGGER.warn("Rateros: no se pudo leer el historial de robos", e);
                }
            }
        }
        return bandas;
    }

    /** The whole history, newest gang first (for the screen). */
    public static synchronized JsonObject comoJson(MinecraftServer server) {
        JsonObject j = new JsonObject();
        j.add("bandas", datos(server).deepCopy());
        return j;
    }

    public static synchronized void borrar(MinecraftServer server) {
        datos(server);
        bandas = new JsonArray();
        guardar(server);
    }

    /** Writes down what this bandit carried and how it ended: escapo, matado, murio or devuelto. */
    public static synchronized void registrar(Ratero r, String resultado) {
        if (!(r.level() instanceof ServerLevel level) || r.procedencia().isEmpty()) return;
        MinecraftServer server = level.getServer();
        JsonArray lista = datos(server);
        String id = r.banda().isEmpty() ? r.getStringUUID() : r.banda();
        JsonObject banda = null;
        for (JsonElement e : lista) {
            if (e.isJsonObject() && id.equals(e.getAsJsonObject().get("id").getAsString())) {
                banda = e.getAsJsonObject();
                break;
            }
        }
        if (banda == null) {
            banda = new JsonObject();
            banda.addProperty("id", id);
            banda.addProperty("dia", Bandas.dia(level) + 1);
            banda.addProperty("llegaron", Math.max(1, r.tamBanda()));
            banda.add("rateros", new JsonArray());
            // Newest first
            JsonArray nueva = new JsonArray();
            nueva.add(banda);
            nueva.addAll(lista);
            bandas = nueva;
            while (bandas.size() > Math.max(1, Ajustes.historialMax)) bandas.remove(bandas.size() - 1);
        }
        JsonObject quien = new JsonObject();
        quien.addProperty("rol", r.getRol().id);
        quien.addProperty("resultado", resultado);
        JsonArray cosas = new JsonArray();
        for (String[] p : r.procedencia()) {
            JsonObject c = new JsonObject();
            c.addProperty("item", p[0]);
            c.addProperty("n", Integer.parseInt(p[1]));
            c.addProperty("encantado", "1".equals(p[2]));
            c.addProperty("origen", p[3]);
            cosas.add(c);
        }
        quien.add("cosas", cosas);
        banda.getAsJsonArray("rateros").add(quien);
        guardar(server);
    }

    private static void guardar(MinecraftServer server) {
        Path dir = carpeta(server);
        try {
            JsonObject j = new JsonObject();
            j.add("bandas", bandas);
            try (Writer w = Files.newBufferedWriter(dir.resolve("rateros_robos.json"), StandardCharsets.UTF_8)) {
                GSON.toJson(j, w);
            }
            Files.writeString(dir.resolve("rateros_robos.txt"), texto(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Rateros.LOGGER.warn("Rateros: no se pudo guardar el historial de robos", e);
        }
    }

    // ---------- the text file ----------

    public static String nombreItem(String id) {
        try {
            return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id))).getHoverName().getString();
        } catch (Exception e) {
            return id;
        }
    }

    /** "piso" or "minecraft:chest@x,y,z" into readable text. */
    public static String origenTexto(String origen) {
        if (origen == null || origen.equals("piso")) return "del piso";
        int at = origen.indexOf('@');
        if (at < 0) return origen;
        String nombre;
        try {
            Block b = BuiltInRegistries.BLOCK.getValue(Identifier.parse(origen.substring(0, at)));
            nombre = b.getName().getString();
        } catch (Exception e) {
            nombre = origen.substring(0, at);
        }
        return nombre.toLowerCase() + " en (" + origen.substring(at + 1).replace(",", ", ") + ")";
    }

    private static String rolTexto(String rol) {
        return switch (rol) {
            case "ballestero" -> "Ballestero";
            case "forzador" -> "Forzador";
            case "jefe" -> "Jefe";
            default -> "Ladrón";
        };
    }

    private static String resultadoTexto(String r) {
        return switch (r) {
            case "escapo" -> "ESCAPÓ (lo perdiste)";
            case "matado" -> "lo mataste (lo recuperaste)";
            case "devuelto" -> "retirado (se devolvió)";
            default -> "murió por otra cosa (quedó en el piso)";
        };
    }

    /** Total per item of the bandits with that result. */
    private static Map<String, Integer> total(JsonObject banda, String... resultados) {
        Map<String, Integer> m = new LinkedHashMap<>();
        for (JsonElement e : banda.getAsJsonArray("rateros")) {
            JsonObject q = e.getAsJsonObject();
            if (!List.of(resultados).contains(q.get("resultado").getAsString())) continue;
            for (JsonElement c : q.getAsJsonArray("cosas")) {
                JsonObject o = c.getAsJsonObject();
                String k = nombreItem(o.get("item").getAsString()) + (o.get("encantado").getAsBoolean() ? " (encantado)" : "");
                m.merge(k, o.get("n").getAsInt(), Integer::sum);
            }
        }
        return m;
    }

    private static String lista(Map<String, Integer> m) {
        if (m.isEmpty()) return "nada";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getValue()).append(' ').append(e.getKey());
        }
        return sb.toString();
    }

    private static String texto() {
        StringBuilder sb = new StringBuilder("HISTORIAL DE ROBOS (el más reciente primero)\n\n");
        if (bandas.isEmpty()) sb.append("Todavía no te han robado nada.\n");
        for (JsonElement e : bandas) {
            JsonObject b = e.getAsJsonObject();
            sb.append("=== Día ").append(b.get("dia").getAsLong()).append(" — llegaron ").append(b.get("llegaron").getAsInt()).append(" rateros ===\n");
            sb.append("Perdiste: ").append(lista(total(b, "escapo"))).append('\n');
            sb.append("Recuperaste: ").append(lista(total(b, "matado", "devuelto"))).append('\n');
            sb.append("Quedó en el piso: ").append(lista(total(b, "murio"))).append('\n');
            sb.append("Detalle:\n");
            for (JsonElement q : b.getAsJsonArray("rateros")) {
                JsonObject o = q.getAsJsonObject();
                sb.append("  - ").append(rolTexto(o.get("rol").getAsString())).append(": ")
                        .append(resultadoTexto(o.get("resultado").getAsString())).append('\n');
                for (JsonElement c : o.getAsJsonArray("cosas")) {
                    JsonObject x = c.getAsJsonObject();
                    sb.append("      ").append(x.get("n").getAsInt()).append(' ').append(nombreItem(x.get("item").getAsString()))
                            .append(x.get("encantado").getAsBoolean() ? " (encantado)" : "")
                            .append(" — ").append(origenTexto(x.get("origen").getAsString())).append('\n');
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private Historial() {}
}
