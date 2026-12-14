package com.padle.core.web.discovery;

import com.padle.core.application.tournament.PublicCatalogFilter;

public interface PublicDiscovery {
    PublicCatalogPage catalog(PublicCatalogFilter filter, int page, int size);

    PublicHomeResponse home();
}
