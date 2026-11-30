package com.fserrano.mandotv;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Escáner de la red wifi: qué aparatos están conectados (móviles, teles, impresoras, cámaras…). */
public class NetScanActivity extends ToolActivity {

    private static final int[] PORTS = {80, 443, 62078, 8008, 8009, 7000, 554, 9100, 631, 445, 139, 22, 53, 8080,
            5000, 1900, 8443, 3000, 6466, 8001, 8060, 515, 5353, 49152};

    static final class Host {
        final String ip;
        final long order;
        String name = "";
        String kind = "";
        final List<Integer> open = Collections.synchronizedList(new ArrayList<>());
        Host(String ip, long order) { this.ip = ip; this.order = order; }
    }

    private final Map<Long, Host> hosts = Collections.synchronizedMap(new TreeMap<>());
    private ExecutorService pool;
    private String myIp = "", gateway = "", base = "";
    private volatile boolean running;
    private final AtomicInteger done = new AtomicInteger();
    private LinearLayout list;
    private TextView status, scanBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitles("Aparatos en tu wifi", "Busca todos los aparatos conectados a la misma red que el móvil: móviles, teles, "
                + "impresoras, cámaras, el router… Útil para ver si alguien está usando el wifi del bar.");
        scanBtn = button("Buscar en la red", BLUE, v -> { if (running) stop(); else start(); });
        addSpaced(content, scanBtn);
        status = label("", 13, SUB, false);
        status.setGravity(Gravity.START);
        status.setPadding(px(4), px(4), 0, px(6));
        content.addView(status);
        list = vbox();
        content.addView(list);
        start();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stop();
    }

    // ---------------- Red ----------------

    private boolean readNetwork() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network wifi = null;
        for (Network n : cm.getAllNetworks()) {
            NetworkCapabilities c = cm.getNetworkCapabilities(n);
            if (c != null && (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) {
                wifi = n;
                break;
            }
        }
        if (wifi == null) return false;
        LinkProperties lp = cm.getLinkProperties(wifi);
        if (lp == null) return false;
        for (LinkAddress la : lp.getLinkAddresses()) {
            if (la.getAddress() instanceof Inet4Address) { myIp = la.getAddress().getHostAddress(); break; }
        }
        for (RouteInfo r : lp.getRoutes()) {
            if (r.getGateway() instanceof Inet4Address && !r.getGateway().isAnyLocalAddress()) {
                gateway = r.getGateway().getHostAddress();
                break;
            }
        }
        if (myIp.isEmpty()) return false;
        base = myIp.substring(0, myIp.lastIndexOf('.') + 1);
        return true;
    }

    private void start() {
        if (!readNetwork()) {
            status.setText("Conecta el móvil a un wifi para poder buscar.");
            return;
        }
        hosts.clear();
        list.removeAllViews();
        done.set(0);
        running = true;
        scanBtn.setText("Parar");
        scanBtn.setBackground(bg(RED, px(16)));
        pool = Executors.newFixedThreadPool(48);
        for (int i = 1; i <= 254; i++) {
            final String ip = base + i;
            final int last = i;
            pool.execute(() -> probe(ip, last));
        }
        new Thread(() -> {
            try {
                pool.shutdown();
                pool.awaitTermination(90, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) { }
            // Nombres de las teles y aparatos que se anuncian en la red
            try {
                for (Discovery.Found f : Discovery.search(getApplicationContext())) {
                    Host h = findHost(f.ip);
                    if (h == null) {
                        h = new Host(f.ip, order(f.ip));
                        hosts.put(h.order, h);
                    }
                    if (f.type >= 0 || h.kind.isEmpty()) h.kind = f.label;
                }
            } catch (Exception ignored) { }
            ui(() -> { running = false; finishUi(); });
        }).start();
        tick();
    }

    private void stop() {
        running = false;
        if (pool != null) pool.shutdownNow();
        finishUi();
    }

    private void finishUi() {
        scanBtn.setText("Buscar otra vez");
        scanBtn.setBackground(bg(BLUE, px(16)));
        render();
        status.setText(hosts.size() + " aparatos encontrados en " + base + "x. Puede que alguno dormido no aparezca.");
    }

    private void tick() {
        if (!running) return;
        render();
        status.setText("Buscando… " + Math.min(100, done.get() * 100 / 254) + "% · " + hosts.size() + " aparatos");
        handler.postDelayed(this::tick, 700);
    }

    private void probe(String ip, int last) {
        if (!running) return;
        boolean alive = ip.equals(myIp) || ip.equals(gateway);
        List<Integer> open = new ArrayList<>();
        try {
            if (InetAddress.getByName(ip).isReachable(350)) alive = true;
        } catch (Exception ignored) { }
        for (int port : PORTS) {
            if (!running) return;
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(ip, port), alive ? 220 : 160);
                open.add(port);
                alive = true;
            } catch (ConnectException e) {
                alive = true;   // «conexión rechazada» = hay un aparato que responde
            } catch (SocketTimeoutException ignored) {
            } catch (Exception ignored) { }
        }
        if (alive) {
            Host h = new Host(ip, order(ip));
            h.open.addAll(open);
            try {
                String n = InetAddress.getByName(ip).getCanonicalHostName();
                if (n != null && !n.equals(ip)) h.name = n.replace(".lan", "").replace(".home", "").replace(".local", "");
            } catch (Exception ignored) { }
            h.kind = guess(h);
            hosts.put(h.order, h);
        }
        done.incrementAndGet();
    }

    private Host findHost(String ip) {
        synchronized (hosts) {
            for (Host h : hosts.values()) if (h.ip.equals(ip)) return h;
        }
        return null;
    }

    private static long order(String ip) {
        long v = 0;
        for (String p : ip.split("\\.")) v = v * 256 + Integer.parseInt(p);
        return v;
    }

    private String guess(Host h) {
        if (h.ip.equals(myIp)) return "Este móvil";
        if (h.ip.equals(gateway)) return "Router (puerta de enlace)";
        List<Integer> o = h.open;
        String n = h.name.toLowerCase();
        if (o.contains(62078)) return "iPhone / iPad";
        if (n.contains("iphone") || n.contains("ipad")) return "iPhone / iPad";
        if (n.contains("android") || n.contains("galaxy") || n.contains("redmi") || n.contains("xiaomi")) return "Móvil Android";
        if (o.contains(9100) || o.contains(631) || o.contains(515)) return "Impresora";
        if (o.contains(554)) return "Cámara IP / grabador";
        if (o.contains(8008) || o.contains(8009) || o.contains(6466)) return "Chromecast / Google TV / Android TV";
        if (o.contains(8001)) return "Tele Samsung";
        if (o.contains(8060)) return "Roku";
        if (o.contains(3000)) return "Tele LG / aparato con web";
        if (o.contains(7000)) return "Aparato Apple (AirPlay)";
        if (o.contains(445) || o.contains(139)) return "Ordenador Windows / disco en red";
        if (o.contains(22)) return "Ordenador Linux / Raspberry / NAS";
        if (o.contains(80) || o.contains(443) || o.contains(8080)) return "Aparato con página web";
        return "Aparato (móvil, tablet…)";
    }

    // ---------------- Pantalla ----------------

    private void render() {
        list.removeAllViews();
        List<Host> all;
        synchronized (hosts) { all = new ArrayList<>(hosts.values()); }
        if (!gateway.isEmpty()) {
            addSpaced(list, button("🌐 Abrir la página del router (" + gateway + ")", BTN,
                    v -> openWeb("http://" + gateway)));
        }
        for (Host h : all) {
            String title = icon(h.kind) + " " + (h.name.isEmpty() ? h.kind : h.name);
            StringBuilder d = new StringBuilder(h.ip);
            if (!h.name.isEmpty()) d.append(" · ").append(h.kind);
            List<Integer> open;
            synchronized (h.open) { open = new ArrayList<>(h.open); }
            if (!open.isEmpty()) d.append("\nPuertos: ").append(open.toString().replace("[", "").replace("]", ""));
            final Host hh = h;
            boolean web = open.contains(80) || open.contains(443) || open.contains(8080);
            addSpaced(list, listRow(title, d.toString(), web ? v -> openWeb((open.contains(80) ? "http://" : open.contains(443) ? "https://" : "http://")
                    + hh.ip + (!open.contains(80) && !open.contains(443) ? ":8080" : "")) : null));
        }
    }

    private void openWeb(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (Exception e) { toast("No hay navegador para abrir " + url); }
    }

    private static String icon(String k) {
        String s = k.toLowerCase();
        if (s.contains("router")) return "📡";
        if (s.contains("este móvil")) return "⭐";
        if (s.contains("iphone") || s.contains("móvil")) return "📱";
        if (s.contains("impresora")) return "🖨️";
        if (s.contains("cámara")) return "📹";
        if (s.contains("tele") || s.contains("tv") || s.contains("chromecast") || s.contains("roku")) return "📺";
        if (s.contains("ordenador")) return "💻";
        return "🔹";
    }
}
