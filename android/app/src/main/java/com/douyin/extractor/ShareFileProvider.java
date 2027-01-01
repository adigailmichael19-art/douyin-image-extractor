package com.douyin.extractor;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 5.2 read-only share provider (framework-only replacement for
 * androidx FileProvider). Serves files under the app's external files
 * directory, internal files directory and the two album export folders
 * (Pictures/DouyinExtractor, Movies/DouyinExtractor) through unguessable
 * content:// URIs; the provider is not exported and only grants temporary
 * read access via Intent flags / ClipData.
 */
public final class ShareFileProvider extends ContentProvider {

    static final String AUTHORITY_SUFFIX = ".sharefileprovider";

    private static final String ROOT_EXTERNAL = "external";
    private static final String ROOT_INTERNAL = "internal";
    private static final String ROOT_PICTURES = "pictures";
    private static final String ROOT_MOVIES = "movies";

    private static final String[] DEFAULT_PROJECTION = {
            OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE,
    };

    private static final class Root {
        final String name;
        final File dir;
        final String canonicalPath;

        Root(String name, File dir) {
            this.name = name;
            this.dir = dir;
            String path;
            try {
                path = dir.getCanonicalPath();
            } catch (IOException e) {
                path = dir.getAbsolutePath();
            }
            this.canonicalPath = path;
        }
    }

    static String authority(Context context) {
        return context.getPackageName() + AUTHORITY_SUFFIX;
    }

    private static List<Root> roots(Context context) {
        List<Root> out = new ArrayList<>();
        File external = context.getExternalFilesDir(null);
        if (external != null) {
            out.add(new Root(ROOT_EXTERNAL, external));
        }
        out.add(new Root(ROOT_INTERNAL, context.getFilesDir()));
        File pictures = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), "DouyinExtractor");
        out.add(new Root(ROOT_PICTURES, pictures));
        File movies = new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MOVIES), "DouyinExtractor");
        out.add(new Root(ROOT_MOVIES, movies));
        return out;
    }

    private static Root rootByName(Context context, String name) {
        for (Root root : roots(context)) {
            if (root.name.equals(name)) {
                return root;
            }
        }
        return null;
    }

    /**
     * Maps a local file to a content:// URI served by this provider.
     *
     * @throws IllegalArgumentException when the file is missing or outside
     *                                  the allowed share roots
     */
    static Uri getUriForFile(Context context, File file) {
        if (file == null) {
            throw new IllegalArgumentException("file is null");
        }
        File canonical;
        try {
            canonical = file.getCanonicalFile();
        } catch (IOException e) {
            canonical = file.getAbsoluteFile();
        }
        if (!canonical.isFile()) {
            throw new IllegalArgumentException("not a file: " + file);
        }
        Root best = null;
        for (Root root : roots(context)) {
            if (canonical.getPath().startsWith(root.canonicalPath + File.separator)) {
                if (best == null || root.canonicalPath.length() > best.canonicalPath.length()) {
                    best = root;
                }
            }
        }
        if (best == null) {
            throw new IllegalArgumentException("file is outside share roots: " + file);
        }
        String relative = canonical.getPath().substring(best.canonicalPath.length() + 1);
        StringBuilder out = new StringBuilder("content://")
                .append(Uri.encode(authority(context))).append('/').append(best.name);
        for (String segment : relative.split(File.separator)) {
            if (!segment.isEmpty()) {
                out.append('/').append(Uri.encode(segment));
            }
        }
        return Uri.parse(out.toString());
    }

    private static File resolveFile(Context context, Uri uri) throws FileNotFoundException {
        String authority = Uri.encode(authority(context));
        if (uri == null || !"content".equals(uri.getScheme())
                || !authority.equals(uri.getEncodedAuthority())) {
            throw new FileNotFoundException("unknown uri: " + uri);
        }
        List<String> segments = uri.getPathSegments();
        if (segments == null || segments.size() < 2) {
            throw new FileNotFoundException("missing path: " + uri);
        }
        Root root = rootByName(context, segments.get(0));
        if (root == null) {
            throw new FileNotFoundException("unknown root: " + segments.get(0));
        }
        File target = new File(root.dir, "");
        for (int i = 1; i < segments.size(); i++) {
            target = new File(target, segments.get(i));
        }
        File canonicalTarget;
        File canonicalRoot;
        try {
            canonicalTarget = target.getCanonicalFile();
            canonicalRoot = new File(root.canonicalPath);
        } catch (IOException e) {
            throw new FileNotFoundException("path error: " + uri);
        }
        String prefix = canonicalRoot.getPath() + File.separator;
        if (!canonicalTarget.getPath().startsWith(prefix)) {
            throw new FileNotFoundException("path escapes root: " + uri);
        }
        if (!canonicalTarget.isFile()) {
            throw new FileNotFoundException("missing file: " + uri);
        }
        return canonicalTarget;
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        Context context = getContext();
        if (context == null) {
            return null;
        }
        try {
            File file = resolveFile(context, uri);
            String mime = SharePlan.mimeForName(file.getName());
            if (mime != null) {
                return mime;
            }
            String ext = MimeTypeMap.getFileExtensionFromUrl(
                    Uri.encode(file.getName())).toLowerCase(Locale.ROOT);
            String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            return guessed == null ? "application/octet-stream" : guessed;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection,
                        String[] selectionArgs, String sortOrder) {
        Context context = getContext();
        if (context == null) {
            return null;
        }
        File file;
        try {
            file = resolveFile(context, uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        String[] columns = projection == null ? DEFAULT_PROJECTION : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] row = new Object[columns.length];
        for (int i = 0; i < columns.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(columns[i])) {
                row[i] = file.getName();
            } else if (OpenableColumns.SIZE.equals(columns[i])) {
                row[i] = file.length();
            } else {
                row[i] = null;
            }
        }
        cursor.addRow(row);
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        Context context = getContext();
        if (context == null) {
            throw new FileNotFoundException("provider detached");
        }
        if (mode == null || !mode.equals("r")) {
            throw new SecurityException("read-only provider");
        }
        File file = resolveFile(context, uri);
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("read-only provider");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
