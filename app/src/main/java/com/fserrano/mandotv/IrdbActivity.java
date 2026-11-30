package com.fserrano.mandotv;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.hardware.ConsumerIrManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Base de mandos (Flipper-IRDB, licencia CC0): miles de mandos de teles, aires, proyectores… */
public class IrdbActivity extends ToolActivity {

    private static final int MAX_LIST = 300;

    private final List<String> index = new ArrayList<>();
    private ConsumerIrManager ir;
    private SharedPreferences prefs;
    private final ExecutorService sender = Executors.newSingleThreadExecutor();

    private EditText search;
    private LinearLayout list;
    private int level = 0;          // 0 categorías, 1 marcas, 2 modelos, 3 mando
    private String category = "", brand = "", file = "";

    private static final Map<String, String> CATS = new HashMap<>();
    private static final Map<String, String> NAMES = new HashMap<>();
    static {
        String[] c = {"TVs", "Televisores", "ACs", "Aires acondicionados", "Projectors", "Proyectores",
                "Audio_and_Video_Receivers", "Amplificadores y receptores AV", "SoundBars", "Barras de sonido",
                "Speakers", "Altavoces", "Fans", "Ventiladores", "LED_Lighting", "Luces LED",
                "Streaming_Devices", "Reproductores de streaming", "Cable_Boxes", "Decodificadores",
                "DVB-T", "TDT", "Blu-Ray", "Blu-Ray", "DVD_Players", "Reproductores DVD", "Heaters", "Calefactores",
                "Air_Purifiers", "Purificadores de aire", "Humidifiers", "Humidificadores", "Monitors", "Monitores",
                "Consoles", "Consolas", "Cameras", "Cámaras", "Clocks", "Relojes", "Toys", "Juguetes",
                "Vacuum_Cleaners", "Aspiradoras", "Car_Multimedia", "Multimedia de coche", "Head_Units", "Radios de coche",
                "Miscellaneous", "Varios", "CD_Players", "Reproductores CD", "VCR", "Vídeos VHS",
                "Fireplaces", "Chimeneas", "Digital_Signs", "Carteles digitales", "Computers", "Ordenadores",
                "Multimedia", "Multimedia", "Picture_Frames", "Marcos de fotos", "Universal_TV_Remotes", "Mandos universales",
                "TV_Tuner", "Sintonizadores TV", "Converters", "Conversores", "Touchscreen_Displays", "Pantallas táctiles",
                "Whiteboards", "Pizarras digitales", "Videoconferencing", "Videoconferencia", "Dust_Collectors", "Extractores",
                "Window_cleaners", "Limpiacristales", "KVM", "KVM", "CCTV", "Videovigilancia", "MiniDisc", "MiniDisc",
                "Laserdisc", "Laserdisc", "Bidet", "Bidés", "Handicap_Ceiling_Lifts", "Grúas de techo"};
        for (int i = 0; i < c.length; i += 2) CATS.put(c[i], c[i + 1]);
        String[] n = {"power", "Encender", "off", "Apagar", "on", "Encender", "vol_up", "Vol +", "vol_dn", "Vol −",
                "mute", "Silencio", "ch_next", "Canal +", "ch_prev", "Canal −", "up", "▲", "down", "▼",
                "left", "◀", "right", "▶", "ok", "OK", "enter", "Intro", "menu", "Menú", "exit", "Salir",
                "back", "Atrás", "return", "Atrás", "source", "Fuente", "input", "Fuente", "home", "Inicio",
                "info", "Info", "guide", "Guía", "play", "▶ Play", "pause", "❚❚ Pausa", "play_pa", "▶❚❚",
                "stop", "■ Stop", "rewind", "◀◀", "fast_ba", "◀◀", "fast_fo", "▶▶", "forward", "▶▶",
                "next", "▶▶|", "prev", "|◀◀", "sleep", "Apagado auto", "red", "Rojo", "green", "Verde",
                "yellow", "Amarillo", "blue", "Azul", "settings", "Ajustes", "cool_hi", "Frío alto",
                "cool_lo", "Frío bajo", "heat_hi", "Calor alto", "heat_lo", "Calor bajo", "dh", "Deshumidificar",
                "temp_up", "Temp +", "temp_dn", "Temp −", "speed", "Velocidad", "speed_up", "Velocidad +",
                "speed_dn", "Velocidad −", "rotate", "Girar", "timer", "Temporizador", "mode", "Modo",
                "swing", "Oscilar", "brightness_up", "Brillo +", "brightness_dn", "Brillo −", "eject", "Expulsar",
                "subtitle", "Subtítulos", "audio", "Audio", "list", "Lista", "fav", "Favoritos", "text", "Teletexto"};
        for (int i = 0; i < n.length; i += 2) NAMES.put(n[i], n[i + 1]);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ir = (ConsumerIrManager) getSystemService(CONSUMER_IR_SERVICE);
        prefs = getSharedPreferences("mando", MODE_PRIVATE);
        search = field("Buscar marca o modelo…", this::render);
        addSpaced(content, search);
        list = vbox();
        content.addView(list);
        loadIndex();
        render();
        if (ir == null || !ir.hasIrEmitter()) toast("Este móvil no tiene emisor de infrarrojos");
    }

