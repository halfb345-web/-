package dz.bil.istighfar;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private LinearLayout box;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(box);
        setContentView(scroll);

        button("فعّل الشريط (إمكانية الوصول)",
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        slider("البداية من اليسار %", "x2", 35, 60);
        slider("النزول لتحت", "y", 4, 20);
        slider("سرعة المشي", "speed2", 25, 120);

        label("النص");
        EditText text = new EditText(this);
        text.setText(Prefs.of(this).getString("text2", Prefs.TEXT));
        box.addView(text);
        button("احفظ النص",
                () -> Prefs.of(this).edit().putString("text2", text.getText().toString()).apply());

        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        }
    }

    private void label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        box.addView(t);
    }

    private void button(String s, Runnable action) {
        Button b = new Button(this);
        b.setText(s);
        b.setOnClickListener(v -> action.run());
        box.addView(b);
    }

    private void slider(String title, String key, int def, int max) {
        label(title);
        SeekBar bar = new SeekBar(this);
        bar.setMin(key.equals("y") ? 0 : 5);
        bar.setMax(max);
        bar.setProgress(Prefs.of(this).getInt(key, def));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean fromUser) {
                if (fromUser) Prefs.of(MainActivity.this).edit().putInt(key, v).apply();
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        box.addView(bar);
    }
}
