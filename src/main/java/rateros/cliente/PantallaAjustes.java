package rateros.cliente;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import rateros.red.Paquete;
import rateros.red.Red;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Settings screen (key Z). Every change is saved at once, like Minecraft's own options. */
public class PantallaAjustes extends Screen {
    private enum Pestana { GENERAL, BANDA, HURTO, ENTRADA, LUGAR, ROBOS }

    private static Pestana pestana = Pestana.GENERAL;
    private boolean cargado = false;
    private int izq, der;
    /** Labels drawn on the left of each row. */
    private final List<Object[]> etiquetas = new ArrayList<>();
    private Component aviso = null;
    private long avisoHasta = 0;

    public PantallaAjustes() {
        super(Component.translatable("rateros.pantalla.titulo"));
        Red.alServidor(new Paquete("pedir", ""));
    }

    public void actualizar() {
        if (!cargado) {
            cargado = true;
            rebuildWidgets();
        }
    }

    // ---------- values ----------

    private static JsonObject a() {
        return DatosCliente.ajustes;
    }

    private static boolean bool(String k, boolean def) {
        try { return a().has(k) ? a().get(k).getAsBoolean() : def; } catch (Exception e) { return def; }
    }

    private static String texto(String k, String def) {
        try { return a().has(k) ? a().get(k).getAsString() : def; } catch (Exception e) { return def; }
    }

    private static double num(String k, double def) {
        try { return a().has(k) ? a().get(k).getAsDouble() : def; } catch (Exception e) { return def; }
    }

    private void cambiar(String clave, Object valor) {
        JsonObject j = new JsonObject();
        if (valor instanceof Boolean b) j.addProperty(clave, b);
        else if (valor instanceof Number n) j.addProperty(clave, n);
        else j.addProperty(clave, String.valueOf(valor));
        a().add(clave, j.get(clave));
        Red.alServidor(new Paquete("cambiar", j.toString()));
        aviso = Component.translatable("rateros.pantalla.guardado");
        avisoHasta = System.currentTimeMillis() + 1500;
    }

    // ---------- layout ----------

    private int fila(int i) {
        return 34 + i * 23;
    }

    private void etiqueta(int fila, String clave) {
        etiquetas.add(new Object[]{fila, Component.translatable(clave)});
    }

    /** On/off button; with a name it shows "Name: ON", without one just "ON". */
    private void interruptor(int fila, int x, int w, String clave, String etiquetaBoton) {
        CycleButton.Builder<Boolean> b = CycleButton.onOffBuilder(bool(clave, true));
        if (etiquetaBoton == null) b = b.displayOnlyValue();
        Component nombre = etiquetaBoton == null ? Component.empty() : Component.translatable(etiquetaBoton);
        addRenderableWidget(b.create(x, fila(fila), w, 20, nombre, (btn, v) -> cambiar(clave, v)));
    }

    private void opciones(int fila, int x, int w, String clave, List<String> valores, String prefijo) {
        String actual = texto(clave, valores.get(0));
        if (!valores.contains(actual)) actual = valores.get(0);
        addRenderableWidget(CycleButton.builder((String v) -> Component.translatable(prefijo + v), actual)
                .withValues(valores).displayOnlyValue()
                .create(x, fila(fila), w, 20, Component.empty(), (b, v) -> cambiar(clave, v)));
    }

    /** A number box; "escala" turns what is shown into what is saved (e.g. % -> 0..1). */
    private void numero(int fila, int x, int w, String clave, double def, double escala, boolean entero) {
        double v = num(clave, def) * escala;
        EditBox e = new EditBox(font, x, fila(fila), w, 20, Component.empty());
        // Show "20" instead of "20.000000000000004" (0.2 x 100)
        e.setValue(entero || Math.abs(v - Math.rint(v)) < 1e-6 ? String.valueOf((long) Math.rint(v))
                : String.valueOf(Math.round(v * 100) / 100.0));
        e.setResponder(s -> {
            try {
                double n = Double.parseDouble(s.trim().replace(',', '.'));
                if (n < 0) return;
                if (entero) cambiar(clave, (int) Math.round(n / escala));
                else cambiar(clave, n / escala);
            } catch (NumberFormatException ignored) {
            }
        });
        addRenderableWidget(e);
    }

