package com.yuanbao.imguitpl.noroot;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Saves user-selected phone images into app-private files for the native renderer. */
final class CustomImages {
    static final String WALLPAPER_PORTRAIT = "custom_wallpaper_portrait.jpg";
    static final String WALLPAPER_LANDSCAPE = "custom_wallpaper_landscape.jpg";
    static final String AVATAR = "custom_avatar.png";
    static final int REQ_WALLPAPER = 4001;
    static final int REQ_AVATAR = 4002;

    private CustomImages() {}

    static Intent pickIntent() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        return Intent.createChooser(i, "选择图片");
    }

    static boolean saveWallpaper(Context c, Uri uri) {
        Bitmap src = null;
        Bitmap portrait = null;
        Bitmap landscape = null;
        try {
            byte[] bytes = readBytes(c, uri);
            if (bytes == null) return false;
            src = decodeScaled(bytes, 1920);
            if (src == null) return false;
            src = applyExif(bytes, src);
            src = flatten(src);
            portrait = coverCrop(src, 960, 920);
            landscape = blurredLandscape(src, 1200, 760);
            File dir = c.getFilesDir();
            return saveBitmap(portrait, new File(dir, WALLPAPER_PORTRAIT), Bitmap.CompressFormat.JPEG, 92)
                    && saveBitmap(landscape, new File(dir, WALLPAPER_LANDSCAPE), Bitmap.CompressFormat.JPEG, 90);
        } catch (Throwable t) {
            return false;
        } finally {
            if (portrait != null) portrait.recycle();
            if (landscape != null) landscape.recycle();
            if (src != null) src.recycle();
        }
    }

    static boolean saveAvatar(Context c, Uri uri) {
        Bitmap src = null;
        Bitmap avatar = null;
        try {
            byte[] bytes = readBytes(c, uri);
            if (bytes == null) return false;
            src = decodeScaled(bytes, 1024);
            if (src == null) return false;
            src = applyExif(bytes, src);
            avatar = circularAvatar(src, 512);
            return saveBitmap(avatar, new File(c.getFilesDir(), AVATAR), Bitmap.CompressFormat.PNG, 100);
        } catch (Throwable t) {
            return false;
        } finally {
            if (avatar != null) avatar.recycle();
            if (src != null) src.recycle();
        }
    }

    static void clear(Context c) {
        File dir = c.getFilesDir();
        String[] names = {WALLPAPER_PORTRAIT, WALLPAPER_LANDSCAPE, AVATAR};
        for (String name : names) {
            File f = new File(dir, name);
            if (f.exists()) f.delete();
            File tmp = new File(dir, name + ".tmp");
            if (tmp.exists()) tmp.delete();
        }
    }

    private static byte[] readBytes(Context c, Uri uri) throws IOException {
        InputStream in = c.getContentResolver().openInputStream(uri);
        if (in == null) return null;
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            long total = 0;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > 64L * 1024 * 1024) return null;
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            try { in.close(); } catch (IOException ignored) {}
        }
    }

    private static Bitmap decodeScaled(byte[] bytes, int maxDim) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        while (Math.max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        if (bmp == null) return null;
        int m = Math.max(bmp.getWidth(), bmp.getHeight());
        if (m > maxDim) {
            float scale = maxDim / (float) m;
            int nw = Math.max(1, Math.round(bmp.getWidth() * scale));
            int nh = Math.max(1, Math.round(bmp.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(bmp, nw, nh, true);
            if (scaled != bmp) bmp.recycle();
            bmp = scaled;
        }
        return bmp;
    }

    private static Bitmap applyExif(byte[] bytes, Bitmap src) {
        if (Build.VERSION.SDK_INT < 24) return src;
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(bytes));
            int o = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix m = new Matrix();
            switch (o) {
                case ExifInterface.ORIENTATION_ROTATE_90: m.postRotate(90); break;
                case ExifInterface.ORIENTATION_ROTATE_180: m.postRotate(180); break;
                case ExifInterface.ORIENTATION_ROTATE_270: m.postRotate(270); break;
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: m.postScale(-1.0f, 1.0f); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: m.postScale(1.0f, -1.0f); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: m.postRotate(90); m.postScale(-1.0f, 1.0f); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: m.postRotate(270); m.postScale(-1.0f, 1.0f); break;
                default: break;
            }
            if (!m.isIdentity()) {
                Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), m, true);
                if (rotated != src) {
                    src.recycle();
                    src = rotated;
                }
            }
        } catch (Throwable ignored) {}
        return src;
    }

    private static Bitmap flatten(Bitmap src) {
        if (!src.hasAlpha()) return src;
        Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(src, 0f, 0f, null);
        src.recycle();
        return out;
    }

    private static Bitmap coverCrop(Bitmap src, int outW, int outH) {
        int sw = src.getWidth(), sh = src.getHeight();
        float srcA = sw / (float) sh;
        float dstA = outW / (float) outH;
        int cw, ch, sx, sy;
        if (srcA > dstA) {
            ch = sh;
            cw = Math.max(1, Math.min(sw, Math.round(sh * dstA)));
            sx = (sw - cw) / 2;
            sy = 0;
        } else {
            cw = sw;
            ch = Math.max(1, Math.min(sh, Math.round(sw / dstA)));
            sx = 0;
            sy = 0;
        }
        Bitmap crop = Bitmap.createBitmap(src, sx, sy, cw, ch);
        Bitmap out = Bitmap.createScaledBitmap(crop, outW, outH, true);
        if (crop != src && crop != out) crop.recycle();
        return out;
    }

    private static Bitmap blurredLandscape(Bitmap src, int outW, int outH) {
        int sw = src.getWidth(), sh = src.getHeight();
        float srcA = sw / (float) sh;
        float dstA = outW / (float) outH;
        int cw, ch, sx, sy;
        if (srcA > dstA) {
            ch = sh;
            cw = Math.max(1, Math.min(sw, Math.round(sh * dstA)));
            sx = (sw - cw) / 2;
            sy = 0;
        } else {
            cw = sw;
            ch = Math.max(1, Math.min(sh, Math.round(sw / dstA)));
            sx = 0;
            sy = (sh - ch) / 2;
        }
        Bitmap crop = Bitmap.createBitmap(src, sx, sy, cw, ch);
        int smallW = Math.max(16, outW / 24);
        int smallH = Math.max(16, outH / 24);
        Bitmap small = Bitmap.createScaledBitmap(crop, smallW, smallH, true);
        if (crop != src && crop != small) crop.recycle();
        Bitmap bg = Bitmap.createScaledBitmap(small, outW, outH, true);
        if (small != bg && small != src) small.recycle();

        Canvas canvas = new Canvas(bg);
        Paint dim = new Paint();
        dim.setColor(0x1A000000);
        canvas.drawRect(0f, 0f, outW, outH, dim);

        float scale = Math.min(outW / (float) sw, outH / (float) sh);
        int fw = Math.max(1, Math.round(sw * scale));
        int fh = Math.max(1, Math.round(sh * scale));
        Bitmap fg = Bitmap.createScaledBitmap(src, fw, fh, true);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(fg, (outW - fw) * 0.5f, (outH - fh) * 0.5f, paint);
        if (fg != src) fg.recycle();
        return bg;
    }

    private static Bitmap circularAvatar(Bitmap src, int size) {
        int side = Math.min(src.getWidth(), src.getHeight());
        int sx = (src.getWidth() - side) / 2;
        int sy = (src.getHeight() - side) / 2;
        Bitmap square = Bitmap.createBitmap(src, sx, sy, side, side);
        Bitmap scaled = Bitmap.createScaledBitmap(square, size, size, true);
        if (square != src && square != scaled) square.recycle();

        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint);
        paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC_IN));
        canvas.drawBitmap(scaled, 0f, 0f, paint);
        paint.setXfermode(null);
        if (scaled != src) scaled.recycle();
        return out;
    }

    private static boolean saveBitmap(Bitmap bmp, File dest, Bitmap.CompressFormat format, int quality) {
        if (bmp == null) return false;
        File tmp = new File(dest.getParentFile(), dest.getName() + ".tmp");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            if (!bmp.compress(format, quality, out)) return false;
            out.flush();
            out.getFD().sync();
            out.close();
            out = null;
            if (!tmp.renameTo(dest)) {
                dest.delete();
                if (!tmp.renameTo(dest)) return false;
            }
            return true;
        } catch (Throwable t) {
            return false;
        } finally {
            if (out != null) {
                try { out.close(); } catch (IOException ignored) {}
            }
            if (tmp.exists()) tmp.delete();
        }
    }
}
