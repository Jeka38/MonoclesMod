package eu.siacs.conversations.utils;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;

import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.IOException;

import eu.siacs.conversations.Config;
import eu.siacs.conversations.R;

/**
 * Explains why a file referenced by a message can not be opened.
 *
 * {@link File#exists()} returns false both for a physically removed file and for a path that is
 * blocked by scoped storage or a missing runtime permission. Treating both cases as "deleted" is
 * misleading, so this helper records the actual reason in logcat and provides a more accurate
 * label for the chat bubble.
 */
public final class FileAccessDiagnostics {
    public enum Reason {
        OK,
        DELETED,
        NO_READ_PERMISSION,
        STORAGE_PERMISSION_MISSING,
        MEDIA_STORE_ONLY,
        UNKNOWN
    }

    private FileAccessDiagnostics() {
    }

    public static Reason diagnose(final Context context, final File file) {
        if (context == null || file == null) {
            return Reason.UNKNOWN;
        }
        boolean exists = false;
        boolean canRead = false;
        try {
            exists = file.exists();
            canRead = file.canRead();
        } catch (SecurityException e) {
            Log.d(Config.LOGTAG, "file access check threw SecurityException for " + file.getAbsolutePath(), e);
            return Reason.NO_READ_PERMISSION;
        }
        final boolean appPrivate = isAppPrivate(context, file);
        final boolean permissionMissing = !appPrivate && !hasReadPermission(context, file);
        final Uri mediaStoreUri = exists ? null : findMediaStoreUri(context, file);
        final Reason reason;
        if (exists && canRead) {
            reason = Reason.OK;
        } else if (exists) {
            reason = Reason.NO_READ_PERMISSION;
        } else if (mediaStoreUri != null) {
            reason = Reason.MEDIA_STORE_ONLY;
        } else if (permissionMissing) {
            reason = Reason.STORAGE_PERMISSION_MISSING;
        } else if (isExternalPath(file)) {
            reason = Reason.NO_READ_PERMISSION;
        } else {
            reason = Reason.DELETED;
        }
        Log.d(Config.LOGTAG, "file availability: reason=" + reason
                + " path=" + file.getAbsolutePath()
                + " exists=" + exists
                + " canRead=" + canRead
                + " appPrivate=" + appPrivate
                + " permissionMissing=" + permissionMissing
                + " mediaStore=" + mediaStoreUri);
        return reason;
    }

    public static String getMessage(final Context context, final File file) {
        if (context == null) {
            return "";
        }
        switch (diagnose(context, file)) {
            case NO_READ_PERMISSION:
                return context.getString(R.string.file_inaccessible_no_permission);
            case STORAGE_PERMISSION_MISSING:
                return context.getString(R.string.file_inaccessible_no_storage_permission);
            case MEDIA_STORE_ONLY:
                return context.getString(R.string.file_inaccessible_direct);
            case UNKNOWN:
            case OK:
            default:
                return context.getString(R.string.file_inaccessible);
            case DELETED:
                return context.getString(R.string.file_deleted);
        }
    }

    /**
     * Looks up a public media/Download file by name and relative path when raw file access is
     * blocked. Returns a readable MediaStore URI when such an entry exists.
     */
    public static Uri findMediaStoreUri(final Context context, final File file) {
        if (context == null || file == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null;
        }
        final String relativePath = getExternalRelativePath(file);
        if (relativePath == null || relativePath.isEmpty()) {
            return null;
        }
        final int slash = relativePath.lastIndexOf('/');
        final String directory = slash > 0 ? relativePath.substring(0, slash) : "";
        final String displayName = slash > 0 ? relativePath.substring(slash + 1) : relativePath;
        if (displayName.isEmpty()) {
            return null;
        }
        final String relativeDirectory = directory.isEmpty() ? "" : directory + "/";
        final String[] projection = {MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME};
        final String selection = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
        Cursor cursor = null;
        try {
            cursor = context.getContentResolver().query(
                    MediaStore.Files.getContentUri("external"), projection, selection,
                    new String[]{displayName, relativeDirectory}, null);
            if (cursor != null && cursor.moveToFirst()) {
                final long id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID));
                final Uri uri = ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), id);
                try (ParcelFileDescriptor descriptor = context.getContentResolver().openFileDescriptor(uri, "r")) {
                    return descriptor != null ? uri : null;
                } catch (IOException | SecurityException e) {
                    Log.d(Config.LOGTAG, "MediaStore entry exists but is not readable: " + uri, e);
                    return null;
                }
            }
        } catch (Exception e) {
            Log.d(Config.LOGTAG, "MediaStore lookup failed for " + file.getAbsolutePath(), e);
        } finally {
            if (cursor != null) {
                cursor.close();
            }
        }
        return null;
    }

    private static boolean hasReadPermission(final Context context, final File file) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            final String extension = MimeUtils.extractRelevantExtension(file.getName());
            final String mime = MimeUtils.guessMimeTypeFromExtension(extension);
            final String permission;
            if (mime != null && mime.startsWith("image/")) {
                permission = Manifest.permission.READ_MEDIA_IMAGES;
            } else if (mime != null && mime.startsWith("audio/")) {
                permission = Manifest.permission.READ_MEDIA_AUDIO;
            } else if (mime != null && mime.startsWith("video/")) {
                permission = Manifest.permission.READ_MEDIA_VIDEO;
            } else {
                // Documents in public storage are reached through MediaStore/SAF on 13+.
                return true;
            }
            return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static boolean isAppPrivate(final Context context, final File file) {
        final String path = file.getAbsolutePath();
        final File[] privateDirectories = {
                context.getFilesDir(),
                context.getCacheDir(),
                context.getNoBackupFilesDir(),
                context.getExternalFilesDir(null)
        };
        for (File directory : privateDirectories) {
            if (directory != null && path.startsWith(directory.getAbsolutePath() + File.separator)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isExternalPath(final File file) {
        return getExternalRelativePath(file) != null;
    }

    private static String getExternalRelativePath(final File file) {
        final File externalRoot = Environment.getExternalStorageDirectory();
        if (externalRoot == null) {
            return null;
        }
        final String root = externalRoot.getAbsolutePath() + File.separator;
        final String path = file.getAbsolutePath();
        return path.startsWith(root) ? path.substring(root.length()) : null;
    }
}