    private void loadIndex() {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(getAssets().open("irdb/index.txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) if (!line.trim().isEmpty()) index.add(line.trim());
        } catch (Exception e) {
            toast("No se pudo cargar la base de mandos");
        }
    }

    @Override
    public void onBackPressed() {
        if (level == 0) { super.onBackPressed(); return; }
        level = level == 3 ? (brand.isEmpty() ? 0 : 2) : level - 1;
        search.setText("");
        render();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        sender.shutdown();
    }

    // ---------------- Pantallas ----------------

    private void render() {
        list.removeAllViews();
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        search.setVisibility(level == 3 ? View.GONE : View.VISIBLE);
        switch (level) {
            case 0: renderCategories(q); break;
            case 1: renderBrands(q); break;
            case 2: renderModels(q); break;
            default: renderRemote(); break;
        }
    }

    private void renderCategories(String q) {
        setTitles("Base de mandos", index.size() + " mandos de todo tipo de aparatos. Apunta el móvil al aparato.");
        if (!q.isEmpty()) {
            int shown = 0;
            for (String p : index) {
                if (!p.toLowerCase(Locale.ROOT).replace('_', ' ').contains(q.replace('_', ' '))) continue;
                final String path = p;
                String[] parts = p.split("/");
                addSpaced(list, listRow(pretty(parts[parts.length - 1]),
                        catName(parts[0]) + (parts.length > 2 ? " · " + parts[1] : ""), v -> openRemote(path)));
                if (++shown >= MAX_LIST) break;
            }
            if (shown == 0) addSpaced(list, listRow("No hay resultados", "Prueba con otra palabra", null));
            return;
        }
        JSONArray saved = saved();
        if (saved.length() > 0) {
            TextView h = label("⭐ Mis mandos guardados", 14, SUB, true);
            h.setGravity(Gravity.START);
            h.setPadding(px(4), px(6), 0, px(2));
            list.addView(h);
            for (int i = 0; i < saved.length(); i++) {
                JSONObject o = saved.optJSONObject(i);
                if (o == null) continue;
                final String path = o.optString("path");
                final int idx = i;
                LinearLayout row = listRow("⭐ " + o.optString("name"), catName(path.split("/")[0]), v -> openRemote(path));
                row.setOnLongClickListener(v -> { askDeleteSaved(idx); return true; });
                addSpaced(list, row);
            }
            TextView h2 = label("Categorías", 14, SUB, true);
            h2.setGravity(Gravity.START);
            h2.setPadding(px(4), px(10), 0, px(2));
            list.addView(h2);
        }
        Map<String, Integer> cats = new TreeMap<>((a, b) -> catName(a).compareToIgnoreCase(catName(b)));
        for (String p : index) cats.merge(p.split("/")[0], 1, Integer::sum);
        // Las más útiles primero
        String[] first = {"TVs", "ACs", "Projectors", "SoundBars", "Audio_and_Video_Receivers", "Fans", "LED_Lighting"};
        Map<String, Integer> ordered = new LinkedHashMap<>();
        for (String f : first) if (cats.containsKey(f)) ordered.put(f, cats.get(f));
        for (Map.Entry<String, Integer> e : cats.entrySet()) if (!ordered.containsKey(e.getKey())) ordered.put(e.getKey(), e.getValue());
        for (Map.Entry<String, Integer> e : ordered.entrySet()) {
            final String cat = e.getKey();
            addSpaced(list, listRow(catName(cat), e.getValue() + " mandos", v -> {
                category = cat; brand = ""; level = 1; search.setText(""); render();
            }));
        }
    }

    private void renderBrands(String q) {
        setTitles(catName(category), "Elige la marca");
        Map<String, Integer> brands = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<String> loose = new ArrayList<>();
        for (String p : index) {
            String[] parts = p.split("/");
            if (!parts[0].equals(category)) continue;
            if (parts.length == 2) loose.add(p);
            else brands.merge(parts[1], 1, Integer::sum);
        }
        int shown = 0;
        for (Map.Entry<String, Integer> e : brands.entrySet()) {
            if (!q.isEmpty() && !e.getKey().toLowerCase(Locale.ROOT).contains(q)) continue;
            final String br = e.getKey();
            addSpaced(list, listRow(pretty(br), e.getValue() + (e.getValue() == 1 ? " mando" : " mandos"), v -> {
                brand = br; level = 2; search.setText(""); render();
            }));
            if (++shown >= MAX_LIST) break;
        }
        for (String p : loose) {
            String fname = p.substring(p.lastIndexOf('/') + 1);
            if (!q.isEmpty() && !fname.toLowerCase(Locale.ROOT).contains(q)) continue;
            final String path = p;
            addSpaced(list, listRow(pretty(fname), null, v -> openRemote(path)));
        }
    }

    private void renderModels(String q) {
        setTitles(pretty(brand), catName(category) + " · elige el modelo. Si no sabes cuál, prueba varios.");
        String prefix = category + "/" + brand + "/";
        int shown = 0;
        for (String p : index) {
            if (!p.startsWith(prefix)) continue;
            String rest = p.substring(prefix.length());
            if (!q.isEmpty() && !rest.toLowerCase(Locale.ROOT).contains(q)) continue;
            final String path = p;
            addSpaced(list, listRow(pretty(rest.replace("/", " · ")), null, v -> openRemote(path)));
            if (++shown >= MAX_LIST) break;
        }
    }

    private void openRemote(String path) {
        file = path;
        String[] parts = path.split("/");
        category = parts[0];
        brand = parts.length > 2 ? parts[1] : "";
        level = 3;
        render();
    }

    private void renderRemote() {
        String fname = file.substring(file.lastIndexOf('/') + 1);
        setTitles(pretty(fname), catName(category) + (brand.isEmpty() ? "" : " · " + pretty(brand)));
        List<IrFile.Button> buttons;
        try (InputStream in = getAssets().open("irdb/" + file)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            buttons = IrFile.parse(new String(o.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            addSpaced(list, listRow("No se pudo abrir este mando", e.getMessage(), null));
            return;
        }

        LinearLayout actions = hbox();
        TextView save = button(isSaved(file) ? "⭐ Guardado" : "☆ Guardar", BLUE, v -> askSave());
        actions.addView(save, new LinearLayout.LayoutParams(0, -2, 1));
        addSpaced(list, actions);

        if (buttons.isEmpty()) { addSpaced(list, listRow("Este mando no tiene botones", null, null)); return; }

        LinearLayout row = null;
        int col = 0;
        for (IrFile.Button btn : buttons) {
            if (col == 0) { row = hbox(); addSpaced(list, row); }
            final IrFile.Button bb = btn;
            boolean power = btn.name.toLowerCase(Locale.ROOT).startsWith("power") || btn.name.equalsIgnoreCase("off");
            TextView k = label(buttonName(btn.name), 14, btn.signal == null ? SUB : TXT, true);
            k.setBackground(bg(btn.signal == null ? PANEL : (power ? RED : BTN), px(16)));
            k.setMinHeight(px(54));
            k.setPadding(px(4), px(6), px(4), px(6));
            k.setClickable(true);
            k.setHapticFeedbackEnabled(false);
            k.setSoundEffectsEnabled(false);
            k.setOnClickListener(v -> send(bb));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(px(4), 0, px(4), 0);
            row.addView(k, lp);
            col = (col + 1) % 3;
        }
        while (col != 0 && row != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, px(1), 1);
            lp.setMargins(px(4), 0, px(4), 0);
            row.addView(new View(this), lp);
            col = (col + 1) % 3;
        }
    }

    private void send(IrFile.Button b) {
        if (b.signal == null) { toast("Este botón usa un formato que no se puede enviar"); return; }
        if (ir == null || !ir.hasIrEmitter()) { toast("Este móvil no tiene emisor de infrarrojos"); return; }
        final IrCodes.Signal s = b.signal;
        sender.execute(() -> {
            try { ir.transmit(s.freq, s.pattern); }
            catch (Exception e) { ui(() -> toast("No se pudo enviar: " + e.getMessage())); }
        });
    }

    // ---------------- Guardados ----------------

    private JSONArray saved() {
        try { return new JSONArray(prefs.getString("irdbSaved", "[]")); } catch (Exception e) { return new JSONArray(); }
    }

    private boolean isSaved(String path) {
        JSONArray a = saved();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && path.equals(o.optString("path"))) return true;
        }
        return false;
    }

