package id.kemenag.min4batanghari.portal;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.print.PrintAttributes;
import android.print.PrintManager;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.OutputStream;

/** Save only generated Office and PDF documents through the Android system file picker. */
final class GuruDocumentExportBridge {
    private static final int CREATE_DOCUMENT = 14994;
    private static final int MAX_BYTES = 12 * 1024 * 1024;
    private static final String PDF = "application/pdf";
    private static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    private static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    private final Activity activity;
    private final WebView webView;
    private byte[] pending;

    GuruDocumentExportBridge(Activity activity, WebView webView) {
        this.activity = activity;
        this.webView = webView;
        webView.addJavascriptInterface(this, "PortalDocumentExport");
    }

    private boolean onBundledPortal() {
        return !activity.isFinishing() && !activity.isDestroyed()
            && "file:///android_asset/index.html".equals(webView.getUrl());
    }

    private void toast(String message) {
        if (!activity.isFinishing() && !activity.isDestroyed()) {
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        }
    }

    @JavascriptInterface public void save(String name, String mime, String encoded) {
        if (name == null || !name.matches("[A-Za-z0-9_-]{1,150}\\.(docx|xlsx|pdf)")
            || !(DOCX.equals(mime) && name.endsWith(".docx") || XLSX.equals(mime) && name.endsWith(".xlsx") || PDF.equals(mime) && name.endsWith(".pdf"))
            || encoded == null || encoded.length() > (MAX_BYTES * 4 / 3 + 4)) return;
        final byte[] bytes;
        try {
            bytes = Base64.decode(encoded, Base64.DEFAULT);
            if (bytes.length < 5 || bytes.length > MAX_BYTES) return;
            if (PDF.equals(mime)) {
                if (bytes[0] != 0x25 || bytes[1] != 0x50 || bytes[2] != 0x44 || bytes[3] != 0x46 || bytes[4] != 0x2d) return;
            } else if (bytes[0] != 0x50 || bytes[1] != 0x4b || bytes[2] != 3 || bytes[3] != 4) return;
        } catch (IllegalArgumentException ex) { return; }
        activity.runOnUiThread(() -> {
            if (!onBundledPortal()) return;
            if (pending != null) { toast("Selesaikan penyimpanan dokumen sebelumnya."); return; }
            pending = bytes;
            try {
                Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(mime);
                intent.putExtra(Intent.EXTRA_TITLE, name);
                activity.startActivityForResult(intent, CREATE_DOCUMENT);
            } catch (Exception ex) {
                pending = null;
                toast("Pemilih lokasi penyimpanan tidak tersedia.");
            }
        });
    }

    boolean handleResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != CREATE_DOCUMENT) return false;
        final byte[] bytes = pending;
        pending = null;
        if (resultCode != Activity.RESULT_OK || bytes == null || data == null || data.getData() == null) return true;
        final Uri uri = data.getData();
        new Thread(() -> {
            boolean ok = false;
            try (OutputStream out = activity.getContentResolver().openOutputStream(uri, "w")) {
                if (out != null) { out.write(bytes); out.flush(); ok = true; }
            } catch (Exception ignored) {}
            final boolean success = ok;
            activity.runOnUiThread(() -> toast(success ? "Dokumen berhasil disimpan." : "Dokumen gagal disimpan. Coba lagi."));
        }, "min4-office-export").start();
        return true;
    }

    @JavascriptInterface public void print(String title, boolean landscape) {
        activity.runOnUiThread(() -> {
            if (!onBundledPortal()) return;
            try {
                PrintManager manager = (PrintManager) activity.getSystemService(Context.PRINT_SERVICE);
                if (manager == null) { toast("Layanan cetak tidak tersedia."); return; }
                PrintAttributes.MediaSize f4 = new PrintAttributes.MediaSize("MIN4_F4", "F4 (215 x 330 mm)", 8465, 12992);
                String label = title == null || title.trim().isEmpty() ? "Dokumen Guru MIN4" : title.substring(0, Math.min(title.length(), 100));
                manager.print(label, webView.createPrintDocumentAdapter(label), new PrintAttributes.Builder()
                    .setMediaSize(landscape ? f4.asLandscape() : f4.asPortrait())
                    .setColorMode(PrintAttributes.COLOR_MODE_COLOR).build());
            } catch (Exception ex) { toast("Tidak dapat membuka layanan cetak."); }
        });
    }

    void destroy() {
        pending = null;
        webView.removeJavascriptInterface("PortalDocumentExport");
    }
}
