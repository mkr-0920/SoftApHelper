package com.xhy.xp.softaphelper;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Arrays;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        ArrayList<String> pkgNameList = new ArrayList<>(
                Arrays.asList(
                        "com.android.networkstack.tethering.inprocess",
                        "com.android.networkstack.tethering",
                        "com.google.android.networkstack.tethering.inprocess",
                        "com.google.android.networkstack.tethering"
                ));

        StringBuilder sb = new StringBuilder("Installed App (if not found, select android):\n");
        for (String pkgName : pkgNameList) {
            if (isInstalled(pkgName)) {
                sb.append(pkgName).append('\n');
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU){
            sb.append("5 GHz channel preference and bandwidth limit supported.\n");
        }else{
            sb.append("5 GHz settings require Android 13+.\n");
        }
        sb.append("Enable System Framework in LSPosed and reboot.\n")
                .append("This screen does not verify activation. Check LSPosed logs and the hotspot IP/channel.\n")
                .append("Android 16 adaptation requires device verification; later versions depend on system internals.");

        TextView textView = findViewById(R.id.sample_text);
        textView.setText(sb.toString());
    }

    public boolean isInstalled(String pkgName) {
        PackageManager packageManager = this.getApplicationContext().getPackageManager();
        try {
            packageManager.getApplicationInfo(pkgName, PackageManager.GET_UNINSTALLED_PACKAGES);
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
        return true;
    }

}
