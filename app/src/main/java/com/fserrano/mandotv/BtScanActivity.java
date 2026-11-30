package com.fserrano.mandotv;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelUuid;
import android.util.SparseArray;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Escáner Bluetooth: ve los aparatos cercanos (cascos, relojes, balizas…) y ayuda a localizarlos. */
@SuppressLint("MissingPermission")
public class BtScanActivity extends ToolActivity {

    static final class Dev {
        String address, name = "", kind = "", source = "";
        int rssi = -127, tx = Integer.MIN_VALUE;
        long seen;
        final List<Integer> history = new ArrayList<>();
    }

    private final Map<String, Dev> devices = new HashMap<>();
    private BluetoothAdapter adapter;
    private BluetoothLeScanner le;
    private boolean scanning;
    private String tracking;            // dirección del aparato que se está localizando
    private ToneGenerator tone;
    private long lastBeep;
    private LinearLayout list;
    private TextView status;
    private TextView scanBtn;

    private final Runnable refresher = new Runnable() {
        @Override public void run() {
            render();
            handler.postDelayed(this, 900);
        }
    };

    private final Runnable beeper = new Runnable() {
        @Override public void run() {
            beepIfTracking();
            handler.postDelayed(this, 100);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setListTitles();
        BluetoothManager bm = (BluetoothManager) getSystemService(Context.BLUETOOTH_SERVICE);
        adapter = bm == null ? null : bm.getAdapter();

        scanBtn = button("Buscar aparatos", BLUE, v -> { if (scanning) stopScan(); else startScan(); });
        addSpaced(content, scanBtn);
        status = label("", 13, SUB, false);
        status.setGravity(Gravity.START);
        status.setPadding(px(4), px(4), 0, px(6));
        content.addView(status);
        list = vbox();
        content.addView(list);
        try { tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 80); } catch (Exception ignored) { }
        startScan();
    }

    private void setListTitles() {
        setTitles("Escáner Bluetooth", "Aparatos con Bluetooth a tu alrededor: cascos, relojes, altavoces, balizas, móviles… "
                + "Toca uno para localizarlo: cuanto más cerca, más rápido pita.");
    }

    @Override
    protected void onPause() {
        super.onPause();
        stopScan();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (tone != null) tone.release();
    }

    @Override
    public void onBackPressed() {
        if (tracking != null) { tracking = null; setListTitles(); render(); return; }
        super.onBackPressed();
    }

    // ---------------- Escaneo ----------------

