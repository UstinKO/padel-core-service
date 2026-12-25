package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.calendar.OrganizationNameRequest;
import com.padle.core.padelcoreservice.dto.calendar.OrganizationSettings;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.calendar.OrganizerOrganization;
import java.util.List;

public interface AdminOrganizations {
    List<OrganizerOrganization> forOwners(List<Long> ownerIds);

    OrganizationSettings settings(Owner actor);

    OrganizerOrganization update(Owner actor, Long id, OrganizationNameRequest request);
}
