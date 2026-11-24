package vn.edu.pantrypal.data.image;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;

/** Decodes off the UI thread, applies EXIF, caps the long edge and strips metadata. */
public final class ImagePreparer implements ImagePreparationGateway {
    static final int MAX_EDGE = 1280;
    static final long MAX_OUTPUT_BYTES = 2L * 1024L * 1024L;
    static final long CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L;

    private final Context context;

    public ImagePreparer(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public PreparedImage prepare(Uri source) throws IOException {
        Objects.requireNonNull(source, "source");
        cleanupExpired(System.currentTimeMillis());
        ContentResolver resolver = context.getContentResolver();
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = requireInput(resolver, source)) {
            BitmapFactory.decodeStream(input, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("Image cannot be decoded");
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_EDGE);
        options.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded;
        try (InputStream input = requireInput(resolver, source)) {
            decoded = BitmapFactory.decodeStream(input, null, options);
        }
        if (decoded == null) {
            throw new IOException("Image cannot be decoded");
        }

        Bitmap oriented = applyOrientation(decoded, readOrientation(resolver, source));
        if (oriented != decoded) {
            decoded.recycle();
        }
        Bitmap scaled = scaleDown(oriented, MAX_EDGE);
        if (scaled != oriented) {
            oriented.recycle();
        }
        Bitmap opaque = onWhiteBackground(scaled);
        if (opaque != scaled) {
            scaled.recycle();
        }

        File directory = cacheDirectory();
        File output = new File(directory, "prepared-" + UUID.randomUUID() + ".jpg");
        try {
            int quality = 90;
            do {
                try (FileOutputStream stream = new FileOutputStream(output, false)) {
                    if (!opaque.compress(Bitmap.CompressFormat.JPEG, quality, stream)) {
                        throw new IOException("Image compression failed");
                    }
                }
                quality -= 10;
            } while (output.length() > MAX_OUTPUT_BYTES && quality >= 60);
            if (output.length() <= 0 || output.length() > MAX_OUTPUT_BYTES) {
                throw new IOException("Prepared image exceeds 2 MiB");
            }
            return new PreparedImage(output, "image/jpeg", opaque.getWidth(), opaque.getHeight());
        } catch (IOException error) {
            //noinspection ResultOfMethodCallIgnored
            output.delete();
            throw error;
        } finally {
            opaque.recycle();
        }
    }

    public File newCameraFile() throws IOException {
        cleanupExpired(System.currentTimeMillis());
        File directory = cacheDirectory();
        File file = new File(directory, "capture-" + UUID.randomUUID() + ".jpg");
        if (!file.createNewFile()) {
            throw new IOException("Unable to create camera cache file");
        }
        return file;
    }

    public void cleanupExpired(long nowMillis) {
        File[] files = cacheDirectory().listFiles();
        if (files == null) {
            return;
        }
        for (File file : files) {
            if (file.isFile() && nowMillis - file.lastModified() >= CACHE_MAX_AGE_MS) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    @Override
    public void delete(PreparedImage image) {
        if (image != null) {
            //noinspection ResultOfMethodCallIgnored
            image.file().delete();
        }
    }

    private File cacheDirectory() {
        File directory = new File(context.getCacheDir(), "pantrypal-images");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IllegalStateException("Unable to create image cache");
        }
        return directory;
    }

    static int sampleSize(int width, int height, int maxEdge) {
        int sample = 1;
        while (Math.max(width / sample, height / sample) > maxEdge * 2) {
            sample *= 2;
        }
        return sample;
    }

    private static Bitmap scaleDown(Bitmap source, int maxEdge) {
        int longest = Math.max(source.getWidth(), source.getHeight());
        if (longest <= maxEdge) {
            return source;
        }
        float ratio = (float) maxEdge / longest;
        int width = Math.max(1, Math.round(source.getWidth() * ratio));
        int height = Math.max(1, Math.round(source.getHeight() * ratio));
        return Bitmap.createScaledBitmap(source, width, height, true);
    }

    private static Bitmap onWhiteBackground(Bitmap source) {
        if (!source.hasAlpha()) {
            return source;
        }
        Bitmap result = Bitmap.createBitmap(
                source.getWidth(), source.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        canvas.drawColor(Color.WHITE);
        canvas.drawBitmap(source, 0, 0, null);
        return result;
    }

    private static int readOrientation(ContentResolver resolver, Uri source) {
        try (InputStream input = requireInput(resolver, source)) {
            return new ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException ignored) {
            return ExifInterface.ORIENTATION_NORMAL;
        }
    }

    private static Bitmap applyOrientation(Bitmap source, int orientation) {
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1, 1);
            case ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180);
            case ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1, -1);
            case ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90);
                matrix.postScale(-1, 1);
            }
            case ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90);
            case ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90);
                matrix.postScale(-1, 1);
            }
            case ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90);
            default -> { return source; }
        }
        return Bitmap.createBitmap(
                source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
    }

    private static InputStream requireInput(ContentResolver resolver, Uri uri) throws IOException {
        InputStream input = resolver.openInputStream(uri);
        if (input == null) {
            throw new IOException("Unable to open image");
        }
        return input;
    }
}
