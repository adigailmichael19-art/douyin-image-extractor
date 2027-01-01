package com.douyin.extractor;

import android.app.Activity;
import android.app.Dialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 5.2 in-app share sheet, modeled after the custom share drawers used by
 * open-source Android apps such as ekke's QShareUtils and 2gis's sendToByInclude
 * (queryIntentActivities + explicitly targeted intents). Shows a bottom sheet
 * with previews, a grid of apps that accept the shared images / videos, and a
 * "system share" fallback that opens the Android chooser. All URIs are
 * content:// URIs with temporary read grants.
 */
final class ShareSheet {

    private static final int MAX_PREVIEWS = 6;
    private static final int MAX_TARGETS = 12;
    private static final int COLUMNS = 4;

    private static final class Target {
        final CharSequence label;
        final String packageName;
        final String className;
        final Drawable icon;

        Target(CharSequence label, String packageName, String className, Drawable icon) {
            this.label = label;
            this.packageName = packageName;
            this.className = className;
            this.icon = icon;
        }
    }

    private final Activity activity;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Target> targets = new ArrayList<>();
    private ExecutorService thumbnails = Executors.newSingleThreadExecutor();
    private Dialog dialog;
    private SharePlan plan;
    private List<Uri> uris = new ArrayList<>();
    private Intent baseIntent;

    ShareSheet(Activity activity) {
        this.activity = activity;
    }

    Dialog showFiles(List<File> files) {
        return showPlan(SharePlan.fromFiles(files));
    }

    Dialog showItems(List<SharePlan.Item> items) {
        return showPlan(SharePlan.of(items));
    }

