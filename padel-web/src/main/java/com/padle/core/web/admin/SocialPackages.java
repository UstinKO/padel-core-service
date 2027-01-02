package com.padle.core.web.admin;

import com.padle.core.application.publication.TournamentSocialPackages.Format;
import com.padle.core.padelcoreservice.model.Owner;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.web.multipart.MultipartFile;

public interface SocialPackages {
    record Upload(long version, Format format, String instagram, String telegram,
                             MultipartFile primary, MultipartFile finalist, MultipartFile bracket) {}

    record Download(String filename, byte[] bytes) {}

    record Metadata(long version, OffsetDateTime savedAt, String savedBy, Format format, List<String> cards) {}

    Download archive(Owner owner, long id, long version);

    Download card(Owner owner, long id, long version, String filename);

    Optional<Metadata> find(Owner owner, long id);

    Metadata save(Owner owner, long id, Upload upload);
}
