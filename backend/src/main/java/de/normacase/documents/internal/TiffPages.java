package de.normacase.documents.internal;

import de.normacase.documents.InvalidDocumentContentException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;

/**
 * page previews for TIFF scans like fax input
 * browsers do not show TIFF, so every page becomes a PNG through the JDK TIFF reader
 * page count and image size are checked before decoding so a crafted image cannot fill memory, content is not evaluated
 */
final class TiffPages {

    static {
        ImageIO.setUseCache(false);
    }

    private TiffPages() {
    }

    static List<byte[]> render(String documentId, byte[] tiff, int maxPages, long maxPixels) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(tiff))) {
            Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName("tiff");
            if (in == null || !readers.hasNext()) {
                throw new InvalidDocumentContentException(documentId, "TIFF kann nicht gelesen werden");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in, false, true);
                int count = reader.getNumImages(true);
                if (count < 1 || count > maxPages) {
                    throw new InvalidDocumentContentException(documentId, "TIFF mit 1 bis " + maxPages + " Seiten erwartet");
                }
                List<byte[]> pages = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    long pixels = (long) reader.getWidth(i) * reader.getHeight(i);
                    if (pixels <= 0 || pixels > maxPixels) {
                        throw new InvalidDocumentContentException(documentId, "TIFF-Seite ist zu groß");
                    }
                    BufferedImage image = reader.read(i);
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    if (!ImageIO.write(image, "png", png)) {
                        throw new InvalidDocumentContentException(documentId, "TIFF-Seite kann nicht umgewandelt werden");
                    }
                    pages.add(png.toByteArray());
                }
                return pages;
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof InvalidDocumentContentException invalid) {
                throw invalid;
            }
            throw new InvalidDocumentContentException(documentId, "TIFF kann nicht gelesen werden");
        }
    }
}
