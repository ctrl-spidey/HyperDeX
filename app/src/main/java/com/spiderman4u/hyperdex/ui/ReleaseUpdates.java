package com.spiderman4u.hyperdex.ui;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

final class ReleaseUpdates {
    private static final String REPOSITORY = "ctrl-spidey/HyperDeX";
    private static final Pattern VERSION = Pattern.compile("v?[0-9]{1,8}\\.[0-9]{1,8}\\.[0-9]{1,8}");
    private final MainActivity activity;
    private final String installed;
    private final SharedPreferences preferences;
    private boolean checking;

    ReleaseUpdates(MainActivity activity, String installed) {
        this.activity = activity;
        this.installed = installed;
        preferences = activity.getSharedPreferences("release_updates", 0);
    }

    void check(boolean manual) {
        if (checking) return;
        checking = true;
        new Thread(() -> {
            JSONObject release = null;
            try {
                release = fetchRelease();
            } catch (Exception ignored) {
                // Update failures must not interrupt settings.
            }
            JSONObject result = release;
            activity.runOnUiThread(() -> {
                checking = false;
                if (!activity.isFinishing() && !activity.isDestroyed()) showResult(result, manual);
            });
        }, "HyperDeX release check").start();
    }

    private JSONObject fetchRelease() throws Exception {
        HttpURLConnection connection = (HttpURLConnection) new URL(
                "https://api.github.com/repos/" + REPOSITORY + "/releases/latest").openConnection();
        try {
            connection.setConnectTimeout(6000);
            connection.setReadTimeout(6000);
            connection.setRequestProperty("Accept", "application/vnd.github+json");
            try (InputStream stream = connection.getInputStream();
                 ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[4096];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (bytes.size() + count > 1_048_576) throw new java.io.IOException("Release response too large");
                    bytes.write(buffer, 0, count);
                }
                return new JSONObject(new String(bytes.toByteArray(), StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
    }

    private void showResult(JSONObject release, boolean manual) {
        if (release == null) {
            if (manual) notifyUser("Couldn't check for updates. Try again later.");
            return;
        }
        String tag = release.optString("tag_name");
        if (release.optBoolean("draft") || release.optBoolean("prerelease") || !isNewer(tag, installed)) {
            if (manual) notifyUser("No newer stable release.");
            return;
        }
        if (!manual && tag.equals(preferences.getString("shown_release", ""))) return;

        String notes = release.isNull("body") ? "" : release.optString("body").trim();
        if (notes.isEmpty()) notes = "Release notes are available on GitHub.";
        new MaterialAlertDialogBuilder(activity)
                .setTitle("HyperDeX " + tag + " is available")
                .setMessage(notes)
                .setNegativeButton("Later", null)
                .setPositiveButton("Open release", (dialog, which) -> {
                    try {
                        activity.startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/" + REPOSITORY + "/releases/tag/" + tag)));
                    } catch (ActivityNotFoundException ignored) {
                        notifyUser("No browser is available to open GitHub.");
                    }
                })
                .show();
        preferences.edit().putString("shown_release", tag).apply();
    }

    static boolean isNewer(String available, String installed) {
        if (!VERSION.matcher(available).matches() || !VERSION.matcher(installed).matches()) return false;
        String[] next = available.replaceFirst("^v", "").split("\\.");
        String[] current = installed.replaceFirst("^v", "").split("\\.");
        for (int i = 0; i < next.length; i++) {
            int order = Integer.compare(Integer.parseInt(next[i]), Integer.parseInt(current[i]));
            if (order != 0) return order > 0;
        }
        return false;
    }

    private void notifyUser(String text) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show();
    }
}
