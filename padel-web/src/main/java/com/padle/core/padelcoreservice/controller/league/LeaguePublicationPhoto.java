package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueAnnouncements.Photo;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.springframework.web.multipart.MultipartFile;

final class LeaguePublicationPhoto {
    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_DIMENSION = 1600;
    private static final int MAX_CAPTION = 160;

    private LeaguePublicationPhoto() {}

    static Photo read(MultipartFile file, String caption) {
        String text = caption == null ? "" : caption.strip();
        if (file.isEmpty() || file.getSize() > MAX_BYTES || text.length() > MAX_CAPTION) {
            throw new Rejected("photo");
        }
        try (var stream = new MemoryCacheImageInputStream(file.getInputStream());
             var output = new ByteArrayOutputStream()) {
            var readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) throw new Rejected("photo");
            var reader = readers.next();
            try {
                reader.setInput(stream, true, true);
                if (!"jpeg".equalsIgnoreCase(reader.getFormatName())
                        || reader.getWidth(0) > MAX_DIMENSION || reader.getHeight(0) > MAX_DIMENSION
                        || !ImageIO.write(reader.read(0), "jpeg", output) || output.size() > MAX_BYTES) {
                    throw new Rejected("photo");
                }
                return new Photo(output.toByteArray(), text.isEmpty() ? null : text);
            } finally {
                reader.dispose();
            }
        } catch (IOException | IllegalArgumentException error) {
            throw new Rejected("photo");
        }
    }
}
