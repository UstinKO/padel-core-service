package com.padle.core.web.clubs;

import com.padle.core.contract.clubs.Club;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/public/clubs")
public class PublicClubController {
    private final PublicClubCatalog catalog;

    public PublicClubController(PublicClubCatalog catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    public ResponseEntity<List<Club>> clubs() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.clubs());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Club> club(@PathVariable Long id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(catalog.club(id));
    }
}
