package com.gdport;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

public class MainActivity extends Activity {
    static { System.loadLibrary("gdloader"); }
    private static native String analyze(String path);
    private TextView out;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setPadding(32, 32, 32, 32);
        Button pick = new Button(this);
        pick.setText("Elegir binario \"Geometry Dash\" (macOS)");
        out = new TextView(this);
        out.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(out);
        root.addView(pick);
        root.addView(scroll);
        setContentView(root);
        pick.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, 1);
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req != 1 || res != RESULT_OK || data == null) return;
        out.setText("Analizando...");
        new Thread(() -> {
            String report;
            File dst = new File(getFilesDir(), "gd.bin");
            try (InputStream in = getContentResolver().openInputStream(data.getData())) {
                Files.copy(in, dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
                report = analyze(dst.getAbsolutePath());
            } catch (Exception e) {
                report = "Error: " + e;
            }
            String r = report;
            runOnUiThread(() -> out.setText(r));
        }).start();
    }
}
