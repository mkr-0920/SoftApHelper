package com.xhy.xp.softaphelper;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        StringBuilder sb = new StringBuilder(getString(R.string.scope_instructions)).append("\n\n");
        sb.append(getString(R.string.tethering_packages)).append('\n');
        boolean found = false;
        for (String pkgName : getResources().getStringArray(R.array.xposed_scope)) {
            if ("android".equals(pkgName) || !isInstalled(pkgName)) continue;
            sb.append(pkgName).append('\n');
            found = true;
        }
        if (!found) sb.append(getString(R.string.no_tethering_packages)).append('\n');
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sb.append('\n').append(getString(R.string.acs_availability)).append('\n');
        }
        sb.append('\n').append(getString(R.string.check_hooks));

        TextView textView = findViewById(R.id.sample_text);
        textView.setText(sb.toString());
    }

    public boolean isInstalled(String pkgName) {
        PackageManager packageManager = this.getApplicationContext().getPackageManager();
        try {
            packageManager.getApplicationInfo(pkgName, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        return true;
    }

}
