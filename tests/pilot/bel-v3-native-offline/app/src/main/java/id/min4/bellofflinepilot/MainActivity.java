package id.min4.bellofflinepilot;
import android.app.Activity;
import android.os.Bundle;
import android.view.*;
import android.widget.*;

public final class MainActivity extends Activity {
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        LinearLayout layout=new LinearLayout(this);layout.setOrientation(LinearLayout.VERTICAL);int pad=(int)(24*getResources().getDisplayMetrics().density);layout.setPadding(pad,pad,pad,pad);
        TextView title=new TextView(this);title.setTextSize(24);title.setTextColor(0xff075b46);title.setText("Uji bel offline MIN4");layout.addView(title);
        TextView desc=new TextView(this);desc.setTextSize(16);desc.setText("PILOT V3 • Tanpa audio, internet, Firebase, akun atau portal aktif. Hanya untuk pengujian otomatis Android.");layout.addView(desc);
        Button stop=new Button(this);stop.setText("Batalkan seluruh uji");layout.addView(stop);stop.setOnClickListener(v->{NativeScheduler.cancel(this);try(SqliteStore db=new SqliteStore(this)){new LocalGate(db).logout();}desc.setText("Uji dibatalkan. Tidak ada alarm yang dijadwalkan.");});
        setContentView(layout);
    }
}