    private void textoRango(int fila, int x, int w, String clave, String def) {
        EditBox e = new EditBox(font, x, fila(fila), w, 20, Component.empty());
        e.setValue(texto(clave, def));
        e.setResponder(s -> {
            if (s.trim().matches("\\d+\\s*(-\\s*\\d+)?")) cambiar(clave, s.trim().replace(" ", ""));
        });
        addRenderableWidget(e);
    }

    @Override
    protected void init() {
        etiquetas.clear();
        int ancho = Math.min(width - 20, 420);
        izq = (width - ancho) / 2;
        der = izq + ancho;
        Pestana[] todas = Pestana.values();
        int anchoTab = ancho / todas.length;
        for (int i = 0; i < todas.length; i++) {
            Pestana p = todas[i];
            Button b = Button.builder(Component.translatable("rateros.pestana." + p.name().toLowerCase()), x -> {
                pestana = p;
                if (p == Pestana.ROBOS) pedirRobos();
                rebuildWidgets();
            }).bounds(izq + i * anchoTab, 6, anchoTab - 2, 20).build();
            b.active = p != pestana;
            addRenderableWidget(b);
        }

        int x = izq + 170;
        int w = Math.max(80, der - x);
        switch (pestana) {
            case GENERAL -> {
                etiqueta(0, "rateros.aj.activado");
                interruptor(0, x, w, "activado", null);
                etiqueta(1, "rateros.aj.horario");
                opciones(1, x, w, "horario", List.of("cualquiera", "noche", "dia"), "rateros.horario.");
                etiqueta(2, "rateros.aj.multiplicadorNoche");
                numero(2, x, 50, "multiplicadorNoche", 2, 1, false);
                etiqueta(3, "rateros.aj.prob");
                numero(3, x, 40, "probInicio", 0.2, 100, false);
                numero(3, x + 44, 40, "probAvanzada", 0.5, 100, false);
                etiqueta(4, "rateros.aj.diaAvanzado");
                numero(4, x, 50, "diaAvanzado", 60, 1, true);
                etiqueta(5, "rateros.aj.aviso");
                interruptor(5, x, w, "aviso", null);
                etiqueta(6, "rateros.aj.asaltarAldeas");
                interruptor(6, x, w, "asaltarAldeas", null);
                addRenderableWidget(Button.builder(Component.translatable("rateros.pantalla.restaurar"), b -> {
                    Red.alServidor(new Paquete("restaurar", ""));
                    cargado = false;
                    aviso = Component.translatable("rateros.pantalla.restaurado");
                    avisoHasta = System.currentTimeMillis() + 3000;
                }).bounds(izq, height - 56, der - izq, 20).build());
            }
            case BANDA -> {
                etiqueta(0, "rateros.aj.maxBanda");
                numero(0, x, 50, "maxBanda", 8, 1, true);
                etiqueta(1, "rateros.aj.roles");
                int wr = Math.max(40, w / 4 - 2);
                interruptor(1, x, wr, "rolLadron", "rateros.rolcorto.ladron");
                interruptor(1, x + (wr + 2), wr, "rolBallestero", "rateros.rolcorto.ballestero");
                interruptor(1, x + 2 * (wr + 2), wr, "rolForzador", "rateros.rolcorto.forzador");
                interruptor(1, x + 3 * (wr + 2), wr, "rolJefe", "rateros.rolcorto.jefe");
                etiqueta(2, "rateros.aj.tuNivel");
                etiqueta(3, "rateros.aj.probMenor");
                numero(3, x, 50, "probMenor", 30, 1, true);
                etiqueta(4, "rateros.aj.dano");
                numero(4, x, 50, "dano", 100, 1, true);
                addRenderableWidget(Button.builder(Component.translatable("rateros.pantalla.carpeta"), b -> abrirCarpeta())
                        .bounds(izq, height - 56, der - izq, 20).build());
            }
            case HURTO -> {
                etiqueta(0, "rateros.aj.nivelHurto");
                opciones(0, x, w, "nivelHurto", List.of("suave", "normal", "agresivo", "despiadado"), "rateros.nivel.");
                etiqueta(1, "rateros.aj.carga");
                numero(1, x, 40, "cargaLadron", 3, 1, true);
                numero(1, x + 44, 40, "cargaBallestero", 1, 1, true);
                numero(1, x + 88, 40, "cargaForzador", 2, 1, true);
                numero(1, x + 132, 40, "cargaJefe", 4, 1, true);
                etiqueta(2, "rateros.aj.valioso");
                numero(2, x, 40, "valiosoLadron", 10, 1, true);
                numero(2, x + 44, 40, "valiosoBallestero", 10, 1, true);
                numero(2, x + 88, 40, "valiosoForzador", 25, 1, true);
                numero(2, x + 132, 40, "valiosoJefe", 50, 1, true);
                etiqueta(3, "rateros.aj.distanciaEscape");
                numero(3, x, 50, "distanciaEscape", 96, 1, true);
                etiqueta(4, "rateros.aj.radioOlfato");
                numero(4, x, 50, "radioOlfato", 96, 1, true);
                etiqueta(5, "rateros.aj.ladronesHuyen");
                interruptor(5, x, 60, "ladronesHuyen", null);
            }
            case ENTRADA -> {
                etiqueta(0, "rateros.aj.romperBloques");
                interruptor(0, x, w, "romperBloques", null);
                etiqueta(1, "rateros.aj.segundosRomper");
                numero(1, x, 50, "segundosRomper", 4, 1, true);
                etiqueta(2, "rateros.aj.buscarCama");
                interruptor(2, x, w, "buscarCama", null);
                int w2 = (der - izq) / 2;
                addRenderableWidget(Button.builder(Component.translatable("rateros.pantalla.carpeta"), b -> abrirCarpeta())
                        .bounds(izq, height - 56, w2 - 2, 20).build());
                addRenderableWidget(Button.builder(Component.translatable("rateros.pantalla.recargar"), b -> {
                    Red.alServidor(new Paquete("recargar", ""));
                    cargado = false;
                    aviso = Component.translatable("rateros.recargado");
                    avisoHasta = System.currentTimeMillis() + 2500;
                }).bounds(izq + w2, height - 56, w2 - 2, 20).build());
            }
            case ROBOS -> {
                if (!robosPedidos) pedirRobos();
                armarLineas();
                addRenderableWidget(Button.builder(Component.translatable("rateros.robos.borrar"), b -> {
                    Red.alServidor(new Paquete("borrarRobos", ""));
                    aviso = Component.translatable("rateros.robos.borrado");
                    avisoHasta = System.currentTimeMillis() + 2500;
                }).bounds(izq, height - 30, der - izq, 20).build());
            }
            case LUGAR -> {
                etiqueta(0, "rateros.aj.distancia");
                numero(0, x, 40, "distanciaMin", 24, 1, true);
                numero(0, x + 46, 40, "distanciaMax", 40, 1, true);
                etiqueta(1, "rateros.aj.evitarTechos");
                interruptor(1, x, 50, "evitarTechos", null);
                numero(1, x + 56, 40, "revisarAbajo", 4, 1, true);
                etiqueta(2, "rateros.aj.evitarCultivos");
                interruptor(2, x, 50, "evitarCultivos", null);
                etiqueta(3, "rateros.aj.distanciaBase");
                numero(3, x, 40, "distanciaBase", 0, 1, true);
                etiqueta(4, "rateros.aj.evitarCercados");
                interruptor(4, x, 50, "evitarCercados", null);
                etiqueta(5, "rateros.aj.cercas");
                numero(5, x, 40, "alcanceCercas", 24, 1, true);
                numero(5, x + 46, 40, "direccionesCercas", 6, 1, true);
            }
        }
    }