    private boolean hasPermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.BLUETOOTH_SCAN);
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
                need.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (need.isEmpty()) return true;
        requestPermissions(need.toArray(new String[0]), 21);
        return false;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != 21) return;
        boolean scanOk = true;
        for (int i = 0; i < perms.length; i++) {
            if (res[i] != PackageManager.PERMISSION_GRANTED && !Manifest.permission.ACCESS_FINE_LOCATION.equals(perms[i]))
                scanOk = false;
        }
        if (scanOk) startScan();
        else status.setText("Sin el permiso «Dispositivos cercanos» no se puede buscar.");
    }

    private void startScan() {
        if (adapter == null) { status.setText("Este móvil no tiene Bluetooth."); return; }
        if (!hasPermissions()) return;
        if (!adapter.isEnabled()) {
            status.setText("Activa el Bluetooth y vuelve a pulsar «Buscar aparatos».");
            try { startActivity(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); } catch (Exception ignored) { }
            return;
        }
        LocationManager lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        boolean locOn = lm == null || Build.VERSION.SDK_INT < 28 || lm.isLocationEnabled();
        try {
            le = adapter.getBluetoothLeScanner();
            if (le != null) {
                ScanSettings st = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build();
                le.startScan(null, st, leCallback);
            }
            IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND);
            f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
            registerReceiver(classic, f);
            adapter.startDiscovery();
            scanning = true;
        } catch (Exception e) {
            status.setText("No se pudo empezar a buscar: " + e.getMessage());
            return;
        }
        scanBtn.setText("Parar búsqueda");
        scanBtn.setBackground(bg(RED, px(16)));
        status.setText(locOn ? "Buscando…" : "Buscando… (activa la Ubicación del móvil para ver también las balizas)");
        handler.removeCallbacks(refresher);
        handler.removeCallbacks(beeper);
        handler.post(refresher);
        handler.post(beeper);
    }

    private void stopScan() {
        if (!scanning) return;
        scanning = false;
        try { if (le != null) le.stopScan(leCallback); } catch (Exception ignored) { }
        try { adapter.cancelDiscovery(); } catch (Exception ignored) { }
        try { unregisterReceiver(classic); } catch (Exception ignored) { }
        handler.removeCallbacks(refresher);
        handler.removeCallbacks(beeper);
        scanBtn.setText("Buscar aparatos");
        scanBtn.setBackground(bg(BLUE, px(16)));
        status.setText(devices.size() + " aparatos encontrados. Búsqueda parada.");
    }

    private final ScanCallback leCallback = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { onLe(r); }
        @Override public void onBatchScanResults(List<ScanResult> rs) { for (ScanResult r : rs) onLe(r); }
        @Override public void onScanFailed(int code) { ui(() -> status.setText("Error al buscar (" + code + ")")); }
    };

    private void onLe(ScanResult r) {
        BluetoothDevice d = r.getDevice();
        ScanRecord rec = r.getScanRecord();
        String name = null;
        try { name = d.getName(); } catch (Exception ignored) { }
        if ((name == null || name.isEmpty()) && rec != null) name = rec.getDeviceName();
        String kind = rec == null ? "" : guessLe(rec);
        int tx = rec != null && rec.getTxPowerLevel() != Integer.MIN_VALUE ? rec.getTxPowerLevel() : Integer.MIN_VALUE;
        update(d.getAddress(), name, kind, r.getRssi(), tx, "BLE");
    }

    private final BroadcastReceiver classic = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(i.getAction())) {
                // La búsqueda clásica dura ~12 s: se relanza mientras sigamos buscando
                if (scanning) try { adapter.startDiscovery(); } catch (Exception ignored) { }
                return;
            }
            BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (d == null) return;
            short rssi = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE);
            String name = null;
            try { name = d.getName(); } catch (Exception ignored) { }
            String kind = "";
            try { kind = guessClass(d.getBluetoothClass()); } catch (Exception ignored) { }
            update(d.getAddress(), name, kind, rssi == Short.MIN_VALUE ? -100 : rssi, Integer.MIN_VALUE, "Clásico");
        }
    };

    private synchronized void update(String addr, String name, String kind, int rssi, int tx, String src) {
        Dev d = devices.get(addr);
        if (d == null) { d = new Dev(); d.address = addr; devices.put(addr, d); }
        if (name != null && !name.isEmpty()) d.name = name;
        if (kind != null && !kind.isEmpty()) d.kind = kind;
        if (tx != Integer.MIN_VALUE) d.tx = tx;
        if (!d.source.contains(src)) d.source = d.source.isEmpty() ? src : d.source + " + " + src;
        d.rssi = rssi;
        d.seen = System.currentTimeMillis();
        d.history.add(rssi);
        while (d.history.size() > 8) d.history.remove(0);
    }

    // ---------------- Pantalla ----------------

    private synchronized void render() {
        list.removeAllViews();
        long now = System.currentTimeMillis();
        if (tracking != null) { renderTracking(devices.get(tracking)); return; }
        List<Dev> all = new ArrayList<>(devices.values());
        all.sort((a, b) -> Integer.compare(smooth(b), smooth(a)));
        int visible = 0;
        for (Dev d : all) {
            boolean gone = now - d.seen > 20000;
            String title = (d.name.isEmpty() ? "Sin nombre" : d.name);
            String detail = (d.kind.isEmpty() ? "" : d.kind + " · ") + distanceText(d) + " · " + d.rssi + " dBm"
                    + (gone ? " · ya no se ve" : "") + "\n" + d.address + " · " + d.source;
            final String addr = d.address;
            addSpaced(list, listRow(icon(d) + " " + title, detail, v -> { tracking = addr; render(); }));
            if (!gone) visible++;
        }
        if (scanning) status.setText("Buscando… " + visible + " aparatos cerca ahora (" + devices.size() + " en total)");
        if (all.isEmpty()) addSpaced(list, listRow("Aún no hay nada", "Espera unos segundos…", null));
    }

    private void renderTracking(Dev d) {
        if (d == null) { tracking = null; setListTitles(); render(); return; }
        setTitles("Localizar", "Muévete despacio y gira el móvil: cuanto más alto el número y más rápido el pitido, más cerca estás.");
        long age = System.currentTimeMillis() - d.seen;
        int s = smooth(d);
        TextView name = label(icon(d) + " " + (d.name.isEmpty() ? d.address : d.name), 20, TXT, true);
        name.setPadding(0, px(10), 0, px(4));
        list.addView(name);
        if (!d.kind.isEmpty()) list.addView(label(d.kind, 14, SUB, false));
        TextView big = label(age > 8000 ? "—" : s + " dBm", 54, signalColor(s), true);
        big.setPadding(0, px(18), 0, px(4));
        list.addView(big);
        list.addView(label(age > 8000 ? "No se recibe señal: aléjate un poco o cambia de sitio" : distanceText(d), 18, TXT, true));
        // Barra de cercanía
        int pct = Math.max(0, Math.min(100, (s + 100) * 100 / 60));
        LinearLayout bar = hbox();
        bar.setBackground(bg(PANEL, px(10)));
        TextView fill = new TextView(this);
        fill.setBackground(bg(signalColor(s), px(10)));
        bar.addView(fill, new LinearLayout.LayoutParams(0, px(22), Math.max(1, pct)));
        bar.addView(new TextView(this), new LinearLayout.LayoutParams(0, px(22), Math.max(1, 100 - pct)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, px(18), 0, px(10));
        list.addView(bar, lp);
        String trend = trend(d);
        if (!trend.isEmpty()) list.addView(label(trend, 18, TXT, true));
        TextView info = label("\n" + d.address + " · " + d.source, 12, SUB, false);
        list.addView(info);
        addSpaced(list, button("Volver a la lista", BTN, v -> { tracking = null; setListTitles(); render(); }));
    }

    private void beepIfTracking() {
        if (tracking == null || tone == null) return;
        Dev d = devices.get(tracking);
        if (d == null || System.currentTimeMillis() - d.seen > 8000) return;
        int s = smooth(d);
        long interval = s > -50 ? 250 : s > -60 ? 450 : s > -70 ? 800 : s > -80 ? 1300 : 2000;
        long now = System.currentTimeMillis();
        if (now - lastBeep >= interval) {
            lastBeep = now;
            try { tone.startTone(ToneGenerator.TONE_PROP_BEEP, 80); } catch (Exception ignored) { }
        }
    }

    // ---------------- Ayudas ----------------

    private static int smooth(Dev d) {
        if (d.history.isEmpty()) return d.rssi;
        int sum = 0;
        int n = Math.min(4, d.history.size());
        for (int i = d.history.size() - n; i < d.history.size(); i++) sum += d.history.get(i);
        return sum / n;
    }

    private static String trend(Dev d) {
        if (d.history.size() < 6) return "";
        int n = d.history.size();
        int recent = (d.history.get(n - 1) + d.history.get(n - 2) + d.history.get(n - 3)) / 3;
        int older = (d.history.get(n - 4) + d.history.get(n - 5) + d.history.get(n - 6)) / 3;
        if (recent - older >= 4) return "🔥 Te acercas";
        if (older - recent >= 4) return "❄️ Te alejas";
        return "";
    }

    private static String distanceText(Dev d) {
        int tx = d.tx != Integer.MIN_VALUE && d.tx < 0 ? d.tx : -59;
        double m = Math.pow(10, (tx - smooth(d)) / 20.0);
        if (m < 1) return "a menos de 1 m";
        if (m < 10) return String.format(Locale.ROOT, "a unos %.0f m", m);
        if (m < 30) return "a unos " + (Math.round(m / 5) * 5) + " m";
        return "lejos (+30 m)";
    }

    private int signalColor(int s) {
        return s > -55 ? GREEN : s > -70 ? 0xFFE0A000 : s > -85 ? 0xFFE06A00 : RED;
    }

    private static String icon(Dev d) {
        String k = d.kind.toLowerCase(Locale.ROOT);
        if (k.contains("casco") || k.contains("audio") || k.contains("altavoz")) return "🎧";
        if (k.contains("baliza") || k.contains("airtag") || k.contains("tile") || k.contains("localizador")) return "📍";
        if (k.contains("reloj") || k.contains("pulsera")) return "⌚";
        if (k.contains("móvil") || k.contains("apple")) return "📱";
        if (k.contains("ordenador")) return "💻";
        if (k.contains("tele")) return "📺";
        if (k.contains("coche")) return "🚗";
        return "🔵";
    }

    private static String guessClass(BluetoothClass c) {
        if (c == null) return "";
        switch (c.getMajorDeviceClass()) {
            case BluetoothClass.Device.Major.AUDIO_VIDEO:
                int dev = c.getDeviceClass();
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO) return "Audio del coche";
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER) return "Altavoz";
                if (dev == BluetoothClass.Device.AUDIO_VIDEO_VIDEO_DISPLAY_AND_LOUDSPEAKER) return "Tele / pantalla";
                return "Cascos / audio";
            case BluetoothClass.Device.Major.PHONE: return "Móvil";
            case BluetoothClass.Device.Major.COMPUTER: return "Ordenador / tablet";
            case BluetoothClass.Device.Major.WEARABLE: return "Reloj / pulsera";
            case BluetoothClass.Device.Major.PERIPHERAL: return "Teclado / ratón / mando";
            case BluetoothClass.Device.Major.HEALTH: return "Aparato de salud";
            case BluetoothClass.Device.Major.TOY: return "Juguete";
            case BluetoothClass.Device.Major.IMAGING: return "Impresora / cámara";
            default: return "";
        }
    }

    private static String guessLe(ScanRecord rec) {
        SparseArray<byte[]> m = rec.getManufacturerSpecificData();
        List<ParcelUuid> uuids = rec.getServiceUuids();
        if (uuids != null) {
            for (ParcelUuid u : uuids) {
                String s = u.getUuid().toString().substring(4, 8).toLowerCase(Locale.ROOT);
                switch (s) {
                    case "feaa": return "Baliza (Eddystone)";
                    case "feed": case "feec": return "Localizador Tile";
                    case "fe2c": return "Cascos / audio (Fast Pair)";
                    case "fd5a": return "Localizador Samsung SmartTag";
                    case "fe95": return "Aparato Xiaomi";
                    case "180d": return "Reloj / pulsera (pulsómetro)";
                    case "110b": case "110a": return "Cascos / audio";
                    default: break;
                }
            }
        }
        if (m != null && m.size() > 0) {
            int id = m.keyAt(0);
            byte[] data = m.valueAt(0);
            switch (id) {
                case 0x004C:
                    if (data != null && data.length >= 2 && data[0] == 0x02 && data[1] == 0x15) return "Baliza (iBeacon)";
                    if (data != null && data.length >= 1 && data[0] == 0x12) return "Apple AirTag / Buscar";
                    if (data != null && data.length >= 1 && data[0] == 0x07) return "Cascos Apple (AirPods/Beats)";
                    return "Aparato Apple (iPhone, reloj…)";
                case 0x0075: return "Aparato Samsung";
                case 0x0006: return "Aparato Microsoft / Windows";
                case 0x00E0: return "Aparato Google";
                case 0x0157: return "Pulsera / reloj Huami (Amazfit)";
                case 0x038F: return "Aparato Xiaomi";
                case 0x0087: return "Garmin";
                case 0x0059: return "Nordic (balizas, sensores)";
                case 0x004F: return "Aparato JBL / Harman";
                case 0x0110: return "Aparato Sony";
                case 0x009E: return "Bose";
                default: return "";
            }
        }
        return "";
    }
}
