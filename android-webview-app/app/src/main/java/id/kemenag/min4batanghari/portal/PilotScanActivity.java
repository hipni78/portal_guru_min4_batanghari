package id.kemenag.min4batanghari.portal;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.graphics.Color;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Isolated pilot entry. Never accepts portal credentials, grants or untrusted URLs. */
public final class PilotScanActivity extends Activity {
    private static final String STAGING =
        "https://smart-auto-update-min4-pilot-15001.hipni78.chatgpt.site/pilot";
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad,pad,pad,pad);
        box.setBackgroundColor(Color.rgb(239,246,241));
        TextView title = new TextView(this);
        title.setText("SMART SCAN MIN4 PILOT");
        title.setTextSize(26);
        title.setTextColor(Color.rgb(6,78,59));
        box.addView(title);
        TextView desc = new TextView(this);
        desc.setText("15.0.2-DEV — uji terpisah. Gunakan kertas contoh tanpa data pribadi. Browser membuka server privat milik penguji; sesi ini sintetis, bukan login Portal Guru.");
        desc.setTextSize(17);
        box.addView(desc);
        Button open = new Button(this);
        open.setText("Buka SMART SCAN uji");
        box.addView(open);
        TextView status = new TextView(this);
        status.setText("Tidak ada token Portal Guru yang dikirim.");
        box.addView(status);
        open.setOnClickListener(v -> {
            try {
                Intent browser = new Intent(Intent.ACTION_VIEW, Uri.parse(STAGING))
                  .addCategory(Intent.CATEGORY_BROWSABLE);
                startActivity(browser);
                status.setText("Browser dibuka. Akses tetap bergantung pada izin privat staging.");
                android.util.Log.i("Min4ScanPilot","STAGING_BROWSER_INTENT_SENT");
            } catch (android.content.ActivityNotFoundException ex) {
                status.setText("Browser tidak tersedia. Tidak ada akses yang diberikan.");
            }
        });
        setContentView(box);
    }
}
