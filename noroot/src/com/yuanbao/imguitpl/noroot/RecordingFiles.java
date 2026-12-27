package com.yuanbao.imguitpl.noroot;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.widget.Toast;

/**
 * Opens the newest saved recording, falling back to the ScreenRec folder and
 * then to the system document picker. The folder fallback does not require
 * storage permissions, which keeps the entry usable when MediaStore cannot see
 * files created by the root helper.
 */
final class RecordingFiles {
    private static final String FOLDER_REL = "Movies/ScreenRec";

    private RecordingFiles() {}

    static void openLatest(Activity activity) {
        Uri latest = queryLatest(activity);
        if (latest != null) {
            Intent view = new Intent(Intent.ACTION_VIEW);
            view.setDataAndType(latest, "video/mp4");
            view.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                activity.startActivity(view);
                return;
            } catch (ActivityNotFoundException | SecurityException ignored) {}
        }
        if (openFolder(activity)) return;
        Toast.makeText(activity, "未找到录制文件，请到 Movies/ScreenRec 查看",
                Toast.LENGTH_SHORT).show();
    }

    private static Uri queryLatest(Activity activity) {
        Uri base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        String[] projection = {MediaStore.Video.Media._ID};
        String selection;
        String[] args;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            selection = MediaStore.Video.Media.RELATIVE_PATH + " LIKE ? AND "
                    + MediaStore.Video.Media.IS_PENDING + "=0";
            args = new String[]{FOLDER_REL + "%"};
        } else {
            selection = MediaStore.Video.Media.DATA + " LIKE ?";
            args = new String[]{"%/" + FOLDER_REL + "/%"};
        }
        Cursor cursor = null;
        try {
            cursor = activity.getContentResolver().query(
                    base, projection, selection, args,
                    MediaStore.Video.Media.DATE_MODIFIED + " DESC");
            if (cursor != null && cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                return ContentUris.withAppendedId(base, id);
            }
        } catch (Throwable ignored) {
            // No permission / hidden MediaStore entries -> use the folder.
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static boolean openFolder(Activity activity) {
        Uri uri = DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents", "primary:" + FOLDER_REL);
        try {
            Intent folder = new Intent(Intent.ACTION_VIEW);
            folder.setDataAndType(uri, "vnd.android.document/directory");
            folder.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                folder.putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri);
            }
            activity.startActivity(folder);
            return true;
        } catch (Throwable ignored) {}
        return false;
    }
}