    private Dialog showPlan(SharePlan newPlan) {
        dismiss();
        plan = newPlan;
        uris = new ArrayList<>();
        baseIntent = null;
        targets.clear();
        if (plan == null || plan.isEmpty()) {
            Toast.makeText(activity, R.string.share_nothing, Toast.LENGTH_SHORT).show();
            return null;
        }
        try {
            uris = ShareIntentFactory.resolveUris(activity, plan);
            baseIntent = ShareIntentFactory.build(activity, plan, uris);
        } catch (RuntimeException e) {
            plan = null;
            Toast.makeText(activity, R.string.share_failed, Toast.LENGTH_SHORT).show();
            return null;
        }
        if (thumbnails == null || thumbnails.isShutdown()) {
            thumbnails = Executors.newSingleThreadExecutor();
        }

        Dialog sheet = new Dialog(activity, R.style.ShareSheetTheme);
        sheet.requestWindowFeature(Window.FEATURE_NO_TITLE);
        sheet.setContentView(R.layout.dialog_share_sheet);
        sheet.setCanceledOnTouchOutside(true);
        sheet.setOnDismissListener(d -> {
            if (dialog == d) {
                dialog = null;
                ui.removeCallbacksAndMessages(null);
                if (thumbnails != null) {
                    thumbnails.shutdownNow();
                }
                targets.clear();
            }
        });
        dialog = sheet;
        bindViews(sheet);
        sheet.show();
        Window window = sheet.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams params = window.getAttributes();
            params.dimAmount = 0.45f;
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setAttributes(params);
        }
        return sheet;
    }

    private void bindViews(Dialog sheet) {
        TextView title = sheet.findViewById(R.id.share_sheet_title);
        title.setText(R.string.share_sheet_title);
        TextView summary = sheet.findViewById(R.id.share_sheet_summary);
        summary.setText(buildSummary());

        Button cancel = sheet.findViewById(R.id.share_cancel);
        cancel.setText(R.string.share_cancel);
        cancel.setOnClickListener(v -> dismiss());
        Button system = sheet.findViewById(R.id.share_system_button);
        system.setText(R.string.share_sheet_system);
        system.setOnClickListener(v -> launchSystemShare());

        buildPreviews(sheet);
        buildTargets(sheet);
    }

    private String buildSummary() {
        String size = LocalFileOps.formatSize(plan.totalBytes());
        if (plan.allImages()) {
            return activity.getString(R.string.share_sheet_summary_images, plan.count(), size);
        }
        if (plan.allVideos()) {
            return activity.getString(R.string.share_sheet_summary_videos, plan.count(), size);
        }
        if (!plan.hasPdf() && plan.imageCount() > 0 && plan.videoCount() > 0) {
            return activity.getString(R.string.share_sheet_summary_mixed,
                    plan.imageCount(), plan.videoCount(), size);
        }
        return activity.getString(R.string.share_sheet_summary_files, plan.count(), size);
    }

    private void buildPreviews(Dialog sheet) {
        LinearLayout container = sheet.findViewById(R.id.share_preview_container);
        HorizontalScrollView scroll = sheet.findViewById(R.id.share_preview_scroll);
        List<SharePlan.Item> items = plan.items();
        if (items.isEmpty()) {
            scroll.setVisibility(View.GONE);
            return;
        }
        scroll.setVisibility(View.VISIBLE);
        int shown = Math.min(items.size(), MAX_PREVIEWS);
        for (int i = 0; i < shown; i++) {
            final SharePlan.Item item = items.get(i);
            FrameLayout frame = new FrameLayout(activity);
            int size = dp(58);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.rightMargin = dp(8);
            frame.setLayoutParams(lp);
            frame.setBackgroundResource(R.drawable.share_preview_bg);
            frame.setClipToOutline(true);
            if (item.kind == SharePlan.Kind.IMAGE) {
                ImageView image = new ImageView(activity);
                image.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                frame.addView(image);
                loadPreview(image, item);
            } else {
                TextView badge = new TextView(activity);
                badge.setLayoutParams(new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                badge.setGravity(Gravity.CENTER);
                badge.setText(item.kind == SharePlan.Kind.VIDEO ? "MP4"
                        : (item.kind == SharePlan.Kind.PDF ? "PDF" : "FILE"));
                badge.setTextColor(activity.getColor(R.color.accent));
                badge.setTextSize(11f);
                badge.setTypeface(Typeface.DEFAULT_BOLD);
                frame.addView(badge);
            }
            container.addView(frame);
        }
        if (items.size() > shown) {
            FrameLayout more = new FrameLayout(activity);
            int size = dp(58);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            more.setLayoutParams(lp);
            more.setBackgroundResource(R.drawable.share_preview_bg);
            TextView count = new TextView(activity);
            count.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT));
            count.setGravity(Gravity.CENTER);
            count.setText(activity.getString(R.string.share_more_count, items.size() - shown));
            count.setTextColor(activity.getColor(R.color.muted));
            count.setTextSize(13f);
            more.addView(count);
            container.addView(more);
        }
    }

    private void loadPreview(final ImageView target, final SharePlan.Item item) {
        thumbnails.execute(() -> {
            Bitmap bitmap = decodePreview(item);
            if (bitmap == null) {
                return;
            }
            ui.post(() -> {
                if (dialog != null && dialog.isShowing() && target.isAttachedToWindow()) {
                    target.setImageBitmap(bitmap);
                }
            });
        });
    }

    private Bitmap decodePreview(SharePlan.Item item) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            if (item.file != null) {
                BitmapFactory.decodeFile(item.file.getAbsolutePath(), bounds);
            } else {
                Uri uri = Uri.parse(item.uriString);
                try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                    if (in == null) {
                        return null;
                    }
                    BitmapFactory.decodeStream(in, null, bounds);
                }
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            while (bounds.outWidth / sample > 240 || bounds.outHeight / sample > 240) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            if (item.file != null) {
                return BitmapFactory.decodeFile(item.file.getAbsolutePath(), opts);
            }
            Uri uri = Uri.parse(item.uriString);
            try (InputStream in = activity.getContentResolver().openInputStream(uri)) {
                return in == null ? null : BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (RuntimeException | java.io.IOException e) {
            return null;
        }
    }

    private void buildTargets(Dialog sheet) {
        LinearLayout container = sheet.findViewById(R.id.share_targets_container);
        TextView empty = sheet.findViewById(R.id.share_empty);
        PackageManager pm = activity.getPackageManager();
        List<ResolveInfo> resolved;
        try {
            resolved = pm.queryIntentActivities(baseIntent, PackageManager.MATCH_DEFAULT_ONLY);
        } catch (RuntimeException e) {
            resolved = Collections.emptyList();
        }
        Set<String> seenPackages = new LinkedHashSet<>();
        if (resolved != null) {
            for (ResolveInfo info : resolved) {
                if (info.activityInfo == null) {
                    continue;
                }
                String pkg = info.activityInfo.packageName;
                String cls = info.activityInfo.name;
                if (pkg == null || cls == null) {
                    continue;
                }
                if (activity.getPackageName().equals(pkg)) {
                    continue;
                }
                if (!seenPackages.add(pkg)) {
                    continue;
                }
                CharSequence label;
                Drawable icon;
                try {
                    label = info.loadLabel(pm);
                    icon = info.loadIcon(pm);
                } catch (RuntimeException e) {
                    label = pkg;
                    icon = null;
                }
                targets.add(new Target(label == null || label.length() == 0 ? pkg : label,
                        pkg, cls, icon));
                if (targets.size() >= MAX_TARGETS) {
                    break;
                }
            }
        }
        if (targets.isEmpty()) {
            empty.setText(R.string.share_sheet_empty);
            empty.setVisibility(View.VISIBLE);
            container.setVisibility(View.GONE);
            return;
        }
        empty.setVisibility(View.GONE);
        container.setVisibility(View.VISIBLE);
        LayoutInflater inflater = LayoutInflater.from(activity);
        int index = 0;
        while (index < targets.size()) {
            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT));
            for (int column = 0; column < COLUMNS; column++) {
                if (index < targets.size()) {
                    final Target target = targets.get(index++);
                    View tile = inflater.inflate(R.layout.item_share_target, row, false);
                    tile.setLayoutParams(new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                    ImageView icon = tile.findViewById(R.id.share_target_icon);
                    if (target.icon != null) {
                        icon.setImageDrawable(target.icon);
                    }
                    TextView label = tile.findViewById(R.id.share_target_label);
                    label.setText(target.label);
                    tile.setOnClickListener(v -> launchTarget(target));
                    row.addView(tile);
                } else {
                    View spacer = new View(activity);
                    spacer.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
                    row.addView(spacer);
                }
            }
            container.addView(row);
        }
    }

    private void launchTarget(Target target) {
        if (baseIntent == null) {
            return;
        }
        Intent intent = new Intent(baseIntent);
        intent.setComponent(new ComponentName(target.packageName, target.className));
        try {
            for (Uri uri : uris) {
                activity.grantUriPermission(target.packageName, uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION);
            }
        } catch (RuntimeException ignored) {
            // best-effort explicit grant; FLAG_GRANT_READ_URI_PERMISSION still applies
        }
        dismiss();
        try {
            activity.startActivity(intent);
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.share_target_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void launchSystemShare() {
        if (baseIntent == null) {
            return;
        }
        Intent chooser = ShareIntentFactory.chooser(activity, baseIntent);
        dismiss();
        try {
            activity.startActivity(chooser);
        } catch (RuntimeException e) {
            Toast.makeText(activity, R.string.share_target_failed, Toast.LENGTH_SHORT).show();
        }
    }

    void dismiss() {
        ui.removeCallbacksAndMessages(null);
        Dialog current = dialog;
        dialog = null;
        if (current != null) {
            try {
                if (current.isShowing()) {
                    current.dismiss();
                }
            } catch (RuntimeException ignored) {
                // already detached
            }
        }
        if (thumbnails != null) {
            thumbnails.shutdownNow();
        }
        targets.clear();
    }

    boolean isShowing() {
        return dialog != null && dialog.isShowing();
    }

    Dialog dialogForTest() {
        return dialog;
    }

    SharePlan planForTest() {
        return plan;
    }

    List<Uri> urisForTest() {
        return uris;
    }

    Intent shareIntentForTest() {
        return baseIntent;
    }

    int targetCountForTest() {
        return targets.size();
    }

    private int dp(float value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
