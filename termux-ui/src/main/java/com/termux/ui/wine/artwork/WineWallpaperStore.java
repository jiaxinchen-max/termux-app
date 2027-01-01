package com.termux.ui.wine.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;

import com.termux.ui.components.install.ComponentInstaller;
import com.termux.ui.data.FrontStorage;
import com.termux.ui.wine.runtime.WineDisplayPolicy;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Imports wallpaper pixels into private storage without retaining a document grant. */
public final class WineWallpaperStore {
    public static final String OPTION = "GAMES_WINE_BACKGROUND";
    private static final String IMPORTED_PREFIX = "termux-wallpaper:";
    private static final int MAX_EDGE = 2048;

    private WineWallpaperStore() {}

    public static boolean isImported(String value) {
        return value != null && value.startsWith(IMPORTED_PREFIX);
    }

    public static String importImage(Context context, Uri uri, String resolution) throws IOException {
        File directory = new File(FrontStorage.root(context.getFilesDir()).getCanonicalFile(), "wine-wallpapers");
        if (!directory.equals(directory.getCanonicalFile()) || (!directory.mkdirs() && !directory.isDirectory()))
            throw new IOException("wine_wallpaper_directory_failed");
        File source = File.createTempFile("wallpaper-", ".image", context.getCacheDir());
        try {
            try (InputStream input = context.getContentResolver().openInputStream(uri)) {
                if (input == null) throw new IOException("wine_wallpaper_unreadable");
                GameArtworkStore.copyBounded(input, source);
            }
            String[] dimensions = WineDisplayPolicy.preparationResolution(resolution).split("x");
            Bitmap image = decode(source, Math.min(MAX_EDGE, Integer.parseInt(dimensions[0])),
                Math.min(MAX_EDGE, Integer.parseInt(dimensions[1])));
            try {
                return storeBitmap(directory, image);
            } finally {
                image.recycle();
            }
        } finally {
            source.delete();
        }
    }

    private static Bitmap decode(File source, int maxWidth, int maxHeight) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeBitmap(ImageDecoder.createSource(source), (decoder, info, input) -> {
                int width = info.getSize().getWidth(), height = info.getSize().getHeight();
                float scale = fitScale(width, height, maxWidth, maxHeight);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetSize(Math.max(1, Math.round(width * scale)), Math.max(1, Math.round(height * scale)));
            });
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(source.getPath(), options);
        if (options.outWidth <= 0 || options.outHeight <= 0 ||
            options.outWidth > GameArtworkStore.MAX_IMAGE_EDGE || options.outHeight > GameArtworkStore.MAX_IMAGE_EDGE)
            throw new IOException("wine_wallpaper_invalid_image");
        float scale = fitScale(options.outWidth, options.outHeight, maxWidth, maxHeight);
        options.inJustDecodeBounds = false;
        options.inSampleSize = 1;
        while (options.inSampleSize * 2 * scale <= 1) options.inSampleSize *= 2;
        Bitmap image = BitmapFactory.decodeFile(source.getPath(), options);
        if (image == null) throw new IOException("wine_wallpaper_invalid_image");
        scale = fitScale(image.getWidth(), image.getHeight(), maxWidth, maxHeight);
        if (scale == 1) return image;
        Bitmap scaled = Bitmap.createScaledBitmap(image, Math.max(1, Math.round(image.getWidth() * scale)),
            Math.max(1, Math.round(image.getHeight() * scale)), true);
        if (scaled != image) image.recycle();
        return scaled;
    }

    private static float fitScale(int width, int height, int maxWidth, int maxHeight) {
        return Math.min(1, Math.min(maxWidth / (float) width, maxHeight / (float) height));
    }

    private static String storeBitmap(File directory, Bitmap image) throws IOException {
        File temporary = File.createTempFile("wallpaper-", ".tmp", directory);
        try {
            try (FileOutputStream file = new FileOutputStream(temporary);
                 BufferedOutputStream output = new BufferedOutputStream(file)) {
                writeBitmap(output, image);
                output.flush();
                file.getFD().sync();
            }
            String digest = ComponentInstaller.sha256(temporary);
            File asset = new File(directory, digest + ".bmp");
            if (!asset.equals(asset.getCanonicalFile()) || !temporary.renameTo(asset))
                throw new IOException("wine_wallpaper_publish_failed");
            return IMPORTED_PREFIX + digest;
        } finally {
            temporary.delete();
        }
    }

    private static void writeBitmap(BufferedOutputStream output, Bitmap image) throws IOException {
        int width = image.getWidth(), height = image.getHeight();
        int rowSize = (width * 3 + 3) & ~3;
        ByteBuffer header = ByteBuffer.allocate(54).order(ByteOrder.LITTLE_ENDIAN);
        header.put((byte) 'B').put((byte) 'M').putInt(54 + rowSize * height).putInt(0).putInt(54);
        header.putInt(40).putInt(width).putInt(height).putShort((short) 1).putShort((short) 24);
        header.putInt(0).putInt(rowSize * height);
        output.write(header.array());

        int[] pixels = new int[width];
        byte[] row = new byte[rowSize];
        for (int y = height - 1; y >= 0; y--) {
            image.getPixels(pixels, 0, width, 0, y, width, 1);
            for (int x = 0; x < width; x++) {
                int pixel = pixels[x];
                int alpha = pixel >>> 24;
                row[x * 3] = (byte) ((pixel & 255) * alpha / 255);
                row[x * 3 + 1] = (byte) ((pixel >>> 8 & 255) * alpha / 255);
                row[x * 3 + 2] = (byte) ((pixel >>> 16 & 255) * alpha / 255);
            }
            output.write(row);
        }
    }
}
