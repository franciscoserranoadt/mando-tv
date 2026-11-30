package com.fserrano.mandotv;

import android.app.AlertDialog;
import android.content.Intent;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.MifareClassic;
import android.nfc.tech.MifareUltralight;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Leer y grabar etiquetas NFC: texto, web, wifi del bar, WhatsApp, teléfono… */
public class NfcActivity extends ToolActivity implements NfcAdapter.ReaderCallback {

    private static final String[] TYPES = {"Wifi (conectar al tocar)", "Enlace web", "WhatsApp", "Teléfono", "Texto"};
    private static final String[] URI_PREFIX = {"", "http://www.", "https://www.", "http://", "https://", "tel:", "mailto:"};

    private NfcAdapter nfc;
    private LinearLayout result;
    private TextView modeRead, modeWrite, waiting;
    private LinearLayout writeBox;
    private EditText f1, f2;
    private CheckBox lock;
    private int writeType = 0;
    private volatile NdefMessage pending;   // mensaje a grabar en la próxima etiqueta
    private volatile boolean pendingLock;
    private NdefMessage lastRead;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setTitles("NFC", "Lee etiquetas, tarjetas y llaveros NFC, o graba en ellas el wifi del bar, una web, tu WhatsApp…");
        nfc = NfcAdapter.getDefaultAdapter(this);

        LinearLayout modes = hbox();
        modes.setBackground(bg(PANEL, px(22)));
        modes.setPadding(px(4), px(4), px(4), px(4));
        modeRead = label("Leer", 14, TXT, true);
        modeWrite = label("Grabar", 14, TXT, true);
        modeRead.setOnClickListener(v -> setWrite(false));
        modeWrite.setOnClickListener(v -> setWrite(true));
        modes.addView(modeRead, new LinearLayout.LayoutParams(0, px(42), 1));
        modes.addView(modeWrite, new LinearLayout.LayoutParams(0, px(42), 1));
        addSpaced(content, modes);

        waiting = label("", 16, TXT, true);
        waiting.setPadding(0, px(14), 0, px(10));
        content.addView(waiting);

        writeBox = vbox();
        content.addView(writeBox);
        buildWriteBox();

        result = vbox();
        content.addView(result);
        setWrite(false);