    // ---------- theft history ----------

    /** Lines of the history, already wrapped to the screen width: {text, color}. */
    private final List<Object[]> lineasRobos = new ArrayList<>();
    private int scrollRobos = 0;

    private boolean robosPedidos = false;

    private void pedirRobos() {
        robosPedidos = true;
        scrollRobos = 0;
        Red.alServidor(new Paquete("robos", ""));
    }

    public void robosActualizados() {
        armarLineas();
    }

    private static String item(JsonObject c) {
        String id = c.get("item").getAsString();
        String nombre;
        try {
            nombre = new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.parse(id))).getHoverName().getString();
        } catch (Exception e) {
            nombre = id;
        }
        return c.get("n").getAsInt() + " " + nombre + (c.get("encantado").getAsBoolean() ? Component.translatable("rateros.encantado").getString() : "");
    }

    private static String origen(String o) {
        if (o == null || o.equals("piso")) return Component.translatable("rateros.robos.piso").getString();
        int at = o.indexOf('@');
        if (at < 0) return o;
        String nombre;
        try {
            nombre = BuiltInRegistries.BLOCK.getValue(Identifier.parse(o.substring(0, at))).getName().getString();
        } catch (Exception e) {
            nombre = o.substring(0, at);
        }
        return Component.translatable("rateros.robos.en", nombre, "(" + o.substring(at + 1).replace(",", ", ") + ")").getString();
    }

    /** Sum per item of the bandits of a gang with one of these results. */
    private static String total(JsonObject banda, String... resultados) {
        java.util.Map<String, Integer> m = new java.util.LinkedHashMap<>();
        for (JsonElement e : banda.getAsJsonArray("rateros")) {
            JsonObject q = e.getAsJsonObject();
            if (!List.of(resultados).contains(q.get("resultado").getAsString())) continue;
            for (JsonElement c : q.getAsJsonArray("cosas")) {
                JsonObject o = c.getAsJsonObject();
                String nombre = item(o);
                String clave = nombre.substring(nombre.indexOf(' ') + 1);
                m.merge(clave, o.get("n").getAsInt(), Integer::sum);
            }
        }
        if (m.isEmpty()) return Component.translatable("rateros.robos.nada").getString();
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(e.getValue()).append(' ').append(e.getKey());
        }
        return sb.toString();
    }

    private void linea(String texto, int color, int sangria) {
        int ancho = der - izq - sangria;
        String resto = texto;
        boolean primera = true;
        while (!resto.isEmpty()) {
            String trozo = font.plainSubstrByWidth(resto, ancho - (primera ? 0 : 8));
            if (trozo.isEmpty()) trozo = resto.substring(0, 1);
            if (trozo.length() < resto.length()) {
                int corte = trozo.lastIndexOf(' ');
                if (corte > 0) trozo = trozo.substring(0, corte);
            }
            lineasRobos.add(new Object[]{trozo, color, sangria + (primera ? 0 : 8)});
            resto = resto.substring(trozo.length()).stripLeading();
            primera = false;
        }
    }

    private void armarLineas() {
        lineasRobos.clear();
        JsonObject j = DatosCliente.robos;
        if (!j.has("bandas") || j.getAsJsonArray("bandas").isEmpty()) {
            linea(Component.translatable("rateros.robos.vacio").getString(), 0xFFAAAAAA, 0);
            return;
        }
        for (JsonElement e : j.getAsJsonArray("bandas")) {
            JsonObject b = e.getAsJsonObject();
            linea(Component.translatable("rateros.robos.titulo", b.get("dia").getAsLong(), b.get("llegaron").getAsInt()).getString(), 0xFFFFD700, 0);
            linea(Component.translatable("rateros.robos.perdiste", total(b, "escapo")).getString(), 0xFFFF6666, 4);
            linea(Component.translatable("rateros.robos.recuperaste", total(b, "matado", "devuelto")).getString(), 0xFF66FF66, 4);
            linea(Component.translatable("rateros.robos.piso_total", total(b, "murio")).getString(), 0xFFFFFF88, 4);
            for (JsonElement q : b.getAsJsonArray("rateros")) {
                JsonObject o = q.getAsJsonObject();
                linea(Component.translatable("rateros.robos.quien", Component.translatable("rateros.rol." + o.get("rol").getAsString()),
                        Component.translatable("rateros.robos.r." + o.get("resultado").getAsString())).getString(), 0xFFFFFFFF, 8);
                for (JsonElement c : o.getAsJsonArray("cosas")) {
                    JsonObject x = c.getAsJsonObject();
                    linea(item(x) + " — " + origen(x.get("origen").getAsString()), 0xFFAAAAAA, 16);
                }
            }
            lineasRobos.add(new Object[]{"", 0, 0});
        }
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (pestana == Pestana.ROBOS) {
            int visibles = Math.max(1, (height - 40 - fila(0)) / 10);
            scrollRobos = Math.max(0, Math.min(Math.max(0, lineasRobos.size() - visibles), scrollRobos - (int) Math.signum(scrollY) * 3));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    private void abrirCarpeta() {
        try {
            Path carpeta = Path.of("config", "rateros").toAbsolutePath();
            Files.createDirectories(carpeta);
            Util.getPlatform().openPath(carpeta);
        } catch (Exception e) {
            aviso = Component.translatable("rateros.pantalla.no_carpeta");
            avisoHasta = System.currentTimeMillis() + 3000;
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        for (Object[] e : etiquetas) {
            g.text(font, (Component) e[1], izq, fila((Integer) e[0]) + 6, 0xFFFFFFFF);
        }
        Function<String, Component> gris = k -> Component.translatable(k).withStyle(ChatFormatting.GRAY);
        int x = izq + 170;
        switch (pestana) {
            case GENERAL -> g.text(font, gris.apply("rateros.aj.prob_ayuda"), x + 90, fila(3) + 6, -1);
            case BANDA -> {
                String nombre = texto("_nivel", "nada");
                g.text(font, Component.translatableWithFallback("rateros.etapa." + nombre, nombre).withStyle(ChatFormatting.YELLOW), x, fila(2) + 6, -1);
                g.textWithWordWrap(font, gris.apply("rateros.aj.niveles_ayuda"), izq, fila(5) + 6, der - izq, -1);
            }
            case HURTO -> {
                g.textWithWordWrap(font, gris.apply("rateros.aj.hurto_ayuda"), izq, fila(6) + 2, der - izq, -1);
            }
            case ENTRADA -> g.textWithWordWrap(font, gris.apply("rateros.aj.listas_ayuda"), izq, fila(3) + 6, der - izq, -1);
            case LUGAR -> g.textWithWordWrap(font, gris.apply("rateros.aj.lugar_ayuda"), izq, fila(6) + 6, der - izq, -1);
            case ROBOS -> {
                int y = fila(0);
                int fin = height - 40;
                for (int i = scrollRobos; i < lineasRobos.size() && y + 10 <= fin; i++, y += 10) {
                    Object[] l = lineasRobos.get(i);
                    g.text(font, Component.literal((String) l[0]), izq + (Integer) l[2], y, (Integer) l[1]);
                }
            }
        }
        if (aviso != null && System.currentTimeMillis() < avisoHasta) {
            g.centeredText(font, aviso.copy().withStyle(ChatFormatting.YELLOW), width / 2, height - 14, -1);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
