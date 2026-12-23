package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import androidx.exifinterface.media.ExifInterface;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Bounded image decoding and staged files; an unsuccessful form save never replaces the old photo. */
public final class FacePhotoFiles {
    private FacePhotoFiles() { }
    public static Bitmap decode(Context context, Uri uri) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, opts);
        }
        opts.inSampleSize = 1;
        while (Math.max(opts.outWidth, opts.outHeight) / opts.inSampleSize > 1600) opts.inSampleSize *= 2;
        opts.inJustDecodeBounds = false;
        Bitmap bitmap;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(in, null, opts);
        }
        if (bitmap == null) throw new IOException("Không thể đọc ảnh");
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            ExifInterface exif = new ExifInterface(in);
            Matrix matrix = new Matrix();
            if (exif.isFlipped()) matrix.postScale(-1, 1);
            matrix.postRotate(exif.getRotationDegrees());
            if (!matrix.isIdentity()) {
                Bitmap rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), matrix, true);
                if (rotated != bitmap) bitmap.recycle();
                bitmap = rotated;
            }
        } catch (IOException ignored) { /* Images without EXIF still decode normally. */ }
        return bitmap;
    }

    public static File directory(Context context, String type) throws IOException {
        File root = context.getExternalFilesDir(null);
        if (root == null) root = context.getFilesDir();
        File dir = new File(root, type);
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("Không thể tạo thư mục ảnh");
        return dir;
    }

    /** Keep the full frame for sync. The caller owns the decoded bitmap. */
    static String stageStudentAvatar(Context context, Bitmap source) throws IOException {
        final int limit = com.iritech.irissample.sync.data.StudentPhotoCodec.MAX_BYTES;
        final int width = source.getWidth(), height = source.getHeight();
        final int longest = Math.max(width, height);
        File temp = File.createTempFile("temp_avatar_", ".jpg", directory(context, "students"));
        boolean saved = false;
        try {
            for (int edge : new int[]{640, 512, 384}) {
                float scale = Math.min(1f, (float) edge / longest);
                Bitmap image = scale == 1f ? source : Bitmap.createScaledBitmap(source,
                        Math.max(1, Math.round(width * scale)),
                        Math.max(1, Math.round(height * scale)), true);
                try {
                    for (int quality : new int[]{85, 75, 65}) {
                        try (FileOutputStream out = new FileOutputStream(temp)) {
                            if (!image.compress(Bitmap.CompressFormat.JPEG, quality, out)) {
                                throw new IOException("Không thể ghi ảnh sinh viên");
                            }
                        }
                        long size = temp.length();
                        if (size > 0 && size <= limit) {
                            android.util.Log.i("AVATAR_TEST", "full_frame=" + image.getWidth()
                                    + "x" + image.getHeight() + ",bytes=" + size + ",quality=" + quality);
                            saved = true;
                            return temp.getAbsolutePath();
                        }
                    }
                } finally {
                    if (image != source) image.recycle();
                }
                if (longest <= 384) break;
            }
            throw new IOException("Không thể nén ảnh sinh viên trong giới hạn 256 KiB");
        } finally {
            if (!saved) temp.delete();
        }
    }

    public static String stage(Context context, String type, Bitmap bitmap) throws IOException {
        File temp = File.createTempFile("temp_avatar_", ".jpg", directory(context, type));
        try (FileOutputStream out = new FileOutputStream(temp)) {
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)) throw new IOException("Không thể ghi ảnh");
        } catch (IOException e) { temp.delete(); throw e; }
        return temp.getAbsolutePath();
    }

    public static String prepareCommit(Context context, String type, String staged) throws IOException {
        File file = File.createTempFile("avatar_", ".jpg", directory(context, type));
        try (InputStream in = new FileInputStream(staged); FileOutputStream out = new FileOutputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch (IOException e) { file.delete(); throw e; }
        return file.getAbsolutePath();
    }

    public static void deleteTemp(String path) {
        if (path != null && new File(path).getName().startsWith("temp_avatar_")) new File(path).delete();
    }
}
