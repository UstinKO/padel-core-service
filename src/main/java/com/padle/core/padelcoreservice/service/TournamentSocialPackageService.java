package com.padle.core.padelcoreservice.service;

import com.padle.core.application.publication.TournamentSocialPackages;
import com.padle.core.application.publication.TournamentSocialPackages.Content;
import com.padle.core.application.publication.TournamentSocialPackages.Format;
import com.padle.core.application.publication.TournamentSocialPackages.Slot;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Service
@RequiredArgsConstructor
public class TournamentSocialPackageService {
    private static final int MAX_GROUP_EDGE = 2048;
    private static final int MAX_CARD_BYTES = 2 * 1024 * 1024;
    private static final int MAX_CAPTION_LENGTH = 12_000;
    private final TournamentSocialPackages packages;
    private final TournamentAccessService access;
    private final TournamentSocialDraftService drafts;

    public record Metadata(long version, OffsetDateTime savedAt, String savedBy, Format format, List<String> cards) {}
    public record Upload(long version, Format format, String instagram, String telegram,
                         MultipartFile primary, MultipartFile finalist, MultipartFile bracket) {}
    public record Download(String filename, byte[] bytes) {}

    private record Jpeg(byte[] bytes, int height) {}

    public Optional<Metadata> find(Owner owner, long id) {
        authorize(owner, id);
        return packages.findMetadata(id).map(TournamentSocialPackageService::metadata);
    }

    public Metadata save(Owner owner, long id, Upload upload) {
        var draft = drafts.prepare(owner, id);
        validateUpload(draft.format(), upload);
        var primary = jpeg(upload.primary(), upload.format() != Format.TEAM_PLAYOFF, null);
        var finalist = optionalJpeg(upload.finalist(), primary.height());
        var bracket = optionalJpeg(upload.bracket(), primary.height());
        var content = new Content(upload.format(), upload.instagram(), upload.telegram(), primary.bytes(), finalist, bracket);
        return packages.save(id, upload.version(), owner.getFullName(), content)
                .map(TournamentSocialPackageService::metadata)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "PACKAGE_CHANGED"));
    }

    private static void validateUpload(Format available, Upload upload) {
        boolean paired = upload.format() == Format.TEAM_PLAYOFF;
        if (upload.version() < 0 || upload.format() == null
                || (upload.format() != Format.GENERAL && upload.format() != available)
                || paired != present(upload.finalist()) || (!paired && present(upload.bracket()))
                || !validCaption(upload.instagram()) || !validCaption(upload.telegram())) {
            throw invalid();
        }
    }

    private static boolean validCaption(String caption) {
        return caption != null && !caption.isBlank() && caption.length() <= MAX_CAPTION_LENGTH && caption.indexOf(0) < 0;
    }

    private static boolean present(MultipartFile part) {
        return part != null && !part.isEmpty();
    }

    private static byte[] optionalJpeg(MultipartFile file, int expectedHeight) {
        return present(file) ? jpeg(file, false, expectedHeight).bytes() : null;
    }

    private static Jpeg jpeg(MultipartFile file, boolean groupPhoto, Integer expectedHeight) {
        if (!present(file)) {
            throw invalid();
        }
        if (file.getSize() > MAX_CARD_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "PACKAGE_TOO_LARGE");
        }
        try {
            byte[] bytes = file.getBytes();
            try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
                var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
                try {
                    reader.setInput(input);
                    if (bytes.length < 4 || bytes[bytes.length - 2] != (byte) 0xff || bytes[bytes.length - 1] != (byte) 0xd9) {
                        throw invalid();
                    }
                    int height = reader.getHeight(0);
                    if (!validDimensions(reader.getWidth(0), height, groupPhoto)
                            || (expectedHeight != null && height != expectedHeight)) {
                        throw invalid();
                    }
                    reader.read(0);
                    return new Jpeg(bytes, height);
                } finally {
                    reader.dispose();
                }
            }
        } catch (IOException exception) {
            throw invalid();
        }
    }

    private static boolean validDimensions(int width, int height, boolean groupPhoto) {
        if (groupPhoto) {
            return width > 0 && height > 0 && width <= MAX_GROUP_EDGE && height <= MAX_GROUP_EDGE;
        }
        return width == 1080 && (height == 1350 || height == 1440);
    }

    public Download card(Owner owner, long id, long version, String filename) {
        authorize(owner, id);
        var slot = Slot.fromFilename(filename).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        return packages.findCard(id, version, slot)
                .filter(card -> slot.filename(card.format()).equals(filename))
                .map(card -> new Download(filename, card.bytes()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    public Download archive(Owner owner, long id, long version) {
        authorize(owner, id);
        var content = packages.findContent(id, version)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (var slot : Slot.values()) {
                byte[] card = content.card(slot);
                if (card != null) {
                    addEntry(zip, slot.filename(content.format()), card);
                }
            }
            addEntry(zip, "instagram-es.txt", content.instagram().getBytes(StandardCharsets.UTF_8));
            addEntry(zip, "telegram-ru.txt", content.telegram().getBytes(StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new IllegalStateException("Не удалось собрать архив публикации", exception);
        }
        return new Download("1padel-" + id + "-social.zip", bytes.toByteArray());
    }

    private static void addEntry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    private void authorize(Owner owner, long id) {
        if (owner == null) {
            throw new AccessDeniedException("Tournament management required");
        }
        access.assertCanManageTournament(owner, id);
    }

    private static Metadata metadata(TournamentSocialPackages.Metadata stored) {
        var format = stored.format();
        List<String> cards = new ArrayList<>();
        cards.add(Slot.PRIMARY.filename(format));
        if (stored.hasFinalist()) {
            cards.add(Slot.FINALIST.filename(format));
        }
        if (stored.hasBracket()) {
            cards.add(Slot.BRACKET.filename(format));
        }
        return new Metadata(stored.version(), stored.savedAt(), stored.savedBy(), format, List.copyOf(cards));
    }

    private static ResponseStatusException invalid() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_PACKAGE");
    }
}