    private void askSave() {
        final EditText name = field("Ej.: Aire del bar, Proyector", null);
        String fname = file.substring(file.lastIndexOf('/') + 1);
        name.setText((brand.isEmpty() ? "" : pretty(brand) + " ") + catName(category).toLowerCase(Locale.ROOT));
        if (name.getText().length() == 0) name.setText(pretty(fname));
        LinearLayout box = vbox();
        box.setPadding(px(22), px(8), px(22), 0);
        box.addView(name);
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Guardar en «Mis mandos»")
                .setView(box)
                .setPositiveButton("Guardar", (d, w) -> {
                    try {
                        JSONArray a = saved();
                        JSONObject o = new JSONObject();
                        String n = name.getText().toString().trim();
                        o.put("name", n.isEmpty() ? pretty(fname) : n);
                        o.put("path", file);
                        a.put(o);
                        prefs.edit().putString("irdbSaved", a.toString()).apply();
                        toast("Guardado. Lo tienes al principio de la Base de mandos");
                        render();
                    } catch (Exception ignored) { }
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    private void askDeleteSaved(int idx) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("¿Quitar de «Mis mandos»?")
                .setPositiveButton("Quitar", (d, w) -> {
                    JSONArray a = saved();
                    a.remove(idx);
                    prefs.edit().putString("irdbSaved", a.toString()).apply();
                    render();
                })
                .setNegativeButton("Cancelar", null)
                .show();
    }

    // ---------------- Nombres ----------------

    private static String catName(String c) {
        String n = CATS.get(c);
        return n != null ? n : c.replace('_', ' ');
    }

    private static String pretty(String s) {
        String r = s.endsWith(".ir") ? s.substring(0, s.length() - 3) : s;
        return r.replace('_', ' ');
    }

    private static String buttonName(String n) {
        String k = n.trim().toLowerCase(Locale.ROOT);
        String t = NAMES.get(k);
        return t != null ? t : n.replace('_', ' ');
    }
}
