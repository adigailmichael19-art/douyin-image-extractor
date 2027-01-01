package com.douyin.extractor;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds Android share intents for a {@link SharePlan}. Single items use
 * ACTION_SEND + EXTRA_STREAM; multiple items use ACTION_SEND_MULTIPLE with a
 * URI list. Every URI is a content:// URI (FileProvider or MediaStore) and is
 * attached through ClipData + FLAG_GRANT_READ_URI_PERMISSION so receiving apps
 * can read all items without file:// exposure.
 */
final class ShareIntentFactory {

    private ShareIntentFactory() {
    }

    static ArrayList<Uri> resolveUris(Context context, SharePlan plan) {
        ArrayList<Uri> out = new ArrayList<>();
        for (SharePlan.Item item : plan.items()) {
            if (item.file != null) {
                out.add(ShareFileProvider.getUriForFile(context, item.file));
            } else {
                out.add(Uri.parse(item.uriString));
            }
        }
        return out;
    }

    static Intent build(Context context, SharePlan plan) {
        return build(context, plan, resolveUris(context, plan));
    }

    static Intent build(Context context, SharePlan plan, List<Uri> uris) {
        if (plan == null || plan.isEmpty() || uris == null || uris.isEmpty()) {
            throw new IllegalArgumentException("nothing to share");
        }
        Intent intent;
        if (uris.size() == 1) {
            intent = new Intent(Intent.ACTION_SEND);
            intent.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, new ArrayList<>(uris));
        }
        intent.setType(plan.mimeType());
        if (plan.count() > 1 || plan.mimeTypes().length > 1) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, plan.mimeTypes());
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        ClipData clip = ClipData.newUri(context.getContentResolver(), "shared files", uris.get(0));
        for (int i = 1; i < uris.size(); i++) {
            clip.addItem(new ClipData.Item(uris.get(i)));
        }
        intent.setClipData(clip);
        return intent;
    }

    static Intent chooser(Context context, Intent target) {
        Intent chooser = Intent.createChooser(target,
                context.getString(R.string.share_chooser_title));
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return chooser;
    }
}
