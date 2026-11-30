package com.fserrano.mandotv;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lee archivos de mandos en formato Flipper (.ir) y genera las señales infrarrojas. */
final class IrFile {

    static final class Button {
        final String name;
        final IrCodes.Signal signal;   // null si el protocolo no es compatible
        Button(String name, IrCodes.Signal signal) { this.name = name; this.signal = signal; }
    }

    static List<Button> parse(String text) {
        List<Button> out = new ArrayList<>();
        String name = null, type = null, protocol = null, address = null, command = null, data = null;
        int freq = 38000;
        String[] lines = text.replace("\r", "").split("\n");
        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i].trim() : "#";
            boolean sep = line.startsWith("#") || line.startsWith("name:");
            if (sep && name != null) {
                IrCodes.Signal s = null;
                try {
                    if ("raw".equals(type)) s = raw(freq, data);
                    else if ("parsed".equals(type)) s = encode(protocol, hex(address), hex(command));
                } catch (Exception ignored) { s = null; }
                out.add(new Button(name, s));
                name = type = protocol = address = command = data = null;
                freq = 38000;
            }
            if (line.startsWith("#") || line.isEmpty()) continue;
            int c = line.indexOf(':');
            if (c < 0) continue;
            String k = line.substring(0, c).trim().toLowerCase(Locale.ROOT);
            String v = line.substring(c + 1).trim();
            switch (k) {
                case "name": name = v; break;
                case "type": type = v.toLowerCase(Locale.ROOT); break;
                case "protocol": protocol = v; break;
                case "address": address = v; break;
                case "command": command = v; break;
                case "frequency": try { freq = Integer.parseInt(v); } catch (Exception ignored) { } break;
                case "data": data = v; break;
                default: break;
            }
        }
        return out;
    }

    /** "04 00 00 00" → 0x00000004 (orden little-endian, como Flipper). */
    private static long hex(String s) {
        if (s == null) return 0;
        String[] p = s.trim().split("\\s+");
        long v = 0;
        for (int i = 0; i < p.length && i < 8; i++) v |= (Long.parseLong(p[i], 16) & 0xFF) << (8 * i);
        return v;
    }

    private static IrCodes.Signal raw(int freq, String data) {
        if (data == null) return null;
        String[] p = data.trim().split("\\s+");
        List<Integer> l = new ArrayList<>();
        for (String x : p) {
            if (x.isEmpty()) continue;
            int v = Math.abs((int) Double.parseDouble(x));
            if (v <= 0) v = 1;
            l.add(v);
        }
        // Android no deja enviar señales de más de 2 segundos: se recorta
        long tot = 0;
        int keep = l.size();
        for (int i = 0; i < l.size(); i++) { tot += l.get(i); if (tot > 1900000) { keep = i; break; } }
        while (l.size() > keep) l.remove(l.size() - 1);
        if (l.size() % 2 == 0 && !l.isEmpty()) l.remove(l.size() - 1); // debe acabar en pulso
        if (l.isEmpty()) return null;
        return new IrCodes.Signal(freq <= 0 ? 38000 : freq, arr(l));
    }

    // ---------------- Codificadores ----------------

    static IrCodes.Signal encode(String protocol, long a, long c) {
        if (protocol == null) return null;
        switch (protocol.toUpperCase(Locale.ROOT)) {
            case "NEC": return pulseDistance(38000, 9000, 4500, 560, 560, 1690,
                    bytesLsb(a & 0xFF, ~a & 0xFF, c & 0xFF, ~c & 0xFF), 32);
            case "NECEXT": return pulseDistance(38000, 9000, 4500, 560, 560, 1690,
                    bytesLsb(a & 0xFF, (a >> 8) & 0xFF, c & 0xFF, (c >> 8) & 0xFF), 32);
            case "NEC42": {
                long addr = a & 0x1FFF, cmd = c & 0xFF;
                long bits = addr | ((~addr & 0x1FFF) << 13) | (cmd << 26) | ((~cmd & 0xFF) << 34);
                return pulseDistance(38000, 9000, 4500, 560, 560, 1690, bits, 42);
            }
            case "SAMSUNG32": return pulseDistance(38000, 4500, 4500, 560, 560, 1690,
                    bytesLsb(a & 0xFF, a & 0xFF, c & 0xFF, ~c & 0xFF), 32);
            case "PIONEER": {
                IrCodes.Signal one = pulseDistance(40000, 8500, 4250, 530, 530, 1590,
                        bytesLsb(a & 0xFF, ~a & 0xFF, c & 0xFF, ~c & 0xFF), 32);
                return twice(one, 25000);
            }
            case "SIRC": return sirc(c, a, 5);
            case "SIRC15": return sirc(c, a, 8);
            case "SIRC20": return sirc(c, a, 13);
            case "RC5":
            case "RC5X": return rc5((int) (a & 0x1F), (int) (c & 0x7F));
            case "RC6": return rc6((int) (a & 0xFF), (int) (c & 0xFF));
            case "KASEIKYO": return kaseikyo(a, c);
            case "RCA": return rca((int) (a & 0xF), (int) (c & 0xFF));
            default: return null;
        }
    }

    private static long bytesLsb(long b0, long b1, long b2, long b3) {
        return (b0 & 0xFF) | ((b1 & 0xFF) << 8) | ((b2 & 0xFF) << 16) | ((b3 & 0xFF) << 24);
    }

    /** Pulso-distancia, bits enviados del menos al más significativo. */
    private static IrCodes.Signal pulseDistance(int freq, int hm, int hs, int mark, int s0, int s1, long bits, int n) {
        List<Integer> p = new ArrayList<>();
        p.add(hm); p.add(hs);
        for (int i = 0; i < n; i++) { p.add(mark); p.add(((bits >> i) & 1) == 1 ? s1 : s0); }
        p.add(mark);
        return new IrCodes.Signal(freq, arr(p));
    }

    private static IrCodes.Signal twice(IrCodes.Signal s, int gap) {
        int[] r = new int[s.pattern.length * 2 + 1];
        System.arraycopy(s.pattern, 0, r, 0, s.pattern.length);
        r[s.pattern.length] = gap;
        System.arraycopy(s.pattern, 0, r, s.pattern.length + 1, s.pattern.length);
        return new IrCodes.Signal(s.freq, r);
    }

    private static IrCodes.Signal sirc(long cmd, long addr, int addrBits) {
        int nbits = 7 + addrBits;
        long data = (cmd & 0x7F) | ((addr & ((1L << addrBits) - 1)) << 7);
        List<Integer> frame = new ArrayList<>();
        frame.add(2400); frame.add(600);
        for (int i = 0; i < nbits; i++) { frame.add(((data >> i) & 1) == 1 ? 1200 : 600); frame.add(600); }
        frame.remove(frame.size() - 1);
        int dur = 0;
        for (int v : frame) dur += v;
        List<Integer> p = new ArrayList<>();
        for (int r = 0; r < 3; r++) {
            p.addAll(frame);
            if (r < 2) p.add(Math.max(600, 45000 - dur));
        }
        return new IrCodes.Signal(40000, arr(p));
    }

    private static int rc5Toggle = 0;

    private static IrCodes.Signal rc5(int addr, int cmd) {
        rc5Toggle ^= 1;
        int s2 = (cmd & 0x40) == 0 ? 1 : 0;
        int bits = (1 << 13) | (s2 << 12) | (rc5Toggle << 11) | ((addr & 0x1F) << 6) | (cmd & 0x3F);
        List<Integer> lv = new ArrayList<>();
        for (int i = 13; i >= 0; i--) {
            boolean one = ((bits >> i) & 1) == 1;
            lv.add(one ? 0 : 1); lv.add(one ? 1 : 0);  // RC5: 1 = silencio-pulso
        }
        List<Integer> frame = manchester(lv, 889);
        List<Integer> p = new ArrayList<>(frame);
        p.add(90000);
        p.addAll(frame);
        return new IrCodes.Signal(36000, arr(p));
    }

    private static int rc6Toggle = 0;

    private static IrCodes.Signal rc6(int addr, int cmd) {
        rc6Toggle ^= 1;
        final int T = 444;
        List<Integer> lv = new ArrayList<>(); // cada elemento = medio bit de 444 µs (1 = pulso)
        for (int i = 0; i < 6; i++) lv.add(1);  // cabecera 2666 µs
        for (int i = 0; i < 2; i++) lv.add(0);  // 889 µs
        lv.add(1); lv.add(0);                   // bit de inicio = 1
        for (int i = 0; i < 3; i++) { lv.add(0); lv.add(1); } // modo 000
        if (rc6Toggle == 1) { lv.add(1); lv.add(1); lv.add(0); lv.add(0); }
        else { lv.add(0); lv.add(0); lv.add(1); lv.add(1); }
        int data = ((addr & 0xFF) << 8) | (cmd & 0xFF);
        for (int i = 15; i >= 0; i--) {
            boolean one = ((data >> i) & 1) == 1;
            lv.add(one ? 1 : 0); lv.add(one ? 0 : 1);
        }
        List<Integer> frame = manchester(lv, T);
        List<Integer> p = new ArrayList<>(frame);
        p.add(80000);
        p.addAll(frame);
        return new IrCodes.Signal(36000, arr(p));
    }

    /** Convierte una lista de medios bits (1 pulso / 0 silencio) en duraciones; empieza y acaba en pulso. */
    private static List<Integer> manchester(List<Integer> lv, int unit) {
        List<Integer> out = new ArrayList<>();
        int i = 0;
        while (i < lv.size() && lv.get(i) == 0) i++;
        int cur = 1, dur = 0;
        for (; i < lv.size(); i++) {
            int v = lv.get(i);
            if (v == cur) dur += unit;
            else { out.add(dur); cur = v; dur = unit; }
        }
        if (cur == 1) out.add(dur);
        return out;
    }

    /** Kaseikyo (Panasonic, Denon, JVC…): 48 bits. */
    private static IrCodes.Signal kaseikyo(long a, long c) {
        int genre2 = (int) (a & 0xF);
        int genre1 = (int) ((a >> 4) & 0xF);
        int vendor = (int) ((a >> 8) & 0xFFFF);
        int id = (int) ((a >> 24) & 0x3);
        int cmd = (int) (c & 0x3FF);
        int vp = vendor ^ (vendor >> 8);
        vp = (vp ^ (vp >> 4)) & 0xF;
        int[] b = new int[6];
        b[0] = vendor & 0xFF;
        b[1] = (vendor >> 8) & 0xFF;
        b[2] = vp | (genre1 << 4);
        b[3] = genre2 | ((cmd & 0xF) << 4);
        b[4] = (id << 6) | (cmd >> 4);
        b[5] = b[2] ^ b[3] ^ b[4];
        List<Integer> p = new ArrayList<>();
        p.add(3456); p.add(1728);
        for (int byt : b) for (int i = 0; i < 8; i++) { p.add(432); p.add(((byt >> i) & 1) == 1 ? 1296 : 432); }
        p.add(432);
        return new IrCodes.Signal(37000, arr(p));
    }

    /** RCA: 4 bits dirección + 8 bits orden + sus complementos, del más significativo al menos. */
    private static IrCodes.Signal rca(int addr, int cmd) {
        int data = (addr << 8) | cmd;            // 12 bits
        int full = (data << 12) | (~data & 0xFFF); // 24 bits
        List<Integer> p = new ArrayList<>();
        p.add(4000); p.add(4000);
        for (int i = 23; i >= 0; i--) { p.add(500); p.add(((full >> i) & 1) == 1 ? 2000 : 1000); }
        p.add(500);
        return new IrCodes.Signal(56000, arr(p));
    }

    private static int[] arr(List<Integer> l) {
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    private IrFile() {}
}
