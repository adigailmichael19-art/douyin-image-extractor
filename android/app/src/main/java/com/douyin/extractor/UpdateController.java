package com.douyin.extractor;

import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Wires the 「检查更新」 row in Settings: asks GitHub for the latest release on
 * a background thread, compares it with this build and reports the outcome.
 */
final class UpdateController {

    /** Test seam: overrides the GitHub API URL (for example a local mock server). */
    static volatile String apiUrlOverride;

    private final MainActivity activity;
    private final Button checkButton;
    private final TextView statusView;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private volatile boolean checking;
    private volatile UpdateChecker.Result lastResult;
    private volatile String lastMessage;
    private volatile AlertDialog dialog;

    UpdateController(MainActivity activity, View root) {
        this.activity = activity;
        checkButton = root.findViewById(R.id.check_update_button);
        statusView = root.findViewById(R.id.update_status);
        checkButton.setOnClickListener(v -> checkNow());
        checkButton.setText(R.string.check_update);
        statusView.setText("");
    }

    String apiUrl() {
        String override = apiUrlOverride;
        return override == null || override.trim().isEmpty()
                ? UpdateChecker.LATEST_RELEASE_API : override;
    }

    /** One tap: run the check off the UI thread. */
    void checkNow() {
        if (checking) {
            return;
        }
        checking = true;
        lastResult = null;
        checkButton.setEnabled(false);
        checkButton.setText(R.string.update_checking);
        statusView.setText(R.string.update_checking);
        final String current = BuildConfig.VERSION_NAME;
        new Thread(() -> {
            final UpdateChecker.Result result = UpdateChecker.check(apiUrl(), current);
            lastResult = result;
            ui.post(() -> applyResult(result, current));
        }, "update-check").start();
    }

    /** Main thread only: reflects a finished check in the UI. */
    void applyResult(UpdateChecker.Result result, String currentVersion) {
        try {
            checkButton.setEnabled(true);
            checkButton.setText(R.string.check_update);
            if (result == null || !result.ok) {
                String message = activity.getString(R.string.update_failed);
                lastMessage = message;
                statusView.setText(message);
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
                return;
            }
            if (result.hasUpdate) {
                String message = activity.getString(R.string.update_found,
                        result.latestVersion, currentVersion);
                lastMessage = message;
                statusView.setText(message);
                showUpdateDialog(result, currentVersion);
            } else {
                String message = activity.getString(R.string.update_latest, currentVersion);
                lastMessage = message;
                statusView.setText(message);
                Toast.makeText(activity, message, Toast.LENGTH_SHORT).show();
            }
        } finally {
            // Flip the flag last so waiters never observe a half-updated screen.
            checking = false;
        }
    }

    private void showUpdateDialog(final UpdateChecker.Result result, String currentVersion) {
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(R.string.update_dialog_title)
                .setMessage(activity.getString(R.string.update_dialog_message,
                        result.latestVersion, currentVersion))
                .setNegativeButton(android.R.string.cancel, null);
        if (!result.releaseUrl.isEmpty()) {
            builder.setPositiveButton(R.string.update_open_page,
                    (d, which) -> openReleasePage(result.releaseUrl));
        }
        dialog = builder.show();
    }

    private void openReleasePage(String url) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.update_open_failed, Toast.LENGTH_SHORT).show();
        }
    }

    // ------------------------------------------------------------------
    // Accessors for tests
    // ------------------------------------------------------------------

    Button button() {
        return checkButton;
    }

    TextView statusView() {
        return statusView;
    }

    boolean isChecking() {
        return checking;
    }

    UpdateChecker.Result lastResult() {
        return lastResult;
    }

    String lastMessage() {
        return lastMessage;
    }

    AlertDialog dialog() {
        return dialog;
    }
}
