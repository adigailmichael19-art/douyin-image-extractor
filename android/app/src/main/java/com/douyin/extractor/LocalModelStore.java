package com.douyin.extractor;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.Locale;

/** 1.10：本地模型文件落盘、完整性检查与 SHA-256 校验。 */
final class LocalModelStore {
    private LocalModelStore() {
    }

    static File rootDir(Context context) {
        return new File(context.getFilesDir(), "models");
    }

    static File modelDir(File root, LocalModelCatalog.ModelSpec spec) {
        return new File(root, spec.id);
    }

    static File modelFile(File root, LocalModelCatalog.ModelSpec spec) {
        return new File(modelDir(root, spec), spec.fileName);
    }

    static File partFile(File root, LocalModelCatalog.ModelSpec spec) {
        return new File(modelDir(root, spec), spec.fileName + ".part");
    }

    static File importedFile(File root) {
        return new File(new File(root, LocalModelCatalog.IMPORTED_ID), "model.gguf");
    }

    static File importedPartFile(File root) {
        return new File(new File(root, LocalModelCatalog.IMPORTED_ID), "model.gguf.part");
    }

    static boolean isReady(File root, LocalModelCatalog.ModelSpec spec) {
        File f = modelFile(root, spec);
        return f.isFile() && f.length() == spec.sizeBytes && hasGgufMagic(f);
    }

    static boolean hasImported(File root) {
        File f = importedFile(root);
        return f.isFile() && f.length() > 10L * 1024 * 1024 && hasGgufMagic(f);
    }

    static File activeFile(Context context, String activeId) {
        File root = rootDir(context);
        if (LocalModelCatalog.IMPORTED_ID.equals(activeId)) {
            File imported = importedFile(root);
            return hasImported(root) ? imported : null;
        }
        LocalModelCatalog.ModelSpec spec = LocalModelCatalog.byId(activeId);
        if (spec == null) return null;
        return isReady(root, spec) ? modelFile(root, spec) : null;
    }

    static boolean hasGgufMagic(File file) {
        if (file == null || !file.isFile() || file.length() < 4) return false;
        try (InputStream in = new FileInputStream(file)) {
            byte[] magic = new byte[4];
            int read = in.read(magic);
            return read == 4 && magic[0] == 'G' && magic[1] == 'G' && magic[2] == 'U' && magic[3] == 'F';
        } catch (IOException e) {
            return false;
        }
    }

    static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteRecursively(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    static String sha256(File file) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (Exception e) {
            throw new IOException("设备不支持 SHA-256");
        }
        byte[] buffer = new byte[64 * 1024];
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) > 0) digest.update(buffer, 0, n);
        }
        byte[] out = digest.digest();
        StringBuilder sb = new StringBuilder(out.length * 2);
        for (byte b : out) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return sb.toString();
    }

    static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.ROOT, "%.0f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.ROOT, "%.1f MB", mb);
        return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
    }
}
