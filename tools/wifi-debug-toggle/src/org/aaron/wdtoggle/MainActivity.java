package org.aaron.wdtoggle;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Toast;

public class MainActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Intent in = getIntent();
        if (in != null && "org.aaron.wdtoggle.PIN".equals(in.getAction())) {
            pin();
        } else {
            enable();
        }
        finish();
    }

    private void enable() {
        try {
            Settings.Global.putInt(getContentResolver(), "development_settings_enabled", 1);
            Settings.Global.putInt(getContentResolver(), "adb_enabled", 1);
            Settings.Global.putInt(getContentResolver(), "adb_wifi_enabled", 1);
            Toast.makeText(this, "Wireless debugging ON", Toast.LENGTH_SHORT).show();
        } catch (SecurityException e) {
            Toast.makeText(this, "Missing permission: grant WRITE_SECURE_SETTINGS via adb", Toast.LENGTH_LONG).show();
        }
    }

    private void pin() {
        ShortcutManager sm = getSystemService(ShortcutManager.class);
        if (sm == null || !sm.isRequestPinShortcutSupported()) return;
        Intent launch = new Intent(Intent.ACTION_MAIN).setClass(this, MainActivity.class);
        ShortcutInfo si = new ShortcutInfo.Builder(this, "wd_on")
            .setShortLabel("Wi-Fi Debug")
            .setIcon(Icon.createWithResource(this, R.mipmap.ic_launcher))
            .setIntent(launch).build();
        sm.requestPinShortcut(si, null);
    }
}