        if (nfc == null) {
            waiting.setText("Este móvil no tiene NFC.");
        } else if (!nfc.isEnabled()) {
            waiting.setText("El NFC está apagado.");
            addSpaced(content, button("Activar NFC", BLUE, v -> {
                try { startActivity(new Intent(Settings.ACTION_NFC_SETTINGS)); } catch (Exception ignored) { }
            }));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (nfc != null && nfc.isEnabled()) {
            int flags = NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B | NfcAdapter.FLAG_READER_NFC_F
                    | NfcAdapter.FLAG_READER_NFC_V;
            try { nfc.enableReaderMode(this, this, flags, null); } catch (Exception ignored) { }
            if (waiting.getText().toString().startsWith("El NFC está apagado")) setWrite(pending != null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (nfc != null) try { nfc.disableReaderMode(this); } catch (Exception ignored) { }
    }

    private void setWrite(boolean w) {
        modeRead.setBackground(bg(w ? PANEL : BLUE, px(18)));
        modeWrite.setBackground(bg(w ? BLUE : PANEL, px(18)));
        writeBox.setVisibility(w ? View.VISIBLE : View.GONE);
        result.setVisibility(w ? View.GONE : View.VISIBLE);
        if (!w) { pending = null; waiting.setText("📶 Acerca una etiqueta NFC a la parte de atrás del móvil"); }
        else waiting.setText(pending == null ? "Elige qué quieres grabar" : "📶 Acerca la etiqueta para grabar…");
    }

    // ---------------- Grabar ----------------

    private void buildWriteBox() {
        writeBox.removeAllViews();
        LinearLayout types = vbox();
        for (int i = 0; i < TYPES.length; i++) {
            final int t = i;
            TextView b = button((i == writeType ? "● " : "○ ") + TYPES[i], i == writeType ? BTN : PANEL, v -> {
                writeType = t; pending = null; buildWriteBox(); setWrite(true);
            });
            b.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            addSpaced(types, b);
        }
        writeBox.addView(types);

        f1 = field("", null);
        f2 = field("", null);
        switch (writeType) {
            case 0:
                f1.setHint("Nombre del wifi (SSID)");
                f2.setHint("Contraseña (vacía si es abierto)");
                break;
            case 1:
                f1.setHint("Dirección web, ej.: lapiruleta.es");
                f1.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
                break;
            case 2:
                f1.setHint("Número de WhatsApp, ej.: 912002024");
                f1.setInputType(InputType.TYPE_CLASS_PHONE);
                f2.setHint("Mensaje inicial (opcional)");
                break;
            case 3:
                f1.setHint("Número de teléfono");
                f1.setInputType(InputType.TYPE_CLASS_PHONE);
                break;
            default:
                f1.setHint("Texto a grabar");
                f1.setSingleLine(false);
                break;
        }
        writeBox.addView(f1);
        if (writeType == 0 || writeType == 2) writeBox.addView(f2);

        lock = new CheckBox(this);
        lock.setText("Bloquear la etiqueta después (nadie podrá cambiarla, ni tú)");
        lock.setTextColor(SUB);
        writeBox.addView(lock);

        addSpaced(writeBox, button("Preparar y grabar", GREEN, v -> prepareWrite()));
        if (lastRead != null) {
            addSpaced(writeBox, button("Copiar la última etiqueta leída", BTN, v -> {
                pending = lastRead; pendingLock = false; setWrite(true);
            }));
        }
    }

    private void prepareWrite() {
        String a = f1.getText().toString().trim();
        String b = f2.getText().toString();
        if (a.isEmpty()) { toast("Rellena el campo"); return; }
        NdefRecord rec;
        try {
            switch (writeType) {
                case 0: rec = wifiRecord(a, b); break;
                case 1:
                    if (!a.matches("(?i)^[a-z]+:.*")) a = "https://" + a;
                    rec = NdefRecord.createUri(a);
                    break;
                case 2: {
                    String num = a.replaceAll("[^0-9]", "");
                    if (num.length() == 9) num = "34" + num;
                    String url = "https://wa.me/" + num + (b.trim().isEmpty() ? "" : "?text=" + java.net.URLEncoder.encode(b.trim(), "UTF-8"));
                    rec = NdefRecord.createUri(url);
                    break;
                }
                case 3: rec = NdefRecord.createUri("tel:" + a.replaceAll("[^0-9+]", "")); break;
                default: rec = NdefRecord.createTextRecord("es", a); break;
            }
        } catch (Exception e) {
            toast("Datos no válidos: " + e.getMessage());
            return;
        }
        final NdefMessage msg = new NdefMessage(rec);
        if (lock.isChecked()) {
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("¿Bloquear la etiqueta?")
                    .setMessage("Después de grabarla quedará bloqueada para siempre: no se podrá borrar ni cambiar.")
                    .setPositiveButton("Sí, bloquear", (d, w) -> { pending = msg; pendingLock = true; setWrite(true); })
                    .setNegativeButton("Cancelar", null)
                    .show();
        } else {
            pending = msg;
            pendingLock = false;
            setWrite(true);
        }
    }

    /** Registro wifi estándar (Wi-Fi Simple Config): Android ofrece conectarse al tocar la etiqueta. */
    private static NdefRecord wifiRecord(String ssid, String pass) {
        ByteArrayOutputStream cred = new ByteArrayOutputStream();
        boolean open = pass == null || pass.isEmpty();
        tlv(cred, 0x1026, new byte[]{1});
        tlv(cred, 0x1045, ssid.getBytes(StandardCharsets.UTF_8));
        tlv(cred, 0x1003, open ? new byte[]{0x00, 0x01} : new byte[]{0x00, 0x20});
        tlv(cred, 0x100F, open ? new byte[]{0x00, 0x01} : new byte[]{0x00, 0x08});
        tlv(cred, 0x1027, open ? new byte[0] : pass.getBytes(StandardCharsets.UTF_8));
        tlv(cred, 0x1020, new byte[]{(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF});
        ByteArrayOutputStream all = new ByteArrayOutputStream();
        tlv(all, 0x100E, cred.toByteArray());
        return NdefRecord.createMime("application/vnd.wfa.wsc", all.toByteArray());
    }

    private static void tlv(ByteArrayOutputStream o, int type, byte[] v) {
        o.write((type >> 8) & 0xFF);
        o.write(type & 0xFF);
        o.write((v.length >> 8) & 0xFF);
        o.write(v.length & 0xFF);
        o.write(v, 0, v.length);
    }

    // ---------------- Al acercar una etiqueta ----------------

    @Override
    public void onTagDiscovered(Tag tag) {
        NdefMessage toWrite = pending;
        if (toWrite != null) { write(tag, toWrite, pendingLock); return; }
        read(tag);
    }

    private void write(Tag tag, NdefMessage msg, boolean makeReadOnly) {
        String err = null;
        try {
            Ndef ndef = Ndef.get(tag);
            if (ndef != null) {
                ndef.connect();
                if (!ndef.isWritable()) err = "Esta etiqueta está bloqueada (solo lectura)";
                else if (ndef.getMaxSize() < msg.toByteArray().length)
                    err = "No cabe: la etiqueta tiene " + ndef.getMaxSize() + " bytes y hacen falta " + msg.toByteArray().length;
                else {
                    ndef.writeNdefMessage(msg);
                    if (makeReadOnly && ndef.canMakeReadOnly()) ndef.makeReadOnly();
                }
                ndef.close();
            } else {
                NdefFormatable f = NdefFormatable.get(tag);
                if (f == null) err = "Esta etiqueta no admite grabar (no es NDEF)";
                else {
                    f.connect();
                    if (makeReadOnly) f.formatReadOnly(msg); else f.format(msg);
                    f.close();
                }
            }
        } catch (Exception e) {
            err = "No se pudo grabar. Mantén la etiqueta quieta y vuelve a intentarlo (" + e.getMessage() + ")";
        }
        final String e2 = err;
        ui(() -> {
            if (e2 == null) {
                pending = null;
                toast("✅ Etiqueta grabada");
                waiting.setText("✅ Grabada. Pulsa «Preparar y grabar» para otra.");
            } else {
                toast(e2);
                waiting.setText("⚠️ " + e2);
            }
        });
    }

    private void read(Tag tag) {
        final StringBuilder info = new StringBuilder();
        info.append("ID: ").append(hex(tag.getId(), ":")).append("\n");
        StringBuilder techs = new StringBuilder();
        for (String t : tag.getTechList()) {
            if (techs.length() > 0) techs.append(", ");
            techs.append(t.substring(t.lastIndexOf('.') + 1));
        }
        info.append("Tipo: ").append(techs).append("\n");
        MifareUltralight mu = MifareUltralight.get(tag);
        if (mu != null) info.append("Chip: Mifare Ultralight / NTAG").append("\n");
        MifareClassic mc = MifareClassic.get(tag);
        if (mc != null) info.append("Chip: Mifare Classic (").append(mc.getSize()).append(" bytes) · típico de tarjetas de acceso y bonos\n");

        final StringBuilder body = new StringBuilder();
        NdefMessage msg = null;
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                info.append("Capacidad: ").append(ndef.getMaxSize()).append(" bytes · ")
                        .append(ndef.isWritable() ? "se puede grabar" : "bloqueada").append("\n");
                msg = ndef.getNdefMessage();
                ndef.close();
            } catch (Exception e) {
                info.append("No se pudo leer el contenido: ").append(e.getMessage()).append("\n");
            }
        } else if (NdefFormatable.get(tag) != null) {
            info.append("Vacía (sin formatear): se puede grabar\n");
        }
        if (msg != null) {
            for (NdefRecord r : msg.getRecords()) body.append("• ").append(describe(r)).append("\n");
        }
        final NdefMessage read = msg;
        ui(() -> {
            lastRead = read;
            result.removeAllViews();
            addSpaced(result, listRow("Etiqueta leída", info.toString().trim(), null));
            if (body.length() > 0) addSpaced(result, listRow("Contenido", body.toString().trim(), null));
            else addSpaced(result, listRow("Contenido", "Vacía o con datos que no son NDEF", null));
            if (read != null) {
                addSpaced(result, button("Copiar a otra etiqueta", BTN, v -> {
                    pending = read; pendingLock = false;
                    modeWrite.performClick();
                    waiting.setText("📶 Acerca la etiqueta nueva para copiar…");
                }));
                String uri = firstUri(read);
                if (uri != null) addSpaced(result, button("Abrir " + uri, BLUE, v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(uri))); } catch (Exception ignored) { }
                }));
            }
            buildWriteBox();
            toast("Etiqueta leída");
        });
    }

    private static String firstUri(NdefMessage m) {
        for (NdefRecord r : m.getRecords()) {
            android.net.Uri u = r.toUri();
            if (u != null && !"application/vnd.wfa.wsc".equals(mime(r))) return u.toString();
        }
        return null;
    }

    private static String mime(NdefRecord r) {
        return r.getTnf() == NdefRecord.TNF_MIME_MEDIA ? new String(r.getType(), StandardCharsets.US_ASCII) : "";
    }

    private static String describe(NdefRecord r) {
        try {
            if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(r.getType(), NdefRecord.RTD_TEXT)) {
                byte[] p = r.getPayload();
                int langLen = p[0] & 0x3F;
                boolean utf16 = (p[0] & 0x80) != 0;
                return "Texto: " + new String(p, 1 + langLen, p.length - 1 - langLen,
                        utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8);
            }
            if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(r.getType(), NdefRecord.RTD_URI)) {
                byte[] p = r.getPayload();
                int code = p[0] & 0xFF;
                String pre = code < URI_PREFIX.length ? URI_PREFIX[code] : "";
                return "Enlace: " + pre + new String(p, 1, p.length - 1, StandardCharsets.UTF_8);
            }
            String m = mime(r);
            if ("application/vnd.wfa.wsc".equals(m)) return "Wifi: " + wifiSsid(r.getPayload());
            if (!m.isEmpty()) return "Datos " + m + " (" + r.getPayload().length + " bytes)";
            android.net.Uri u = r.toUri();
            if (u != null) return "Enlace: " + u;
            return "Datos (" + r.getPayload().length + " bytes): " + hex(Arrays.copyOf(r.getPayload(), Math.min(24, r.getPayload().length)), " ");
        } catch (Exception e) {
            return "Datos no reconocidos";
        }
    }

    private static String wifiSsid(byte[] p) {
        for (int i = 0; i + 4 <= p.length; ) {
            int t = ((p[i] & 0xFF) << 8) | (p[i + 1] & 0xFF);
            int l = ((p[i + 2] & 0xFF) << 8) | (p[i + 3] & 0xFF);
            if (t == 0x100E) { i += 4; continue; }  // entra en la credencial
            if (t == 0x1045 && i + 4 + l <= p.length) return new String(p, i + 4, l, StandardCharsets.UTF_8);
            i += 4 + l;
        }
        return "(sin nombre)";
    }

    private static String hex(byte[] b, String sep) {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < b.length; i++) {
            if (i > 0) s.append(sep);
            s.append(String.format(Locale.ROOT, "%02X", b[i]));
        }
        return s.toString();
    }
}
